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

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nullable;

import org.sonatype.nexus.plugins.oauth2.SsoApi.AffectedUser;
import org.sonatype.nexus.plugins.oauth2.SsoApi.Event;
import org.sonatype.nexus.plugins.oauth2.SsoApi.MappedRole;
import org.sonatype.nexus.plugins.oauth2.SsoApi.Mapping;
import org.sonatype.nexus.plugins.oauth2.SsoApi.MappingPreview;
import org.sonatype.nexus.plugins.oauth2.SsoApi.UserDetails;
import org.sonatype.nexus.plugins.oauth2.SsoApi.UserPage;
import org.sonatype.nexus.plugins.oauth2.SsoApi.UserSummary;
import org.sonatype.nexus.security.SecuritySystem;
import org.sonatype.nexus.security.UserIdHelper;
import org.sonatype.nexus.security.realm.RealmManager;
import org.sonatype.nexus.security.role.RoleIdentifier;
import org.sonatype.nexus.security.user.NoSuchUserManagerException;
import org.sonatype.nexus.security.user.UserManager;
import org.sonatype.nexus.security.user.UserNotFoundException;

import org.apache.shiro.SecurityUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Everything an administrator can do about single sign-on. Callers check permissions; rules that hold for every
 * administrator are enforced here, so that they do not depend on the user interface.
 */
@Component
@ConditionalOnOidcAvailable
class OidcAdministration
{
  static final String ACTIVE = "active";

  static final String DISABLED = "disabled";

  static final String NO_ACCESS = "no-access";

  private static final int MAXIMUM_GROUP_LENGTH = 255;

  private final OidcSettings settings;

  private final OidcAccounts accounts;

  private final OidcRoles roles;

  private final OidcSessions sessions;

  private final OidcTokens tokens;

  private final OidcAudit audit;

  private final RealmManager realmManager;

  private final SecuritySystem securitySystem;

  @Autowired
  OidcAdministration(
      final OidcSettings settings,
      final OidcAccounts accounts,
      final OidcRoles roles,
      final OidcSessions sessions,
      final OidcTokens tokens,
      final OidcAudit audit,
      final RealmManager realmManager,
      final SecuritySystem securitySystem)
  {
    this.settings = requireNonNull(settings);
    this.accounts = requireNonNull(accounts);
    this.roles = requireNonNull(roles);
    this.sessions = requireNonNull(sessions);
    this.tokens = requireNonNull(tokens);
    this.audit = requireNonNull(audit);
    this.realmManager = requireNonNull(realmManager);
    this.securitySystem = requireNonNull(securitySystem);
  }

  /** @throws InvalidSettingException if refused; nothing has changed then */
  void saveSettings(final OidcSettingsData update, @Nullable final String newSecret) {
    if (update.isEnabled() && !roles.hasLocalAdministrator()) {
      throw new InvalidSettingException(OidcConfiguration.ENABLED,
          "needs an active local administrator, the way back in if the provider fails", false);
    }
    OidcSettingsData before = settings.data();
    settings.save(update, newSecret == null ? null : newSecret.toCharArray());
    if (update.isEnabled()) {
      for (String realm : List.of(OidcSafeguards.LOCAL_REALM, OidcRealm.NAME)) {
        if (!realmManager.isRealmEnabled(realm)) {
          realmManager.enableRealm(realm);
        }
      }
    }
    endSessionsWithoutAccess();
    audit.system("settings changed", differences(before, update, newSecret != null));
  }

  List<Mapping> mappings() {
    List<OidcIdentityData> all = accounts.all();
    List<Mapping> mappings = new ArrayList<>();
    settings.data().getGroupRoles().forEach((group, mapped) -> {
      Set<String> existing = roles.existing(new LinkedHashSet<>(mapped));
      mappings.add(new Mapping(group,
          mapped.stream()
              .map(role -> new MappedRole(role, existing.contains(role),
                  existing.contains(role) && roles.isPrivileged(role)))
              .toList(),
          (int) all.stream().filter(account -> account.getGroupNames().contains(group)).count()));
    });
    mappings.sort(Comparator.comparing(Mapping::group));
    return mappings;
  }

  /** What {@link #mapGroup} would do. */
  MappingPreview previewMapping(final String group, final List<String> newRoles) {
    Map<String, List<String>> current = settings.data().getGroupRoles();
    Set<String> before = new TreeSet<>(current.getOrDefault(group, List.of()));
    Set<String> after = new TreeSet<>(newRoles);
    Set<String> privileged = changed(before, after).stream()
        .filter(role -> !roles.existing(Set.of(role)).isEmpty())
        .filter(roles::isPrivileged)
        .collect(Collectors.toCollection(TreeSet::new));

    List<AffectedUser> users = new ArrayList<>();
    for (OidcIdentityData account : accounts.all()) {
      if (account.isEnabled() && account.getGroupNames().contains(group)) {
        Set<String> others = account.getGroupNames()
            .stream()
            .filter(other -> !other.equals(group))
            .flatMap(other -> current.getOrDefault(other, List.of()).stream())
            .collect(Collectors.toSet());
        Set<String> gains = roles.existing(without(without(after, before), others));
        Set<String> loses = roles.existing(without(without(before, after), others));
        if (!gains.isEmpty() || !loses.isEmpty()) {
          boolean keepsAccess = !roles.existing(union(after, others)).isEmpty();
          users.add(new AffectedUser(account.getUserId(), gains, loses, !keepsAccess));
        }
      }
    }
    boolean affectsYou = users.stream().anyMatch(user -> isCurrentUser(user.userId()) && !user.loses().isEmpty());
    return new MappingPreview(before, privileged, !privileged.isEmpty(), affectsYou, users);
  }

