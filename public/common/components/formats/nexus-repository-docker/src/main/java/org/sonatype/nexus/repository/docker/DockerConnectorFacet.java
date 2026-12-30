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

import java.io.IOException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.sonatype.nexus.bootstrap.jetty.ConnectorConfiguration;
import org.sonatype.nexus.bootstrap.jetty.ConnectorRegistrar;
import org.sonatype.nexus.repository.Facet;
import org.sonatype.nexus.repository.FacetSupport;
import org.sonatype.nexus.repository.config.Configuration;
import org.sonatype.nexus.validation.ConstraintViolationFactory;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.eclipse.jetty.http.HttpScheme;
import org.eclipse.jetty.server.HttpConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Opens the ports that a repository has for itself, if any.
 */
@Component
@Facet.Exposed
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class DockerConnectorFacet
    extends FacetSupport
{
  private static final Map<String, HttpScheme> ATTRIBUTES =
      Map.of("httpPort", HttpScheme.HTTP, "httpsPort", HttpScheme.HTTPS);

  private final ConnectorRegistrar registrar;

  private final ConstraintViolationFactory violations;

  private final List<ConnectorConfiguration> connectors = new ArrayList<>();

  /** Ports of this repository, which are free for it even though they are open. */
  private final Set<Integer> ownPorts = new HashSet<>();

  @Autowired
  DockerConnectorFacet(final ConnectorRegistrar registrar, final ConstraintViolationFactory violations) {
    this.registrar = requireNonNull(registrar);
    this.violations = requireNonNull(violations);
  }

  @Override
  protected void doValidate(final Configuration configuration) {
    Set<ConstraintViolation<?>> problems = new HashSet<>();
    Set<Integer> seen = new HashSet<>();
    ports(configuration).forEach((attribute, port) -> {
      String problem = problem(ATTRIBUTES.get(attribute), port, !seen.add(port));
      if (problem != null) {
        problems.add(violations.createViolation("attributes.docker." + attribute, problem));
      }
    });
    if (!problems.isEmpty()) {
      throw new ConstraintViolationException(problems);
    }
  }

  private String problem(final HttpScheme scheme, final int port, final boolean twice) {
    if (port < 1 || port > 65535) {
      return "Must be a port from 1 to 65535";
    }
    if (!registrar.availableSchemes().contains(scheme)) {
      return "Nexus itself does not use " + scheme.asString().toUpperCase() + ", so a repository cannot either";
    }
    if (twice) {
      return "HTTP and HTTPS need different ports";
    }
    if (ownPorts.contains(port)) {
      return null;
    }
    if (registrar.unavailablePorts().contains(port)) {
      return "Port " + port + " is already used by Nexus or another repository";
    }
    try (ServerSocket socket = new ServerSocket(port)) {
      return null;
    }
    catch (IOException e) {
      return "Port " + port + " cannot be used: " + e.getMessage();
    }
  }

  @Override
  protected void doStart() {
    ports(getRepository().getConfiguration()).forEach((attribute, port) -> {
      Connector connector = new Connector(ATTRIBUTES.get(attribute), port, getRepository().getName());
      try {
        registrar.addConnector(connector);
        connectors.add(connector);
        ownPorts.add(port);
      }
      catch (RuntimeException e) {
        // the repository still works through the general port
        log.error("Cannot open port {} for the repository {}", port, getRepository().getName(), e);
      }
    });
  }

  @Override
  protected void doStop() {
    connectors.forEach(registrar::removeConnector);
    connectors.clear();
    ownPorts.clear();
  }

  /** @return the ports by the name of their attribute */
  public static Map<String, Integer> ports(final Configuration configuration) {
    Map<String, Integer> ports = new LinkedHashMap<>();
    for (String attribute : ATTRIBUTES.keySet()) {
      // a number from JSON, or a text from a form
      Object port = configuration.attributes(DockerFormat.NAME).get(attribute);
      if (port instanceof Number number) {
        ports.put(attribute, number.intValue());
      }
      else if (port instanceof String text && !text.isBlank()) {
        ports.put(attribute, text.trim().matches("\\d{1,5}") ? Integer.parseInt(text.trim()) : -1);
      }
    }
    return ports;
  }

  /** Marks all requests that arrive at the port with the name of the repository. */
  record Connector(HttpScheme scheme, int port, String repository) implements ConnectorConfiguration
  {
    @Override
    public HttpScheme getScheme() {
      return scheme;
    }

    @Override
    public int getPort() {
      return port;
    }

    @Override
    public HttpConfiguration customize(final HttpConfiguration configuration) {
      // a copy, as the general port uses the same object
      HttpConfiguration copy = new HttpConfiguration(configuration);
      copy.addCustomizer((request, headers) -> {
        request.setAttribute(DockerRequests.PORT_REPOSITORY, repository);
        return request;
      });
      return copy;
    }
  }
}
