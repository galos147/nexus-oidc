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

import java.util.LinkedHashSet;
import java.util.Set;

import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.security.config.SecurityConfigurationManager;
import org.sonatype.nexus.security.role.RoleIdentifier;
import org.sonatype.nexus.security.user.AbstractReadOnlyUserManager;
import org.sonatype.nexus.security.user.NoSuchRoleMappingException;
import org.sonatype.nexus.security.user.User;
import org.sonatype.nexus.security.user.UserNotFoundException;
import org.sonatype.nexus.security.user.UserSearchCriteria;
import org.sonatype.nexus.security.user.UserStatus;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Presents OIDC accounts as Nexus users. They are maintained by logging in and on the single
 * sign-on pages; here they can only be deleted.
 */
@Component
@ConditionalOnOidcAvailable
@Qualifier(OidcUserManager.SOURCE)
class OidcUserManager
    extends AbstractReadOnlyUserManager
{
  static final String SOURCE = "OAuth2";

  private final OidcSettings settings;

  private final OidcRoles roles;

  private final OidcIdentityStore store;

  private final OidcEventStore events;

  private final OidcTokens tokens;

  private final SecurityConfigurationManager securityConfiguration;

  @Autowired
  OidcUserManager(
      final OidcSettings settings,
      final OidcRoles roles,
      final OidcIdentityStore store,
      final OidcEventStore events,
      final OidcTokens tokens,
      final SecurityConfigurationManager securityConfiguration,
      final EventManager eventManager)
  {
    super(eventManager);
    this.settings = requireNonNull(settings);
    this.roles = requireNonNull(roles);
    this.store = requireNonNull(store);
    this.events = requireNonNull(events);
    this.tokens = requireNonNull(tokens);
    this.securityConfiguration = requireNonNull(securityConfiguration);
  }

  @Override
  public String getSource() {
    return SOURCE;
  }

  @Override
  public String getAuthenticationRealmName() {
    return OidcRealm.NAME;
  }

  @Override
  public boolean isConfigured() {
    return settings.get().isPresent();
  }

  @Override
  public Set<User> listUsers() {
    Set<User> users = new LinkedHashSet<>();
    store.browse().forEach(account -> users.add(toUser(account)));
    return users;
  }

  @Override
  public Set<String> listUserIds() {
    Set<String> userIds = new LinkedHashSet<>();
    store.browse().forEach(account -> userIds.add(account.getUserId()));
    return userIds;
  }

  @Override
  public Set<User> searchUsers(final UserSearchCriteria criteria) {
    return filterListInMemory(listUsers(), criteria);
  }

  @Override
  public User getUser(final String userId) throws UserNotFoundException {
    return store.read(userId).map(this::toUser).orElseThrow(() -> new UserNotFoundException(userId));
  }

  @Override
  public User getUser(final String userId, final Set<String> roleIds) throws UserNotFoundException {
    return getUser(userId);
  }

  @Override
  public User doDeleteUser(final String userId) throws UserNotFoundException {
    User user = getUser(userId);
    // the mapping is keyed by name only, and would otherwise pass to the next person given this username
    try {
      securityConfiguration.deleteUserRoleMapping(userId, SOURCE);
    }
    catch (NoSuchRoleMappingException e) {
      log.trace("No role mapping for {}", userId, e);
    }
    // Nexus purges keys by user source, but they are stored by realm
    tokens.revoke(userId);
    store.delete(userId);
    events.deleteAll(userId);
    return user;
  }

  private User toUser(final OidcIdentityData account) {
    User user = new User();
    user.setUserId(account.getUserId());
    user.setSource(SOURCE);
    user.setFirstName(account.getFirstName());
    user.setLastName(account.getLastName());
    user.setEmailAddress(account.getEmail());
    user.setStatus(account.isEnabled() ? UserStatus.active : UserStatus.disabled);
    user.setReadOnly(true);
    roles.of(account).forEach(role -> user.addRole(new RoleIdentifier(SOURCE, role)));
    return user;
  }
}