  void mapGroup(final String group, final List<String> newRoles, final boolean confirmed) {
    if (group == null || group.isBlank() || group.length() > MAXIMUM_GROUP_LENGTH) {
      throw new InvalidSettingException("group", "is required, with at most 255 characters", false);
    }
    requireExisting(new LinkedHashSet<>(newRoles));
    MappingPreview preview = previewMapping(group, newRoles);
    requireConfirmation(preview.privilegedRoles(), confirmed);
    settings.mapGroup(group, newRoles.stream().distinct().toList());
    endSessionsWithoutAccess();
    audit.system(newRoles.isEmpty() ? "mapping removed" : "mapping changed",
        Map.of("group", group, "before", preview.replaces(), "after", new TreeSet<>(newRoles)));
  }

  /**
   * One page of accounts, by user ID.
   *
   * @param search part of the user ID, name or email, whatever the case
   * @param page the first is 1
   */
  UserPage users(
      @Nullable final String search,
      @Nullable final String status,
      @Nullable final String role,
      @Nullable final String issuer,
      final int page,
      final int pageSize)
  {
    Map<String, Set<String>> assigned = roles.assigned();
    List<OidcIdentityData> all = accounts.all();
    // in memory: roles and status depend on the mappings, which the database cannot evaluate
    List<UserSummary> found = all.stream()
        .map(account -> summary(account, assigned.getOrDefault(account.getUserId(), Set.of())))
        .filter(user -> isBlank(search)
            || Stream.of(user.userId(), user.name(), user.email()).filter(Objects::nonNull).anyMatch(
                value -> value.toLowerCase(Locale.ROOT).contains(search.trim().toLowerCase(Locale.ROOT))))
        .filter(user -> isBlank(status) || status.equals(user.status()))
        .filter(user -> isBlank(role) || user.roles().contains(role))
        .filter(user -> isBlank(issuer) || issuer.equals(user.issuer()))
        .sorted(Comparator.comparing(UserSummary::userId))
        .toList();
    int from = (int) Math.min((page - 1L) * pageSize, found.size());
    return new UserPage(found.subList(from, Math.min(from + pageSize, found.size())), found.size(), page, pageSize,
        all.stream().map(OidcIdentityData::getIssuer).collect(Collectors.toCollection(TreeSet::new)));
  }

  Optional<UserDetails> user(final String userId) {
    return accounts.find(userId).map(account -> {
      Set<String> assigned = roles.assigned().getOrDefault(userId, Set.of());
      UserSummary summary = summary(account, assigned);
      return new UserDetails(summary, new TreeSet<>(roles.of(account)), new TreeSet<>(assigned),
          roles.permissionsOf(summary.roles()), sessions.countOf(userId),
          tokens.find(userId).map(OidcTokens.Validity::expires).orElse(null), isCurrentUser(userId),
          audit.of(userId)
              .stream()
              .map(event -> new Event(event.getOccurred(), event.getType(), event.getInitiator(), event.getDetail()))
              .toList());
    });
  }

  void setEnabled(final String userId, final boolean enabled) throws UserNotFoundException {
    if (!enabled && isCurrentUser(userId)) {
      throw new InvalidSettingException(OidcConfiguration.ENABLED, "cannot be switched off for your own account", false);
    }
    if (!accounts.setEnabled(userId, enabled)) {
      throw new UserNotFoundException(userId);
    }
    audit.user(enabled ? "enabled" : "disabled", userId, Map.of());
  }

  /** Sets the roles an account has in addition to those from its groups. */
  void setAssignedRoles(final String userId, final Set<String> newRoles, final boolean confirmed)
      throws UserNotFoundException
  {
    if (accounts.find(userId).isEmpty()) {
      throw new UserNotFoundException(userId);
    }
    Set<String> before = new TreeSet<>(roles.assigned().getOrDefault(userId, Set.of()));
    requireExisting(without(newRoles, before));
    requireConfirmation(roles.existing(changed(before, newRoles)).stream().filter(roles::isPrivileged).collect(
        Collectors.toCollection(TreeSet::new)), confirmed);
    securitySystem.setUsersRoles(userId, OidcUserManager.SOURCE, newRoles.stream()
        .map(role -> new RoleIdentifier(UserManager.DEFAULT_SOURCE, role))
        .collect(Collectors.toSet()));
    audit.user("roles changed", userId, Map.of("before", before, "after", new TreeSet<>(newRoles)));
  }

