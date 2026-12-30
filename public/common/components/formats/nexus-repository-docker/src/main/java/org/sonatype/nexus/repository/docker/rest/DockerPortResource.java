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
package org.sonatype.nexus.repository.docker.rest;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.List;
import java.util.stream.IntStream;

import org.sonatype.nexus.bootstrap.jetty.ConnectorRegistrar;
import org.sonatype.nexus.rest.Resource;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import org.apache.shiro.authz.annotation.RequiresAuthentication;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Proposes a free port in the forms for repositories.
 */
@Component
@Path("internal/ui/docker/suggest-port")
@Produces(MediaType.APPLICATION_JSON)
public class DockerPortResource
    implements Resource
{
  private static final int FIRST = 5000;

  private static final int LAST = 5999;

  private final ConnectorRegistrar registrar;

  @Autowired
  public DockerPortResource(final ConnectorRegistrar registrar) {
    this.registrar = requireNonNull(registrar);
  }

  /** @param exclude port that the form has for the other protocol */
  @GET
  @RequiresAuthentication
  @RequiresPermissions("nexus:repository-admin:docker:*:read")
  public int suggestPort(@QueryParam("exclude") final Integer exclude) {
    List<Integer> used = registrar.unavailablePorts();
    return IntStream.rangeClosed(FIRST, LAST)
        .filter(port -> exclude == null || port != exclude)
        .filter(port -> !used.contains(port))
        .filter(DockerPortResource::isFree)
        .findFirst()
        .orElseThrow(NotFoundException::new);
  }

  private static boolean isFree(final int port) {
    try (ServerSocket socket = new ServerSocket(port)) {
      return true;
    }
    catch (IOException e) {
      return false;
    }
  }
}
