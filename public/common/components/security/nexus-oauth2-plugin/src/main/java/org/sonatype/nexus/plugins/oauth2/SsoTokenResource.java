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
import java.util.Map;
import java.util.Optional;

import org.sonatype.nexus.rest.Resource;
import org.sonatype.nexus.rest.WebApplicationMessageException;

import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.annotation.RequiresAuthentication;
import org.apache.shiro.subject.PrincipalCollection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static jakarta.ws.rs.core.MediaType.APPLICATION_JSON;
import static java.util.Objects.requireNonNull;

/**
 * Lets SSO users manage their own download token. There is no way to name another user.
 */
@Component
@ConditionalOnOidcAvailable
@Path(SsoTokenResource.PATH)
@Produces(APPLICATION_JSON)
public class SsoTokenResource
    implements Resource
{
  static final String PATH = "internal/ui/sso-token";

  private final OidcTokens tokens;

  private final OidcAudit audit;

  /** @param created {@code null} if there is no token */
  public record Token(boolean allowed, String username, OffsetDateTime created, OffsetDateTime expires)
  {
  }

  /** The only time the token itself is sent. */
  public record NewToken(String username, String token, OffsetDateTime expires)
  {
    @Override
    public String toString() {
      return "NewToken{username='" + username + "'}";
    }
  }

  @Autowired
  SsoTokenResource(final OidcTokens tokens, final OidcAudit audit) {
    this.tokens = requireNonNull(tokens);
    this.audit = requireNonNull(audit);
  }

  @GET
  @RequiresAuthentication
  public Token get() {
    String userId = currentUser();
    Optional<OidcTokens.Validity> validity = tokens.find(userId);
    return new Token(tokens.isAllowed(), userId, validity.map(OidcTokens.Validity::created).orElse(null),
        validity.map(OidcTokens.Validity::expires).orElse(null));
  }

  @POST
  @RequiresAuthentication
  public Response create() {
    String userId = currentUser();
    char[] token = tokens.create(userId).orElseThrow(SsoTokenResource::forbidden);
    audit.user("token created", userId, Map.of());
    return Response.ok(new NewToken(userId, new String(token),
        tokens.find(userId).map(OidcTokens.Validity::expires).orElse(null)))
        .header("Cache-Control", "no-store")
        .build();
  }

  @DELETE
  @RequiresAuthentication
  public void revoke() {
    String userId = currentUser();
    if (tokens.revoke(userId)) {
      audit.user("token revoked", userId, Map.of());
    }
  }

  private static String currentUser() {
    PrincipalCollection principals = SecurityUtils.getSubject().getPrincipals();
    if (principals == null || principals.fromRealm(OidcRealm.NAME).isEmpty()) {
      throw forbidden();
    }
    return principals.getPrimaryPrincipal().toString();
  }

  private static WebApplicationMessageException forbidden() {
    return new WebApplicationMessageException(Status.FORBIDDEN, "\"Download tokens are not available to this user\"",
        APPLICATION_JSON);
  }
}
