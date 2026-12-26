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

import org.apache.shiro.authc.AuthenticationToken;

import static java.util.Objects.requireNonNull;

/**
 * Proof that the provider's ID token was validated and its owner admitted. Only this package can create one.
 */
final class OidcAuthenticationToken
    implements AuthenticationToken
{
  private final String issuer;

  private final String subject;

  private final String userId;

  OidcAuthenticationToken(final String issuer, final String subject, final String userId) {
    this.issuer = requireNonNull(issuer);
    this.subject = requireNonNull(subject);
    this.userId = requireNonNull(userId);
  }

  String getIssuer() {
    return issuer;
  }

  String getSubject() {
    return subject;
  }

  @Override
  public Object getPrincipal() {
    return userId;
  }

  @Override
  public Object getCredentials() {
    return subject;
  }

  @Override
  public String toString() {
    return "OidcAuthenticationToken{userId='" + userId + "'}";
  }
}
