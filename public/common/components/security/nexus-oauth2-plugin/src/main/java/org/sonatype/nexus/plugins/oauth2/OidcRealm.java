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
import java.util.Set;

import org.sonatype.nexus.common.Description;
import org.sonatype.nexus.security.authz.PermissionCachingAuthorizingRealm;
import org.sonatype.nexus.security.authz.PrincipalPermissionsCacheFactory;

import jakarta.inject.Provider;
import jakarta.servlet.http.HttpServletRequest;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authc.AuthenticationInfo;
import org.apache.shiro.authc.AuthenticationToken;
import org.apache.shiro.authc.SimpleAuthenticationInfo;
import org.apache.shiro.authc.DisabledAccountException;
import org.apache.shiro.authc.IncorrectCredentialsException;
import org.apache.shiro.authc.UnknownAccountException;
import org.apache.shiro.authc.UsernamePasswordToken;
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

  /**
   * Where repository content is served from: in general, and for Docker clients. The container has already resolved the
   * address to it.
   */
  private static final Set<String> REPOSITORIES = Set.of("/repository", "/v2");

  private final OidcRoles roles;

  private final OidcIdentityStore store;

  private final OidcTokens tokens;

  private final Provider<HttpServletRequest> request;

  @Autowired
  OidcRealm(
      final OidcRoles roles,
      final OidcIdentityStore store,
      final OidcTokens tokens,
      final Provider<HttpServletRequest> request,
      final PrincipalPermissionsCacheFactory principalPermissionsCacheFactory)
  {
    super(NAME, principalPermissionsCacheFactory);
    this.roles = requireNonNull(roles);
    this.store = requireNonNull(store);
    this.tokens = requireNonNull(tokens);
    this.request = requireNonNull(request);
    setAuthenticationTokenClass(OidcAuthenticationToken.class);
    // the credential, the provider's signature, was verified before the token could be created
    setCredentialsMatcher(new AllowAllCredentialsMatcher());
    setAuthenticationCachingEnabled(false);
  }

  @Override
  public boolean supports(final AuthenticationToken token) {
    return super.supports(token)
        || (token instanceof UsernamePasswordToken password && OidcTokens.isToken(password.getPassword()));
  }

  @Override
  protected AuthenticationInfo doGetAuthenticationInfo(final AuthenticationToken token) {
    if (token instanceof UsernamePasswordToken password) {
      return authenticateDownload(password);
    }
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
   * Access tokens open repository content and nothing else. They end up in configuration files, so they must be worth
   * less than the session they were made in: no user interface, no REST API, no confirming of a password.
   */
  private AuthenticationInfo authenticateDownload(final UsernamePasswordToken token) {
    if (!REPOSITORIES.contains(request.get().getServletPath())
        // Shiro would store the user in a session that exists already
        || SecurityUtils.getSubject().getSession(false) != null) {
      throw new IncorrectCredentialsException("Access tokens only give access to repository content");
    }
    return tokens.authenticate(token.getUsername(), token.getPassword())
        .map(userId -> new SimpleAuthenticationInfo(userId, token.getCredentials(), NAME))
        .orElseThrow(() -> new IncorrectCredentialsException("Unknown or expired access token"));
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
