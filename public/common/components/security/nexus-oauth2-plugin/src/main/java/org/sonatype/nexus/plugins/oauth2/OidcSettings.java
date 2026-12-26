/*
 * Sonatype Nexus (TM) Open Source Version
 * Copyright (c) 2008-present Sonatype, Inc.
 * All rights reserved. Includes the third-party code listed at http://links.sonatype.com/products/nexus/oss/attributions.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse Public License Version 1.0,
 * which accompanies this distribution and is available at http://www.eclipse.org/legal/epl-v10.html.
 *
 * Sonatype Nexus (TM) Professional Version is available from Sonatype, Inc. "Sonatype" and "Sonatype Nexus" are trademarks
 * of Sonatype, Inc. Apache Maven is a trademark of the Apache Software Foundation. M2eclipse is a trademark of the
 * Eclipse Foundation. All other trademarks are the property of their respective owners.
 */
package org.sonatype.nexus.plugins.oauth2;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;

import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.crypto.secrets.Secret;
import org.sonatype.nexus.crypto.secrets.SecretsService;
import org.sonatype.nexus.security.UserIdHelper;
import org.sonatype.nexus.security.authz.AuthorizationConfigurationChanged;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * The OIDC settings in force. They come from {@code nexus.properties} until an administrator first saves them, and from
 * the database after that. Settings that do not work disable OIDC login instead of failing startup, so that a mistake
 * here can never lock out the local administrator.
 */
@Component
@ConditionalOnOidcAvailable
class OidcSettings
{
  private static final Logger log = LoggerFactory.getLogger(OidcSettings.class);

  private static final String SECRET_PURPOSE = "oidc-client-secret";

  private final UnaryOperator<String> properties;

  private final OidcSettingsStore store;

  private final SecretsService secretsService;

  private final EventManager eventManager;

  // loaded on first use, since the database is not available while components are being created
  private volatile State state;

  /**
   * @param secret what login uses, {@code null} if there is none or it cannot be read
   * @param configuration {@code null} if switched off or invalid
   * @param problem why the settings cannot be used, although they are switched on
   */
  private record State(
      OidcSettingsData data,
      boolean stored,
      @Nullable String secret,
      @Nullable OidcConfiguration configuration,
      @Nullable String problem)
  {
    @Override
    public String toString() {
      return "State{" + data + '}';
    }
  }

  @Autowired
  OidcSettings(
      final Environment environment,
      final OidcSettingsStore store,
      final SecretsService secretsService,
      final EventManager eventManager)
  {
    this((UnaryOperator<String>) environment::getProperty, store, secretsService, eventManager);
  }

  OidcSettings(
      final UnaryOperator<String> properties,
      final OidcSettingsStore store,
      final SecretsService secretsService,
      final EventManager eventManager)
  {
    this.properties = requireNonNull(properties);
    this.store = requireNonNull(store);
    this.secretsService = requireNonNull(secretsService);
    this.eventManager = requireNonNull(eventManager);
  }

  /** What login must use; empty while OIDC is switched off or its settings are invalid. */
  Optional<OidcConfiguration> get() {
    return Optional.ofNullable(state().configuration());
  }

  boolean isEnabled() {
    return state().data().isEnabled();
  }

  /** A copy of the settings as entered. */
  OidcSettingsData data() {
    return state().data().copy();
  }

  boolean hasClientSecret() {
    return state().secret() != null;
  }

  /** Whether an administrator has saved the settings, so that properties no longer matter. */
  boolean isStored() {
    return state().stored();
  }

  @Nullable
  String problem() {
    return state().problem();
  }

  /**
   * Replaces everything but the group mappings.
   *
   * @param newSecret {@code null} to keep the current one
   * @throws InvalidSettingException if the settings are unsafe, or incomplete and switched on
   */
  synchronized void save(final OidcSettingsData update, @Nullable final char[] newSecret) {
    State current = state();
    OidcSettingsData data = update.copy();
    data.setGroupRoles(current.data().getGroupRoles());
    // also when it cannot be read at the moment, because that may change
    boolean hasSecret = current.secret() != null || current.data().getClientSecret() != null;
    if (newSecret == null && hasSecret && !same(current.data().getIssuer(), data.getIssuer())) {
      // whoever runs the new issuer would be sent the secret at the next login
      throw new InvalidSettingException(OidcConfiguration.CLIENT_SECRET_ENV,
          "must be entered again when the issuer changes", false);
    }
    replace(current, data, newSecret);
  }

