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

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import jakarta.inject.Provider;

import org.sonatype.nexus.bootstrap.entrypoint.jetty.JettyServer;

import org.eclipse.jetty.http.HttpScheme;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Passes connectors on to {@link JettyServer}, which itself does not check them.
 */
@Component
public class ConnectorRegistrarImpl
    implements ConnectorRegistrar
{
  /** Asked for when a connector is needed, because not everything that uses this class has a web server. */
  private final Provider<JettyServer> server;

  private final Set<ConnectorConfiguration> added = Collections.newSetFromMap(new IdentityHashMap<>());

  @Autowired
  public ConnectorRegistrarImpl(final Provider<JettyServer> server) {
    this.server = requireNonNull(server);
  }

  @Override
  public List<HttpScheme> availableSchemes() {
    return server.get().defaultConnectors().stream().map(ConnectorConfiguration::getScheme).toList();
  }

  @Override
  public synchronized List<Integer> unavailablePorts() {
    return Stream.concat(server.get().defaultConnectors().stream(), added.stream())
        .map(ConnectorConfiguration::getPort)
        .toList();
  }

  @Override
  public synchronized void addConnector(final ConnectorConfiguration connector) {
    if (!availableSchemes().contains(connector.getScheme())) {
      throw new UnsupportedHttpSchemeException(connector.getScheme());
    }
    if (unavailablePorts().contains(connector.getPort())) {
      throw new IllegalArgumentException("Port " + connector.getPort() + " is already in use");
    }
    server.get().addCustomConnector(connector);
    added.add(connector);
  }

  @Override
  public synchronized void removeConnector(final ConnectorConfiguration connector) {
    if (added.remove(connector)) {
      server.get().removeCustomConnector(connector);
    }
  }
}
