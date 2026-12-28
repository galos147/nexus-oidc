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
package org.sonatype.nexus.security;

import org.apache.shiro.authc.SimpleAuthenticationInfo;
import org.apache.shiro.subject.PrincipalCollection;

public class NexusSimpleAuthenticationInfo
    extends SimpleAuthenticationInfo
{
  public NexusSimpleAuthenticationInfo(
      final String principal,
      final char[] credentials,
      final RealmCaseMapping realmCaseMapping)
  {
    this.principals = new NexusSimplePrincipalCollection(principal, realmCaseMapping);
    this.credentials = credentials;
  }

  /**
   * Keeps the given principals as they are. The constructor of Shiro copies them, which loses their type and with it
   * that they belong to the anonymous user.
   */
  public NexusSimpleAuthenticationInfo(final PrincipalCollection principals, final Object credentials) {
    this.principals = principals;
    this.credentials = credentials;
  }
}
