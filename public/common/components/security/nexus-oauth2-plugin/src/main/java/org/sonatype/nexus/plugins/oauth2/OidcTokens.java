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

import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.Optional;
import java.util.regex.Pattern;
import javax.annotation.Nullable;

import org.sonatype.nexus.security.authc.apikey.ApiKey;
import org.sonatype.nexus.security.authc.apikey.ApiKeyFactory;
import org.sonatype.nexus.security.authc.apikey.ApiKeyService;

import jakarta.inject.Provider;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Download tokens: what an OIDC user gives to Maven, curl and the like in place of a password. Each account has at
 * most one. It carries the permissions of its owner, stops working with the account, and expires, because Nexus does
 * not hear of it when the provider disables somebody.
 */
@Component
@ConditionalOnOidcAvailable
@Qualifier(OidcTokens.DOMAIN)
class OidcTokens
    implements ApiKeyFactory
{
  static final String DOMAIN = "OidcToken";

  /** Tells tokens from passwords, also for tools that search for leaked credentials. */
  static final String PREFIX = "nxsso_";

  private static final int RANDOM_BYTES = 48;

  private static final Pattern FORMAT = Pattern.compile(PREFIX + "[A-Za-z0-9_-]{64}");

  private final SecureRandom random = new SecureRandom();

  // resolved on use: the service depends on all user managers, one of which needs this class
  private final Provider<ApiKeyService> apiKeys;

  private final OidcSettings settings;

  private final OidcRoles roles;

  private final OidcIdentityStore store;

  record Validity(OffsetDateTime created, OffsetDateTime expires)
  {
  }

  @Autowired
  OidcTokens(
      final Provider<ApiKeyService> apiKeys,
      final OidcSettings settings,
      final OidcRoles roles,
      final OidcIdentityStore store)
  {
    this.apiKeys = requireNonNull(apiKeys);
    this.settings = requireNonNull(settings);
    this.roles = requireNonNull(roles);
    this.store = requireNonNull(store);
  }

  static boolean isToken(@Nullable final char[] password) {
    return password != null && FORMAT.matcher(new String(password)).matches();
  }

  @Override
  public char[] makeApiKey() {
    byte[] bytes = new byte[RANDOM_BYTES];
    random.nextBytes(bytes);
    return (PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)).toCharArray();
  }

  /** Whether the settings let users have tokens. */
  boolean isAllowed() {
    return lifetime().compareTo(Duration.ZERO) > 0;
  }

  /**
   * Replaces the user's token.
   *
   * @return the new one, which cannot be shown again; empty if this user may not have any
   */
  Optional<char[]> create(final String userId) {
    if (!isAllowed() || store.read(userId).filter(roles::maySignIn).isEmpty()) {
      return Optional.empty();
    }
    revoke(userId);
    return Optional.of(apiKeys.get().createApiKey(DOMAIN, principals(userId)));
  }

  boolean revoke(final String userId) {
    return apiKeys.get().deleteApiKey(DOMAIN, principals(userId)) > 0;
  }

  /** When the user's token was made and ends; empty if there is none that works. */
  Optional<Validity> find(final String userId) {
    return store.read(userId)
        .flatMap(account -> apiKeys.get()
            .getApiKey(DOMAIN, principals(userId))
            .filter(key -> isValid(key, account))
            .map(key -> new Validity(key.getCreated(), key.getCreated().plus(lifetime()))));
  }

  /** @return the owner's user ID if the token works and was presented together with that name */
  Optional<String> authenticate(final String username, final char[] token) {
    if (username == null || !isToken(token)) {
      return Optional.empty();
    }
    return apiKeys.get().getApiKeyByToken(DOMAIN, token).flatMap(key -> store.read(key.getPrimaryPrincipal())
        .filter(account -> account.getUserId().equalsIgnoreCase(username))
        .filter(account -> isValid(key, account))
        .filter(roles::maySignIn)
        .map(OidcIdentityData::getUserId));
  }

  private boolean isValid(final ApiKey key, final OidcIdentityData account) {
    OffsetDateTime created = key.getCreated();
    return created != null
        && created.plus(lifetime()).isAfter(OffsetDateTime.now())
        // belonged to somebody else who had this name before
        && (account.getCreated() == null || !created.isBefore(account.getCreated()));
  }

  private Duration lifetime() {
    return settings.get().map(OidcConfiguration::tokenLifetime).orElse(Duration.ZERO);
  }

  private static PrincipalCollection principals(final String userId) {
    return new SimplePrincipalCollection(userId, OidcRealm.NAME);
  }
}