  /**
   * What these settings would amount to, for trying them out. The secret is left out on purpose: they may name a
   * server that must not see it.
   */
  static OidcConfiguration candidate(final OidcSettingsData data) {
    return toConfiguration(data, "not sent");
  }

  /** Maps a provider group to roles, replacing its earlier mapping; without roles the mapping is removed. */
  synchronized void mapGroup(final String group, final List<String> roles) {
    State current = state();
    OidcSettingsData data = current.data().copy();
    Map<String, List<String>> groupRoles = new LinkedHashMap<>(data.getGroupRoles());
    if (roles.isEmpty()) {
      groupRoles.remove(group);
    }
    else {
      groupRoles.put(group, List.copyOf(roles));
    }
    data.setGroupRoles(groupRoles);
    replace(current, data, null);
  }

  private void replace(final State current, final OidcSettingsData data, @Nullable final char[] newSecret) {
    String plain = newSecret == null ? current.secret() : new String(newSecret);
    OidcConfiguration configuration = validate(data, plain);

    String oldId = current.data().getClientSecret();
    boolean keep = newSecret == null && current.stored();
    Secret created = keep || plain == null ? null
        : secretsService.encrypt(SECRET_PURPOSE, plain.toCharArray(), UserIdHelper.get());
    data.setClientSecret(created == null ? oldId : created.getId());
    try {
      store.save(data);
    }
    catch (RuntimeException e) {
      if (created != null) {
        secretsService.remove(created);
      }
      throw e;
    }
    if (created != null && oldId != null) {
      secretsService.remove(secretsService.from(oldId));
    }
    state = new State(data, true, plain, configuration, null);
    log.info("OIDC settings changed: {}", data);
    eventManager.post(new AuthorizationConfigurationChanged());
  }

  /** @return {@code null} when switched off */
  @Nullable
  private static OidcConfiguration validate(final OidcSettingsData data, @Nullable final String secret) {
    try {
      OidcConfiguration configuration = toConfiguration(data, secret);
      return data.isEnabled() ? configuration : null;
    }
    catch (InvalidSettingException e) {
      if (data.isEnabled() || !e.isMissing()) {
        throw e;
      }
      return null;
    }
  }

  private static OidcConfiguration toConfiguration(final OidcSettingsData data, @Nullable final String secret) {
    Map<String, Set<String>> groupRoles = new LinkedHashMap<>();
    data.getGroupRoles().forEach((group, roles) -> groupRoles.put(group, new LinkedHashSet<>(roles)));
    return OidcConfiguration.load(name -> switch (name) {
      case OidcConfiguration.PROVIDER_NAME -> data.getProviderName();
      case OidcConfiguration.ISSUER -> data.getIssuer();
      case OidcConfiguration.CLIENT_ID -> data.getClientId();
      case OidcConfiguration.CLIENT_SECRET_ENV -> secret;
      case OidcConfiguration.REDIRECT_URI -> data.getRedirectUri();
      case OidcConfiguration.SCOPES -> data.getScopes();
      case OidcConfiguration.USERNAME_CLAIM -> data.getUsernameClaim();
      case OidcConfiguration.EMAIL_CLAIM -> data.getEmailClaim();
      case OidcConfiguration.GROUPS_CLAIM -> data.getGroupsClaim();
      case OidcConfiguration.ALGORITHMS -> data.getAllowedAlgorithms();
      case OidcConfiguration.SESSION_LIFETIME -> data.getSessionLifetimeMinutes();
      case OidcConfiguration.TOKEN_LIFETIME -> data.getTokenLifetimeDays();
      case OidcConfiguration.PROVIDER_LOGOUT -> String.valueOf(data.isProviderLogout());
      default -> null;
    }, groupRoles);
  }

