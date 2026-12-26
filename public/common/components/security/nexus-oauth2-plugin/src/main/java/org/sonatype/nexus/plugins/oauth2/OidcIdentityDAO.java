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

import java.util.Optional;

import org.sonatype.nexus.datastore.api.DataAccess;

import org.apache.ibatis.annotations.Param;

/**
 * {@link OidcIdentityData} access.
 */
public interface OidcIdentityDAO
    extends DataAccess
{
  Iterable<OidcIdentityData> browse();

  Optional<OidcIdentityData> read(@Param("userId") String userId);

  Optional<OidcIdentityData> readBySubject(@Param("issuer") String issuer, @Param("subject") String subject);

  void create(OidcIdentityData identity);

  boolean update(OidcIdentityData identity);

  boolean setEnabled(@Param("userId") String userId, @Param("enabled") boolean enabled);

  boolean delete(@Param("userId") String userId);
}
