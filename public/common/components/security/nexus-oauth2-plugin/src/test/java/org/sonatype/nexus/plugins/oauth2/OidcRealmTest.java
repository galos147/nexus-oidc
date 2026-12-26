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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.common.time.Time;
import org.sonatype.nexus.security.authz.PrincipalPermissionsCacheFactory;
import org.sonatype.nexus.security.config.SecurityConfigurationManager;
import org.sonatype.nexus.security.role.RoleIdentifier;
import org.sonatype.nexus.security.user.NoSuchRoleMappingException;
import org.sonatype.nexus.security.user.User;
import org.sonatype.nexus.security.user.UserNotFoundException;
import org.sonatype.nexus.security.user.UserSearchCriteria;
import org.sonatype.nexus.security.user.UserStatus;

import org.apache.shiro.authc.AuthenticationInfo;
import org.apache.shiro.authc.DisabledAccountException;
import org.apache.shiro.authc.UnknownAccountException;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.authz.permission.WildcardPermission;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * How stored accounts surface in Nexus: the realm and the user manager.
 */
class OidcRealmTest
{
  private final OidcIdentityStore store = mock(OidcIdentityStore.class);

  private final OidcEventStore events = mock(OidcEventStore.class);

  private final OidcTokens tokens = mock(OidcTokens.class);

  private final SecurityConfigurationManager securityConfiguration = mock(SecurityConfigurationManager.class);

  private OidcIdentityData account;

  private OidcRoles roles;

  private OidcRealm realm;

  private OidcUserManager userManager;

  @BeforeEach
  void setUp() {
    account = new OidcIdentityData();
    account.setUserId("jdoe");
    account.setIssuer("https://idp.example.com");
    account.setSubject("sub-1");
    account.setFirstName("Jo");
    account.setLastName("Doe");
    account.setEmail("jdoe@example.com");
    account.setGroupNames(Set.of("devs", "no-longer-mapped", "nx-admin"));
    when(store.read("jdoe")).thenReturn(Optional.of(account));
    when(store.read("https://idp.example.com", "sub-1")).thenReturn(Optional.of(account));
    when(store.browse()).thenReturn(List.of(account));

    OidcSettings settings = TestSettings.of(new HashMap<>(Map.of(
        "nexus.oidc.issuer", "https://idp.example.com",
        "nexus.oidc.client-id", "nexus",
        "NEXUS_OIDC_CLIENT_SECRET", "secret",
        "nexus.oidc.redirect-uri", "https://nexus.example.com/oidc/callback",
        "nexus.oidc.group-role-mapping", "devs=dev,reader,deleted-role"))::get);

    roles = TestSettings.roles(settings);
    realm = new OidcRealm(roles, store, tokens, () -> null,
        new PrincipalPermissionsCacheFactory(true, 10, () -> Time.minutes(2), false, 1));
    realm.setRolePermissionResolver(role -> List.of(new WildcardPermission("role:" + role)));
    userManager = new OidcUserManager(settings, roles, store, events, tokens, securityConfiguration, mock(EventManager.class));
  }

  @Test
  void authenticatesAStoredIdentity() {
    AuthenticationInfo info = realm.getAuthenticationInfo(token("sub-1", "jdoe"));

    assertThat(info.getPrincipals().getPrimaryPrincipal()).isEqualTo("jdoe");
    assertThat(info.getPrincipals().getRealmNames()).containsExactly("OAuth2Realm");
  }

  @Test
  void refusesAnUnknownSubjectOrAMismatchedAccountName() {
    assertThatExceptionOfType(UnknownAccountException.class)
        .isThrownBy(() -> realm.getAuthenticationInfo(token("sub-2", "jdoe")));
    assertThatExceptionOfType(UnknownAccountException.class)
        .isThrownBy(() -> realm.getAuthenticationInfo(token("sub-1", "admin")));
  }

  @Test
  void leavesPasswordLoginsToTheLocalRealm() {
    assertThat(realm.supports(new UsernamePasswordToken("jdoe", "password"))).isFalse();
    assertThat(realm.supports(token("sub-1", "jdoe"))).isTrue();
  }

  @Test
  void grantsExactlyTheRolesMappedFromGroups() {
    assertThat(realm.isPermitted(principals("jdoe", OidcRealm.NAME), "role:dev")).isTrue();
    assertThat(realm.isPermitted(principals("jdoe", OidcRealm.NAME), "role:reader")).isTrue();
    // group names never act as role names, and removed mappings stop working at once
    assertThat(realm.hasRole(principals("jdoe", OidcRealm.NAME), "nx-admin")).isFalse();
    assertThat(realm.isPermitted(principals("jdoe", OidcRealm.NAME), "role:nx-admin")).isFalse();
    assertThat(realm.hasRole(principals("jdoe", OidcRealm.NAME), "no-longer-mapped")).isFalse();
  }

