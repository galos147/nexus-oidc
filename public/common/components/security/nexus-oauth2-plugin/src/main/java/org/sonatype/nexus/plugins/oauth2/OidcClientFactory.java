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

import org.sonatype.nexus.httpclient.HttpClientManager;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Creates {@link OidcClient}s that use the proxy and certificate settings of Nexus.
 */
@Component
@ConditionalOnOidcAvailable
class OidcClientFactory
{
  private static final int CONNECT_TIMEOUT_MILLIS = 5_000;

  private static final int READ_TIMEOUT_MILLIS = 10_000;

  private final HttpClientManager httpClientManager;

  @Autowired
  OidcClientFactory(final HttpClientManager httpClientManager) {
    this.httpClientManager = requireNonNull(httpClientManager);
  }

  OidcClient create(final OidcConfiguration configuration) {
    return new OidcClient(configuration, new ApacheHttpSender(httpClientManager.create(plan -> {
      plan.getClient().setConnectionManager(UnloggedConnections.newManager(READ_TIMEOUT_MILLIS));
      plan.getRequest()
          .setConnectTimeout(CONNECT_TIMEOUT_MILLIS)
          .setConnectionRequestTimeout(CONNECT_TIMEOUT_MILLIS)
          .setSocketTimeout(READ_TIMEOUT_MILLIS);
    })));
  }
}
