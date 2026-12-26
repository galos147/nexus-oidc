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

import java.util.Set;

import javax.annotation.Nullable;

/**
 * A user as asserted by a fully validated ID token. {@code issuer} and {@code subject} identify the person; everything
 * else is descriptive.
 *
 * @param groups every group the provider names; they mean nothing until {@link OidcRoles} finds a mapping
 */
record OidcIdentity(
    String issuer,
    String subject,
    String username,
    @Nullable String firstName,
    @Nullable String lastName,
    @Nullable String email,
    Set<String> groups)
{
  /** Leaves out the personal data, in case an identity ever ends up in a message. */
  @Override
  public String toString() {
    return "OidcIdentity{username='" + username + "'}";
  }
}