  @Test
  void grantsNothingToTheSameNameFromAnotherRealm() {
    assertThatNoException().isThrownBy(
        () -> assertThat(realm.isPermitted(principals("jdoe", "NexusAuthenticatingRealm"), "role:dev")).isFalse());
  }

  @Test
  void grantsNothingOnceTheAccountIsGone() {
    when(store.read("jdoe")).thenReturn(Optional.empty());

    assertThat(realm.isPermitted(principals("jdoe", OidcRealm.NAME), "role:dev")).isFalse();
  }

  @Test
  void aDisabledAccountCannotSignInAndHasNoRoles() throws Exception {
    account.setEnabled(false);

    assertThatExceptionOfType(DisabledAccountException.class)
        .isThrownBy(() -> realm.getAuthenticationInfo(token("sub-1", "jdoe")));
    assertThat(realm.isPermitted(principals("jdoe", OidcRealm.NAME), "role:dev")).isFalse();
    assertThat(userManager.getUser("jdoe").getStatus()).isEqualTo(UserStatus.disabled);
  }

  @Test
  void anAccountOfAnEarlierProviderHasNoRoles() {
    account.setIssuer("https://former.example.com");

    assertThat(realm.isPermitted(principals("jdoe", OidcRealm.NAME), "role:dev")).isFalse();
    assertThat(roles.maySignIn(account)).isFalse();
  }

  @Test
  void aDeletedRoleGrantsNothing() {
    assertThat(roles.of(account)).containsExactlyInAnyOrder("dev", "reader");
  }

  @Test
  void theTokenDoesNotRevealTheSubject() {
    assertThat(token("sub-1", "jdoe").toString()).doesNotContain("sub-1");
  }

  @Test
  void invalidSettingsDisableTheRealmInsteadOfBreakingStartup() {
    OidcSettings broken = TestSettings.of(name -> null);
    OidcRealm disabled = new OidcRealm(TestSettings.roles(broken), store, tokens, () -> null,
        new PrincipalPermissionsCacheFactory(true, 10, () -> Time.minutes(2), false, 1));

    assertThat(broken.get()).isEmpty();
    assertThat(disabled.isPermitted(principals("jdoe", OidcRealm.NAME), "role:dev")).isFalse();
  }

  @Test
  void presentsAccountsAsNexusUsers() throws Exception {
    User user = userManager.getUser("jdoe");

    assertThat(user.getSource()).isEqualTo("OAuth2");
    assertThat(user.getStatus()).isEqualTo(UserStatus.active);
    assertThat(user.getEmailAddress()).isEqualTo("jdoe@example.com");
    assertThat(user.getRoles()).extracting(RoleIdentifier::getRoleId).containsExactlyInAnyOrder("dev", "reader");
    assertThat(userManager.getAuthenticationRealmName()).isEqualTo(OidcRealm.NAME);
    assertThat(userManager.supportsWrite()).isFalse();
    assertThatExceptionOfType(UserNotFoundException.class).isThrownBy(() -> userManager.getUser("nobody"));
  }

  @Test
  void findsAccountsBySearch() {
    assertThat(userManager.searchUsers(new UserSearchCriteria("jd"))).extracting(User::getUserId)
        .containsExactly("jdoe");
    assertThat(userManager.searchUsers(new UserSearchCriteria("other"))).isEmpty();
  }

  @Test
  void deletingAnAccountAlsoDropsItsRoleMappingSoTheNameCanBeReusedSafely() throws Exception {
    when(store.delete("jdoe")).thenReturn(true);

    userManager.deleteUser("jdoe");

    verify(store).delete("jdoe");
    verify(securityConfiguration).deleteUserRoleMapping("jdoe", "OAuth2");
    // nor may the next person see what this one did
    verify(events).deleteAll("jdoe");
    verify(tokens).revoke("jdoe");
  }

  @Test
  void deletingAnAccountWithoutRoleMappingSucceeds() throws Exception {
    when(store.delete("jdoe")).thenReturn(true);
    doThrow(new NoSuchRoleMappingException("jdoe")).when(securityConfiguration).deleteUserRoleMapping("jdoe", "OAuth2");

    userManager.deleteUser("jdoe");

    verify(store).delete("jdoe");
  }

  private static OidcAuthenticationToken token(final String subject, final String userId) {
    return new OidcAuthenticationToken("https://idp.example.com", subject, userId);
  }

  private static SimplePrincipalCollection principals(final String userId, final String realmName) {
    return new SimplePrincipalCollection(userId, realmName);
  }
}
