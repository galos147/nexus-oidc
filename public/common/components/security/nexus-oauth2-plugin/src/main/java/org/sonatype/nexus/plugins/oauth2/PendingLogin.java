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

import javax.annotation.Nullable;

import com.nimbusds.oauth2.sdk.id.State;
import com.nimbusds.oauth2.sdk.pkce.CodeVerifier;
import com.nimbusds.openid.connect.sdk.Nonce;

/**
 * Secrets of one login attempt, kept on the server between the redirect to the provider and its callback.
 *
 * @param configuration the settings under which the login was started
 * @param returnTo UI fragment to open afterwards, already validated
 */
record PendingLogin(
    @Nullable OidcConfiguration configuration,
    State state,
    Nonce nonce,
    CodeVerifier verifier,
    String returnTo)
{
  static PendingLogin create(@Nullable final OidcConfiguration configuration, final String returnTo) {
    return new PendingLogin(configuration, new State(32), new Nonce(32), new CodeVerifier(), returnTo);
  }

  @Override
  public String toString() {
    return "PendingLogin";
  }
}
