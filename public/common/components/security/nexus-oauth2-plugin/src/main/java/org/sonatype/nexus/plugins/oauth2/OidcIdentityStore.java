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

import org.sonatype.nexus.datastore.ConfigStoreSupport;
import org.sonatype.nexus.datastore.api.DataSessionSupplier;
import org.sonatype.nexus.transaction.Transactional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Persists {@link OidcIdentityData}.
 */
@Component
@ConditionalOnOidcAvailable
class OidcIdentityStore
    extends ConfigStoreSupport<OidcIdentityDAO>
{
  @Autowired
  OidcIdentityStore(final DataSessionSupplier sessionSupplier) {
    super(sessionSupplier);
  }

  @Transactional
  Iterable<OidcIdentityData> browse() {
    return dao().browse();
  }

  @Transactional
  Optional<OidcIdentityData> read(final String userId) {
    return dao().read(userId);
  }

  @Transactional
  Optional<OidcIdentityData> read(final String issuer, final String subject) {
    return dao().readBySubject(issuer, subject);
  }

  @Transactional
  void create(final OidcIdentityData identity) {
    dao().create(identity);
  }

  /** Records a login. Leaves {@code enabled} alone, which an administrator may be changing at this moment. */
  @Transactional
  boolean update(final OidcIdentityData identity) {
    return dao().update(identity);
  }

  @Transactional
  boolean setEnabled(final String userId, final boolean enabled) {
    return dao().setEnabled(userId, enabled);
  }

  @Transactional
  boolean delete(final String userId) {
    return dao().delete(userId);
  }
}
