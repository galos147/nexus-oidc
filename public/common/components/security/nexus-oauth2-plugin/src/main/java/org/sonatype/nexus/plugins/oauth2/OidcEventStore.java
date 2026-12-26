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

import java.util.List;

import org.sonatype.nexus.datastore.ConfigStoreSupport;
import org.sonatype.nexus.datastore.api.DataSessionSupplier;
import org.sonatype.nexus.transaction.Transactional;

import com.google.common.collect.ImmutableList;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Persists the latest {@link OidcEventData} of each account.
 */
@Component
@ConditionalOnOidcAvailable
class OidcEventStore
    extends ConfigStoreSupport<OidcEventDAO>
{
  static final int KEPT_PER_USER = 50;

  @Autowired
  OidcEventStore(final DataSessionSupplier sessionSupplier) {
    super(sessionSupplier);
  }

  @Transactional
  List<OidcEventData> browse(final String userId) {
    return ImmutableList.copyOf(dao().browse(userId, KEPT_PER_USER));
  }

  @Transactional
  void add(final OidcEventData event) {
    dao().create(event);
    dao().deleteAllButLatest(event.getUserId(), KEPT_PER_USER);
  }

  @Transactional
  void deleteAll(final String userId) {
    dao().deleteAll(userId);
  }
}
