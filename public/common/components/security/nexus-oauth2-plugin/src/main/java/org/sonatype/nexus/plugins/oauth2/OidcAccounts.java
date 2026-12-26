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

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.datastore.api.DuplicateKeyException;
import org.sonatype.nexus.plugins.oauth2.OidcLoginException.Reason;
import org.sonatype.nexus.security.anonymous.AnonymousManager;
import org.sonatype.nexus.security.authz.AuthorizationConfigurationChanged;
import org.sonatype.nexus.security.user.UserManager;
import org.sonatype.nexus.security.user.UserSearchCriteria;

import jakarta.inject.Provider;
import com.google.common.collect.ImmutableList;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Decides which Nexus account, if any, a verified identity may use. The person is recognised by issuer and subject
 * alone; the username is fixed at first login and never moves to someone else.
 */
@Component
@ConditionalOnOidcAvailable
class OidcAccounts
{
  private static final String ANONYMOUS = "anonymous";

  private final OidcIdentityStore store;

  private final OidcRoles roles;

  // resolved on use: user managers and realms depend on each other during startup
  private final Provider<List<UserManager>> userManagers;

  private final AnonymousManager anonymousManager;

  private final EventManager eventManager;

  private final OidcSessions sessions;

  @Autowired
  OidcAccounts(
      final OidcIdentityStore store,
      final OidcRoles roles,
      final Provider<List<UserManager>> userManagers,
      final AnonymousManager anonymousManager,
      final EventManager eventManager,
      final OidcSessions sessions)
  {
    this.store = requireNonNull(store);
    this.roles = requireNonNull(roles);
    this.userManagers = requireNonNull(userManagers);
    this.anonymousManager = requireNonNull(anonymousManager);
    this.eventManager = requireNonNull(eventManager);
    this.sessions = requireNonNull(sessions);
  }

  /**
   * Creates or refreshes the account of a verified identity.
   *
   * @return the Nexus user ID
   */
  String admit(final OidcIdentity identity) throws OidcLoginException {
    Optional<OidcIdentityData> existing = store.read(identity.issuer(), identity.subject());
    if (existing.isPresent() && !existing.get().isEnabled()) {
      sessions.endAllOf(existing.get().getUserId(), "account is disabled");
      throw new OidcLoginException(Reason.ACCOUNT_DISABLED,
          "Account " + existing.get().getUserId() + " has been disabled in Nexus");
    }
    OidcIdentityData account = existing.orElseGet(() -> newAccount(identity));
    Set<String> groupsBefore = Set.copyOf(account.getGroupNames());
    copyAttributes(identity, account);
    String userId = account.getUserId();
    if (!roles.maySignIn(account)) {
      if (existing.isPresent()) {
        // sessions opened before the groups were withdrawn must lose their permissions too; ending them also drops
        // roles an administrator assigned to the user directly
        save(account, groupsBefore);
        sessions.endAllOf(userId, "no mapped group left");
      }
      throw new OidcLoginException(Reason.NOT_AUTHORIZED,
          "User " + identity.username() + " belongs to no group that is mapped to a Nexus role");
    }
    if (isTakenElsewhere(userId)) {
      if (existing.isPresent()) {
        sessions.endAllOf(userId, "username now belongs to another source");
      }
      throw collision(userId, "a user of another source");
    }
    account.setLastLogin(OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS));
    if (existing.isPresent()) {
      save(account, groupsBefore);
    }
    else {
      account.setCreated(account.getLastLogin());
      create(account);
    }
    return userId;
  }

  Optional<OidcIdentityData> find(final String issuer, final String subject) {
    return store.read(issuer, subject);
  }

  List<OidcIdentityData> all() {
    return ImmutableList.copyOf(store.browse());
  }

  /**
   * Allows or forbids an account to sign in. Disabling also ends its sessions.
   *
   * @return whether there is such an account
   */
  boolean setEnabled(final String userId, final boolean enabled) {
    if (!store.setEnabled(userId, enabled)) {
      return false;
    }
    if (!enabled) {
      sessions.endAllOf(userId, "account disabled by an administrator");
    }
    permissionsChanged();
    return true;
  }

  /** Whether an account by this name exists and may currently sign in. */
  boolean hasAccess(final String userId) {
    return store.read(userId).filter(roles::maySignIn).isPresent();
  }

  Optional<OidcIdentityData> find(final String userId) {
    return store.read(userId);
  }

  private static OidcIdentityData newAccount(final OidcIdentity identity) {
    OidcIdentityData account = new OidcIdentityData();
    account.setUserId(identity.username());
    account.setIssuer(identity.issuer());
    account.setSubject(identity.subject());
    return account;
  }

  private void create(final OidcIdentityData account) throws OidcLoginException {
    if (store.read(account.getUserId()).isPresent()) {
      throw collision(account.getUserId(), "another OIDC user");
    }
    try {
      store.create(account);
    }
    catch (DuplicateKeyException e) { // NOSONAR lost a race, the database constraint decides
      throw collision(account.getUserId(), "another OIDC user");
    }
    permissionsChanged();
  }

  private void save(final OidcIdentityData account, final Set<String> groupsBefore) {
    store.update(account);
    if (!groupsBefore.equals(account.getGroupNames())) {
      permissionsChanged();
    }
  }

  private static void copyAttributes(final OidcIdentity identity, final OidcIdentityData account) {
    account.setFirstName(identity.firstName());
    account.setLastName(identity.lastName());
    account.setEmail(identity.email());
    account.setGroupNames(identity.groups());
  }

  private void permissionsChanged() {
    eventManager.post(new AuthorizationConfigurationChanged());
  }

  private boolean isTakenElsewhere(final String userId) {
    if (ANONYMOUS.equalsIgnoreCase(userId)
        || userId.equalsIgnoreCase(anonymousManager.getConfiguration().getUserId())) {
      return true;
    }
    return userManagers.get()
        .stream()
        .filter(manager -> !OidcUserManager.SOURCE.equals(manager.getSource()))
        // the search ignores case but also matches longer names
        .flatMap(manager -> manager.searchUsers(new UserSearchCriteria(userId, Set.of(), manager.getSource())).stream())
        // once assigned a role, accounts of this module are found through others too; issuer and subject keep them apart
        .filter(user -> !OidcUserManager.SOURCE.equals(user.getSource()))
        .anyMatch(user -> userId.equals(user.getUserId().toLowerCase(Locale.ROOT)));
  }

  private static OidcLoginException collision(final String userId, final String owner) {
    return new OidcLoginException(Reason.USERNAME_COLLISION, "Username " + userId + " already belongs to " + owner);
  }
}
