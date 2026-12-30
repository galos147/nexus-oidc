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
package org.sonatype.nexus.bootstrap.jetty;

import java.util.List;

import org.sonatype.nexus.bootstrap.entrypoint.jetty.JettyServer;

import org.eclipse.jetty.http.HttpScheme;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConnectorRegistrarImplTest
{
  private final JettyServer server = mock(JettyServer.class);

  private final ConnectorRegistrarImpl registrar = new ConnectorRegistrarImpl(() -> server);

  @BeforeEach
  void setUp() {
    ConnectorConfiguration main = connector(HttpScheme.HTTP, 8081);
    when(server.defaultConnectors()).thenReturn(List.of(main));
  }

  @Test
  void addsAndRemovesConnectors() {
    ConnectorConfiguration connector = connector(HttpScheme.HTTP, 5000);

    registrar.addConnector(connector);
    verify(server).addCustomConnector(connector);
    assertThat(registrar.unavailablePorts()).containsExactly(8081, 5000);

    registrar.removeConnector(connector);
    verify(server).removeCustomConnector(connector);
    assertThat(registrar.unavailablePorts()).containsExactly(8081);
  }

  @Test
  void refusesPortsInUse() {
    registrar.addConnector(connector(HttpScheme.HTTP, 5000));

    for (int port : new int[]{8081, 5000}) {
      ConnectorConfiguration second = connector(HttpScheme.HTTP, port);
      assertThatThrownBy(() -> registrar.addConnector(second)).isInstanceOf(IllegalArgumentException.class);
      verify(server, never()).addCustomConnector(second);
    }
  }

  @Test
  void refusesHttpsIfTheServerHasNone() {
    ConnectorConfiguration https = connector(HttpScheme.HTTPS, 5000);

    assertThatThrownBy(() -> registrar.addConnector(https)).isInstanceOf(UnsupportedHttpSchemeException.class);
  }

  private static ConnectorConfiguration connector(final HttpScheme scheme, final int port) {
    ConnectorConfiguration connector = mock(ConnectorConfiguration.class);
    when(connector.getScheme()).thenReturn(scheme);
    when(connector.getPort()).thenReturn(port);
    return connector;
  }
}
