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

import org.sonatype.nexus.security.authz.DefaultRoleExemption;

import org.springframework.stereotype.Component;

/**
 * OIDC users hold the roles mapped to their groups and nothing else, so the default role given to every signed-in
 * user must not reach them. An administrator who wants them to have it can map a group to it.
 */
@Component
@ConditionalOnOidcAvailable
class OidcDefaultRoleExemption
    implements DefaultRoleExemption
{
  @Override
  public String realmName() {
    return OidcRealm.NAME;
  }
}
