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

import org.sonatype.nexus.common.time.Time;
import org.sonatype.nexus.plugins.defaultrole.DefaultRoleRealm;
import org.sonatype.nexus.security.authz.DefaultRoleExemption;
import org.sonatype.nexus.security.authz.PrincipalPermissionsCacheFactory;

import org.apache.shiro.authz.permission.WildcardPermission;
import org.apache.shiro.mgt.DefaultSecurityManager;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * What a user may do once all realms have had their say, with the real default role realm among them.
 */
class OidcEffectivePermissionsTest
{
  private final OidcIdentityStore store = mock(OidcIdentityStore.class);

  private final DefaultSecurityManager security = new DefaultSecurityManager();

  @BeforeEach
  void setUp() {
    when(store.read(anyString())).thenReturn(Optional.empty());
    OidcSettings settings = TestSettings.of(new HashMap<>(Map.of(
        "nexus.oidc.issuer", "https://idp.example.com",
        "nexus.oidc.client-id", "nexus",
        "NEXUS_OIDC_CLIENT_SECRET", "secret",
        "nexus.oidc.redirect-uri", "https://nexus.example.com/oidc/callback",
        "nexus.oidc.group-role-mapping", "devs=dev;admins=nx-admin"))::get);
    PrincipalPermissionsCacheFactory caches =
        new PrincipalPermissionsCacheFactory(true, 10, () -> Time.minutes(2), false, 1);

    OidcRealm oidc = new OidcRealm(TestSettings.roles(settings), store, mock(OidcTokens.class), () -> null, caches);
    oidc.setRolePermissionResolver(role -> List.of(new WildcardPermission("role:" + role)));
    DefaultRoleRealm defaultRole = new DefaultRoleRealm(caches,
        new StaticListableBeanFactory(Map.of("oidc", new OidcDefaultRoleExemption()))
            .getBeanProvider(DefaultRoleExemption.class));
    defaultRole.setRolePermissionResolver(role -> List.of(new WildcardPermission("role:" + role)));
    defaultRole.setRole("everyone");
    security.setRealms(List.of(defaultRole, oidc));
  }

  @Test
  void aLocalUserKeepsTheDefaultRole() {
    PrincipalCollection local = new SimplePrincipalCollection("lou", "NexusAuthenticatingRealm");

    assertThat(security.isPermitted(local, "role:everyone")).isTrue();
    assertThat(security.isPermitted(local, "role:dev")).isFalse();
  }

  @Test
  void aLimitedOidcUserHasTheMappedRoleOnly() {
    PrincipalCollection user = oidcUser("jdoe", "devs");

    assertThat(security.isPermitted(user, "role:dev")).isTrue();
    assertThat(security.isPermitted(user, "role:everyone")).isFalse();
    assertThat(security.isPermitted(user, "role:nx-admin")).isFalse();
  }

  @Test
  void anOidcAdministratorHasTheMappedRoleOnly() {
    PrincipalCollection user = oidcUser("boss", "admins");

    assertThat(security.isPermitted(user, "role:nx-admin")).isTrue();
    assertThat(security.isPermitted(user, "role:everyone")).isFalse();
  }

  @Test
  void anOidcUserWithoutMappedGroupHasNothing() {
    // the group names are those of existing Nexus roles
    PrincipalCollection user = oidcUser("mallory", "nx-admin", "everyone", "dev");

    assertThat(security.isPermitted(user, "role:nx-admin")).isFalse();
    assertThat(security.isPermitted(user, "role:everyone")).isFalse();
    assertThat(security.isPermitted(user, "role:dev")).isFalse();
  }

  @Test
  void aLocalUserDoesNotInheritFromAnOidcNamesake() {
    oidcUser("jdoe", "admins");

    assertThat(security.isPermitted(new SimplePrincipalCollection("jdoe", "NexusAuthenticatingRealm"),
        "role:nx-admin")).isFalse();
  }

  private PrincipalCollection oidcUser(final String userId, final String... groups) {
    OidcIdentityData account = new OidcIdentityData();
    account.setUserId(userId);
    account.setIssuer("https://idp.example.com");
    account.setGroupNames(Set.of(groups));
    when(store.read(userId)).thenReturn(Optional.of(account));
    return new SimplePrincipalCollection(userId, OidcRealm.NAME);
  }
}