  int endSessions(final String userId) throws UserNotFoundException {
    if (accounts.find(userId).isEmpty()) {
      throw new UserNotFoundException(userId);
    }
    int ended = sessions.endAllOf(userId, "ended by an administrator");
    audit.user("sessions ended", userId, Map.of("sessions", ended));
    return ended;
  }

  void revokeToken(final String userId) throws UserNotFoundException {
    if (accounts.find(userId).isEmpty()) {
      throw new UserNotFoundException(userId);
    }
    if (tokens.revoke(userId)) {
      audit.user("token revoked", userId, Map.of());
    }
  }

  /** Forgets an account. If the provider still lets the person in, they get a new one at their next login. */
  void delete(final String userId) throws UserNotFoundException, NoSuchUserManagerException {
    if (isCurrentUser(userId)) {
      throw new InvalidSettingException("userId", "cannot be your own account", false);
    }
    securitySystem.deleteUser(userId, OidcUserManager.SOURCE);
    sessions.endAllOf(userId, "account deleted by an administrator");
    audit.system("account deleted", Map.of("userId", userId));
  }

  private void endSessionsWithoutAccess() {
    sessions.endWithoutAccess(accounts::hasAccess);
  }

  private UserSummary summary(final OidcIdentityData account, final Set<String> assigned) {
    Set<String> fromGroups = roles.of(account);
    String status = !account.isEnabled() ? DISABLED : fromGroups.isEmpty() ? NO_ACCESS : ACTIVE;
    String name = Stream.of(account.getFirstName(), account.getLastName())
        .filter(part -> !isBlank(part))
        .collect(Collectors.joining(" "));
    return new UserSummary(account.getUserId(), name.isEmpty() ? null : name, account.getEmail(), account.getIssuer(),
        mask(account.getSubject()), new TreeSet<>(union(fromGroups, assigned)),
        new TreeSet<>(account.getGroupNames()), status, account.getCreated(), account.getLastLogin());
  }

  /** Enough to compare with what the provider shows, too little to be used elsewhere. */
  private static String mask(final String subject) {
    return subject.length() <= 12 ? "\u2026" : subject.substring(0, 4) + '\u2026' + subject.substring(subject.length() - 4);
  }

  private void requireExisting(final Set<String> roleIds) {
    Set<String> unknown = without(roleIds, roles.existing(roleIds));
    if (!unknown.isEmpty()) {
      throw new InvalidSettingException("roles", "do not exist: " + String.join(", ", unknown), false);
    }
  }

  private static void requireConfirmation(final Set<String> privilegedRoles, final boolean confirmed) {
    if (!privilegedRoles.isEmpty() && !confirmed) {
      throw new InvalidSettingException("confirmed",
          "is required, because this gives or takes administrator rights: " + String.join(", ", privilegedRoles),
          false);
    }
  }

  /** Only people who signed in through OIDC have an account here; a local user may share the name. */
  private static boolean isCurrentUser(final String userId) {
    return userId.equals(UserIdHelper.get())
        && !SecurityUtils.getSubject().getPrincipals().fromRealm(OidcRealm.NAME).isEmpty();
  }

  private static Map<String, String> differences(
      final OidcSettingsData before,
      final OidcSettingsData after,
      final boolean newSecret)
  {
    Map<String, String> result = new LinkedHashMap<>();
    Map<String, Object> old = values(before);
    values(after).forEach((name, value) -> {
      if (!Objects.equals(old.get(name), value)) {
        result.put(name, old.get(name) + " -> " + value);
      }
    });
    if (newSecret) {
      result.put("clientSecret", "replaced");
    }
    return result;
  }

  private static Map<String, Object> values(final OidcSettingsData data) {
    Map<String, Object> values = new LinkedHashMap<>();
    values.put("enabled", data.isEnabled());
    values.put("providerName", data.getProviderName());
    values.put("issuer", data.getIssuer());
    values.put("clientId", data.getClientId());
    values.put("redirectUri", data.getRedirectUri());
    values.put("scopes", data.getScopes());
    values.put("usernameClaim", data.getUsernameClaim());
    values.put("emailClaim", data.getEmailClaim());
    values.put("groupsClaim", data.getGroupsClaim());
    values.put("allowedAlgorithms", data.getAllowedAlgorithms());
    values.put("sessionLifetimeMinutes", data.getSessionLifetimeMinutes());
    values.put("tokenLifetimeDays", data.getTokenLifetimeDays());
    values.put("providerLogout", data.isProviderLogout());
    return values;
  }

  private static Set<String> changed(final Set<String> before, final Set<String> after) {
    return union(without(before, after), without(after, before));
  }

  private static Set<String> without(final Set<String> from, final Set<String> removed) {
    Set<String> result = new LinkedHashSet<>(from);
    result.removeAll(removed);
    return result;
  }

  private static Set<String> union(final Set<String> one, final Set<String> other) {
    Set<String> result = new LinkedHashSet<>(one);
    result.addAll(other);
    return Collections.unmodifiableSet(result);
  }

  private static boolean isBlank(@Nullable final String value) {
    return value == null || value.isBlank();
  }
}
