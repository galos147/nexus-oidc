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

import org.sonatype.nexus.security.authz.WildcardPermission2;
import org.sonatype.nexus.security.config.SecurityConfigurationManager;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Which roles need confirmation, by the permissions that the endpoints of Nexus really ask for.
 */
class OidcPrivilegedRolesTest
{
  @ParameterizedTest
  @ValueSource(strings = {
      "nexus:*", "nexus:*:*", "nexus:*:create,read,update",
      "nexus:users:create", "nexus:users:update", "nexus:users:*",
      "nexus:userschangepw:create", "nexus:userschangepw:*",
      "nexus:roles:create", "nexus:roles:update",
      "nexus:privileges:create", "nexus:privileges:update",
      "nexus:settings:update", "nexus:settings:read,update",
      "nexus:ldap:create", "nexus:ldap:update",
      "nexus:capabilities:create", "nexus:capabilities:update",
      "nexus:tasks:create", "nexus:tasks:update",
      "nexus:script:*:*", "nexus:script:*:add", "nexus:script:*:edit", "nexus:script:*:run", "nexus:script:*",
      "nexus:script:cleanup:edit", "nexus:script:cleanup:browse,read,run", "nexus:script:cleanup:*"})
  void rolesThatLeadToAdministratorRights(final String permission) {
    assertThat(isPrivileged(permission)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "nexus:repository-view:*:*:*", "nexus:repository-admin:*:*:read", "nexus:repository-view:script:run:edit",
      "nexus:users:read", "nexus:roles:read", "nexus:settings:read", "nexus:tasks:read,start,stop",
      "nexus:script:*:browse", "nexus:script:*:read", "nexus:script:run:read", "nexus:apikey:*"})
  void ordinaryRoles(final String permission) {
    assertThat(isPrivileged(permission)).isFalse();
  }

  private static boolean isPrivileged(final String permission) {
    return new OidcRoles(TestSettings.mapping("devs=dev"), mock(SecurityConfigurationManager.class),
        role -> List.of(new WildcardPermission2(permission))).isPrivileged("some-role");
  }
}
