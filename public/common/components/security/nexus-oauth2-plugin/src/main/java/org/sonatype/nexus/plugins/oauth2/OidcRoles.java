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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.sonatype.nexus.security.config.CRole;
import org.sonatype.nexus.security.config.CUser;
import org.sonatype.nexus.security.config.CUserRoleMapping;
import org.sonatype.nexus.security.config.SecurityConfigurationManager;
import org.sonatype.nexus.security.user.UserManager;

import org.apache.shiro.authz.Permission;
import org.apache.shiro.authz.permission.RolePermissionResolver;
import org.apache.shiro.authz.permission.WildcardPermission;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Answers which Nexus roles an account has through its groups. This is the only place where something the provider says
 * turns into permissions, and it takes an administrator's mapping to do so. Roles assigned directly to the user come on
 * top, by way of the local authorizing realm, but do not open the door: without a role from here nobody signs in.
 */
@Component
@ConditionalOnOidcAvailable
class OidcRoles
{
  private static final Permission EVERYTHING = new WildcardPermission("nexus:*");

  /**
   * Whoever holds one of these can obtain any other permission, spelled as the endpoints of Nexus ask for them: by
   * changing users, roles, passwords or where they come from, or by having Nexus run code or trust a request header.
   */
  private static final List<Permission> PRIVILEGED = Stream.of("nexus:users:create", "nexus:users:update",
      "nexus:userschangepw:create", "nexus:roles:create", "nexus:roles:update", "nexus:privileges:create",
      "nexus:privileges:update", "nexus:settings:update", "nexus:ldap:create", "nexus:ldap:update",
      "nexus:capabilities:create", "nexus:capabilities:update", "nexus:tasks:create", "nexus:tasks:update",
      "nexus:script:*:add", "nexus:script:*:edit", "nexus:script:*:run")
      .<Permission>map(WildcardPermission::new)
      .toList();

  /** The same for a single script, whose name is part of the permission. */
  private static final Pattern ONE_SCRIPT = Pattern.compile("nexus:script:.+:(.+,)?(add|edit|run|\\*)(,.+)?");

  private final OidcSettings settings;

  private final SecurityConfigurationManager securityConfiguration;

  private final RolePermissionResolver permissionResolver;

  @Autowired
  OidcRoles(
      final OidcSettings settings,
      final SecurityConfigurationManager securityConfiguration,
      final RolePermissionResolver permissionResolver)
  {
    this.settings = requireNonNull(settings);
    this.securityConfiguration = requireNonNull(securityConfiguration);
    this.permissionResolver = requireNonNull(permissionResolver);
  }

  /** Empty for a disabled account, one of an earlier provider, and for everybody while OIDC is switched off. */
  Set<String> of(final OidcIdentityData account) {
    Set<String> mapped = new LinkedHashSet<>();
    if (account.isEnabled()) {
      settings.get()
          .filter(configuration -> configuration.issuer().equals(account.getIssuer()))
          .ifPresent(configuration -> account.getGroupNames()
              .forEach(group -> mapped.addAll(configuration.groupRoles().getOrDefault(group, Set.of()))));
    }
    return existing(mapped);
  }

  boolean maySignIn(final OidcIdentityData account) {
    return !of(account).isEmpty();
  }

  /** Roles that an administrator assigned to accounts directly, by user ID. */
  Map<String, Set<String>> assigned() {
    return securityConfiguration.listUserRoleMappings()
        .stream()
        .filter(mapping -> OidcUserManager.SOURCE.equals(mapping.getSource()))
        .collect(Collectors.toMap(CUserRoleMapping::getUserId, CUserRoleMapping::getRoles, (one, other) -> one));
  }

  Set<String> permissionsOf(final Set<String> roleIds) {
    Set<String> permissions = new TreeSet<>();
    existing(roleIds).forEach(role -> permissionResolver.resolvePermissionsInRole(role)
        .forEach(permission -> permissions.add(permission.toString())));
    return permissions;
  }

  /** Whether the role makes its holder an administrator, or lets them become one. */
  boolean isPrivileged(final String roleId) {
    return isAdministrator(roleId)
        || PRIVILEGED.stream().anyMatch(permission -> grants(roleId, permission))
        || permissionResolver.resolvePermissionsInRole(roleId)
            .stream()
            .anyMatch(held -> ONE_SCRIPT.matcher(held.toString()).matches());
  }

  boolean hasLocalAdministrator() {
    Set<String> active = securityConfiguration.listUsers()
        .stream()
        .filter(user -> CUser.STATUS_ACTIVE.equals(user.getStatus()))
        .map(CUser::getId)
        .collect(Collectors.toSet());
    return securityConfiguration.listUserRoleMappings()
        .stream()
        .filter(mapping -> UserManager.DEFAULT_SOURCE.equals(mapping.getSource()))
        .filter(mapping -> active.contains(mapping.getUserId()))
        .anyMatch(mapping -> mapping.getRoles().stream().anyMatch(this::isAdministrator));
  }

  private boolean isAdministrator(final String roleId) {
    return grants(roleId, EVERYTHING);
  }

  private boolean grants(final String roleId, final Permission permission) {
    return permissionResolver.resolvePermissionsInRole(roleId).stream().anyMatch(held -> held.implies(permission));
  }

  /** The given role IDs without those that Nexus does not know. */
  Set<String> existing(final Set<String> roleIds) {
    Set<String> known = new LinkedHashSet<>();
    if (!roleIds.isEmpty()) {
      securityConfiguration.readRoles(roleIds).stream().map(CRole::getId).forEach(known::add);
    }
    return known;
  }
}
