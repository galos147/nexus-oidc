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

  // resolved on use: user managers and realms depend on each other during startup
  private final Provider<List<UserManager>> userManagers;

  private final AnonymousManager anonymousManager;

  private final EventManager eventManager;

  private final OidcSessions sessions;

  @Autowired
  OidcAccounts(
      final OidcIdentityStore store,
      final Provider<List<UserManager>> userManagers,
      final AnonymousManager anonymousManager,
      final EventManager eventManager,
      final OidcSessions sessions)
  {
    this.store = requireNonNull(store);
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

    if (identity.groups().isEmpty()) {
      if (existing.isPresent()) {
        // sessions opened before the groups were withdrawn must lose their permissions too; ending them also drops
        // roles an administrator assigned to the user directly
        save(existing.get(), identity);
        sessions.endAllOf(existing.get().getUserId(), "no mapped group left");
      }
      throw new OidcLoginException(Reason.NOT_AUTHORIZED,
          "User " + identity.username() + " belongs to no group that is mapped to a Nexus role");
    }

    String userId = existing.map(OidcIdentityData::getUserId).orElse(identity.username());
    if (isTakenElsewhere(userId)) {
      if (existing.isPresent()) {
        sessions.endAllOf(userId, "username now belongs to another source");
      }
      throw collision(userId, "a user of another source");
    }

    if (existing.isPresent()) {
      save(existing.get(), identity);
    }
    else {
      create(userId, identity);
    }
    return userId;
  }

  Optional<OidcIdentityData> find(final String userId) {
    return store.read(userId);
  }

  private void create(final String userId, final OidcIdentity identity) throws OidcLoginException {
    if (store.read(userId).isPresent()) {
      throw collision(userId, "another OIDC user");
    }
    OidcIdentityData account = new OidcIdentityData();
    account.setUserId(userId);
    account.setIssuer(identity.issuer());
    account.setSubject(identity.subject());
    copyAttributes(identity, account);
    try {
      store.create(account);
    }
    catch (DuplicateKeyException e) { // NOSONAR lost a race, the database constraint decides
      throw collision(userId, "another OIDC user");
    }
    permissionsChanged();
  }

  private void save(final OidcIdentityData account, final OidcIdentity identity) {
    Set<String> before = Set.copyOf(account.getGroupNames());
    copyAttributes(identity, account);
    store.update(account);
    if (!before.equals(identity.groups())) {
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
        .anyMatch(user -> userId.equals(user.getUserId().toLowerCase(Locale.ROOT)));
  }

  private static OidcLoginException collision(final String userId, final String owner) {
    return new OidcLoginException(Reason.USERNAME_COLLISION, "Username " + userId + " already belongs to " + owner);
  }
}
