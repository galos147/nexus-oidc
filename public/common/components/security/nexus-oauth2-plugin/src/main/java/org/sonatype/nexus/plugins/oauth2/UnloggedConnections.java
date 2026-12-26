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

import org.apache.http.config.RegistryBuilder;
import org.apache.http.config.SocketConfig;
import org.apache.http.conn.HttpClientConnectionManager;
import org.apache.http.conn.socket.ConnectionSocketFactory;
import org.apache.http.conn.socket.PlainConnectionSocketFactory;
import org.apache.http.conn.ssl.SSLConnectionSocketFactory;
import org.apache.http.impl.conn.DefaultManagedHttpClientConnection;
import org.apache.http.impl.conn.PoolingHttpClientConnectionManager;

/**
 * Connections that cannot log what they carry. The usual ones write all headers and bodies to the log while
 * {@code org.apache.http} is being debugged, and here those are the client secret, authorization codes and tokens.
 */
final class UnloggedConnections
{
  private static final int BUFFER_BYTES = 8 * 1024;

  private static final int MAXIMUM_CONNECTIONS = 20;

  private UnloggedConnections() {
    // static helper
  }

  static HttpClientConnectionManager newManager(final int socketTimeoutMillis) {
    PoolingHttpClientConnectionManager manager = new PoolingHttpClientConnectionManager(
        RegistryBuilder.<ConnectionSocketFactory>create()
            .register("http", PlainConnectionSocketFactory.getSocketFactory())
            // what Nexus uses for every destination that has no truststore setting of its own
            .register("https", SSLConnectionSocketFactory.getSystemSocketFactory())
            .build(),
        (route, config) -> new DefaultManagedHttpClientConnection("oidc", BUFFER_BYTES));
    manager.setMaxTotal(MAXIMUM_CONNECTIONS);
    manager.setDefaultMaxPerRoute(MAXIMUM_CONNECTIONS);
    // also covers the TLS handshake, which the request timeouts do not
    manager.setDefaultSocketConfig(SocketConfig.custom().setSoTimeout(socketTimeoutMillis).build());
    return manager;
  }
}
