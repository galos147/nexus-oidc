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
package org.sonatype.nexus.repository.docker;

import java.net.ServerSocket;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.sonatype.nexus.bootstrap.jetty.ConnectorConfiguration;
import org.sonatype.nexus.bootstrap.jetty.ConnectorRegistrar;
import org.sonatype.nexus.common.collect.NestedAttributesMap;
import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.config.Configuration;
import org.sonatype.nexus.validation.ConstraintViolationFactory;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.eclipse.jetty.http.HttpScheme;
import org.eclipse.jetty.server.HttpConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DockerConnectorFacetTest
{
  private final ConnectorRegistrar registrar = mock(ConnectorRegistrar.class);

  private final ConstraintViolationFactory violations = mock(ConstraintViolationFactory.class);

  private final DockerConnectorFacet facet = new DockerConnectorFacet(registrar, violations);

  private int freePort;

  @BeforeEach
  void setUp() throws Exception {
    when(registrar.availableSchemes()).thenReturn(List.of(HttpScheme.HTTP));
    when(registrar.unavailablePorts()).thenReturn(List.of(8081));
    ConstraintViolation<?> violation = mock(ConstraintViolation.class);
    when(violations.createViolation(anyString(), anyString())).thenAnswer(call -> violation);
    try (ServerSocket socket = new ServerSocket(0)) {
      freePort = socket.getLocalPort();
    }
  }

  @Test
  void acceptsFreePortsAndNone() {
    assertThatNoException().isThrownBy(() -> facet.doValidate(ports(Map.of())));
    assertThatNoException().isThrownBy(() -> facet.doValidate(ports(Map.of("httpPort", freePort))));
    assertThatNoException().isThrownBy(() -> facet.doValidate(ports(Map.of("httpPort", "" + freePort))));
  }

  @Test
  void refusesPortsThatCannotBeUsed() throws Exception {
    try (ServerSocket taken = new ServerSocket(0)) {
      for (Object port : new Object[]{0, 65536, "x", 8081, taken.getLocalPort()}) {
        assertThatThrownBy(() -> facet.doValidate(ports(Map.of("httpPort", port))))
            .isInstanceOf(ConstraintViolationException.class);
      }
    }
    assertThatThrownBy(() -> facet.doValidate(ports(Map.of("httpsPort", freePort))))
        .isInstanceOf(ConstraintViolationException.class);
  }

  @Test
  void opensAndClosesThePort() throws Exception {
    Configuration configuration = ports(Map.of("httpPort", freePort));
    Repository repository = mock(Repository.class);
    when(repository.getName()).thenReturn("images");
    when(repository.getConfiguration()).thenReturn(configuration);
    facet.installDependencies(mock(EventManager.class));
    facet.attach(repository);
    facet.init();
    facet.start();

    ArgumentCaptor<ConnectorConfiguration> connector = ArgumentCaptor.forClass(ConnectorConfiguration.class);
    verify(registrar).addConnector(connector.capture());
    assertThat(connector.getValue().getPort()).isEqualTo(freePort);
    when(registrar.unavailablePorts()).thenReturn(List.of(8081, freePort));
    assertThatNoException().as("it may keep its port").isThrownBy(() -> facet.doValidate(configuration));

    facet.stop();
    verify(registrar).removeConnector(connector.getValue());
  }

  @Test
  void leavesTheGeneralPortAsItIs() {
    HttpConfiguration general = new HttpConfiguration();

    HttpConfiguration own = new DockerConnectorFacet.Connector(HttpScheme.HTTP, 5000, "images").customize(general);

    assertThat(general.getCustomizers()).isEmpty();
    assertThat(own.getCustomizers()).hasSize(1);
  }

  private static Configuration ports(final Map<String, Object> ports) {
    Configuration configuration = mock(Configuration.class);
    when(configuration.attributes(any()))
        .thenReturn(new NestedAttributesMap(DockerFormat.NAME, new HashMap<>(ports)));
    return configuration;
  }
}