  private State state() {
    State current = state;
    if (current == null) {
      synchronized (this) {
        if (state == null) {
          state = load();
        }
        current = state;
      }
    }
    return current;
  }

  private State load() {
    Optional<OidcSettingsData> saved = store.load();
    OidcSettingsData data = saved.orElseGet(this::fromProperties);
    String secret = null;
    OidcConfiguration configuration = null;
    String problem = null;
    try {
      secret = saved.isPresent() ? decrypt(data.getClientSecret()) : secretFromProperties(data.isEnabled());
      if (data.isEnabled()) {
        configuration = saved.isPresent() ? toConfiguration(data, secret) : OidcConfiguration.load(properties);
        log.info("OIDC login configured: {}", configuration);
      }
    }
    catch (InvalidSettingException e) {
      problem = e.field() + ' ' + e.problem();
      log.error("OIDC login is disabled because its configuration is invalid: {}", e.getMessage());
    }
    return new State(data, saved.isPresent(), secret, configuration, problem);
  }

  @Nullable
  private String decrypt(@Nullable final String secretId) {
    if (secretId == null) {
      return null;
    }
    try {
      return new String(secretsService.from(secretId).decrypt());
    }
    catch (RuntimeException e) { // NOSONAR named by type only, the message could quote what was read
      log.error("Could not read the stored OIDC client secret: {}", e.getClass().getName());
      throw new InvalidSettingException(OidcConfiguration.CLIENT_SECRET_ENV,
          "could not be read from the secrets store; enter it again", false);
    }
  }

  @Nullable
  private String secretFromProperties(final boolean required) {
    try {
      return OidcConfiguration.readSecret(properties);
    }
    catch (InvalidSettingException e) {
      if (required) {
        throw e;
      }
      return null;
    }
  }

  private OidcSettingsData fromProperties() {
    OidcSettingsData data = new OidcSettingsData();
    data.setEnabled(Boolean.parseBoolean(properties.apply(OidcConfiguration.ENABLED)));
    data.setProviderName(property(OidcConfiguration.PROVIDER_NAME, data.getProviderName()));
    data.setIssuer(property(OidcConfiguration.ISSUER, null));
    data.setClientId(property(OidcConfiguration.CLIENT_ID, null));
    data.setRedirectUri(property(OidcConfiguration.REDIRECT_URI, null));
    data.setScopes(property(OidcConfiguration.SCOPES, data.getScopes()));
    data.setUsernameClaim(property(OidcConfiguration.USERNAME_CLAIM, data.getUsernameClaim()));
    data.setEmailClaim(property(OidcConfiguration.EMAIL_CLAIM, data.getEmailClaim()));
    data.setGroupsClaim(property(OidcConfiguration.GROUPS_CLAIM, data.getGroupsClaim()));
    data.setAllowedAlgorithms(property(OidcConfiguration.ALGORITHMS, data.getAllowedAlgorithms()));
    data.setSessionLifetimeMinutes(
        property(OidcConfiguration.SESSION_LIFETIME, data.getSessionLifetimeMinutes()));
    data.setTokenLifetimeDays(property(OidcConfiguration.TOKEN_LIFETIME, data.getTokenLifetimeDays()));
    data.setProviderLogout(Boolean.parseBoolean(properties.apply(OidcConfiguration.PROVIDER_LOGOUT)));
    try {
      Map<String, List<String>> groupRoles = new LinkedHashMap<>();
      OidcConfiguration.parseGroupRoles(property(OidcConfiguration.GROUP_ROLES, ""))
          .forEach((group, roles) -> groupRoles.put(group, List.copyOf(roles)));
      data.setGroupRoles(groupRoles);
    }
    catch (InvalidSettingException e) {
      log.trace("Reported when the configuration is loaded", e);
    }
    return data;
  }

  @Nullable
  private String property(final String name, @Nullable final String fallback) {
    String value = properties.apply(name);
    return value == null || value.isBlank() ? fallback : value.trim();
  }

  private static boolean same(@Nullable final String one, @Nullable final String other) {
    return one != null && other != null && one.trim().equals(other.trim());
  }
}
