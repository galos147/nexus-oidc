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

import java.util.Collection;
import java.util.Optional;

import org.sonatype.nexus.common.Description;
import org.sonatype.nexus.security.authz.PermissionCachingAuthorizingRealm;
import org.sonatype.nexus.security.authz.PrincipalPermissionsCacheFactory;

import org.apache.shiro.authc.AuthenticationInfo;
import org.apache.shiro.authc.AuthenticationToken;
import org.apache.shiro.authc.SimpleAuthenticationInfo;
import org.apache.shiro.authc.DisabledAccountException;
import org.apache.shiro.authc.UnknownAccountException;
import org.apache.shiro.authc.credential.AllowAllCredentialsMatcher;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.authz.SimpleAuthorizationInfo;
import org.apache.shiro.subject.PrincipalCollection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Authenticates users admitted through OIDC and grants them the Nexus roles mapped to their groups. Reuses the realm
 * name that Nexus core and UI already associate with the {@code OAuth2} user source.
 */
@Component
@ConditionalOnOidcAvailable
@Qualifier(OidcRealm.NAME)
@Description("OpenID Connect Realm")
class OidcRealm
    extends PermissionCachingAuthorizingRealm
{
  static final String NAME = "OAuth2Realm";

  private final OidcRoles roles;

  private final OidcIdentityStore store;

  @Autowired
  OidcRealm(
      final OidcRoles roles,
      final OidcIdentityStore store,
      final PrincipalPermissionsCacheFactory principalPermissionsCacheFactory)
  {
    super(NAME, principalPermissionsCacheFactory);
    this.roles = requireNonNull(roles);
    this.store = requireNonNull(store);
    setAuthenticationTokenClass(OidcAuthenticationToken.class);
    // the credential, the provider's signature, was verified before the token could be created
    setCredentialsMatcher(new AllowAllCredentialsMatcher());
    setAuthenticationCachingEnabled(false);
  }

  @Override
  protected AuthenticationInfo doGetAuthenticationInfo(final AuthenticationToken token) {
    OidcAuthenticationToken oidcToken = (OidcAuthenticationToken) token;
    OidcIdentityData account = store.read(oidcToken.getIssuer(), oidcToken.getSubject())
        .filter(found -> oidcToken.getPrincipal().equals(found.getUserId()))
        .orElseThrow(() -> new UnknownAccountException("No matching OIDC account"));
    if (!roles.maySignIn(account)) {
      throw new DisabledAccountException("The OIDC account is disabled or has no role");
    }
    return new SimpleAuthenticationInfo(account.getUserId(), oidcToken.getCredentials(), NAME);
  }

  /**
   * Must return {@code null}, never throw, for principals of other realms: Shiro asks every realm about every user.
   */
  @Override
  protected AuthorizationInfo doGetAuthorizationInfo(final PrincipalCollection principals) {
    Collection<?> userIds = principals.fromRealm(NAME);
    if (userIds.isEmpty()) {
      return null;
    }
    Optional<OidcIdentityData> account = store.read(userIds.iterator().next().toString());
    return account.isEmpty() ? null : new SimpleAuthorizationInfo(roles.of(account.get()));
  }
}
