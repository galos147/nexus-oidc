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

import org.sonatype.nexus.repository.rest.api.AbstractHostedRepositoriesApiResource;
import org.sonatype.nexus.repository.rest.api.FormatAndType;
import org.sonatype.nexus.repository.rest.api.RepositoriesApiResourceV1;
import org.sonatype.nexus.repository.rest.api.model.AbstractApiRepository;
import org.sonatype.nexus.repository.rest.api.model.DockerHostedStorageAttributes;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Response;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static org.sonatype.nexus.rest.ApiDocConstants.API_REPOSITORY_MANAGEMENT;
import static org.sonatype.nexus.rest.ApiDocConstants.AUTHENTICATION_REQUIRED;
import static org.sonatype.nexus.rest.ApiDocConstants.BAD_REQUEST;
import static org.sonatype.nexus.rest.ApiDocConstants.INSUFFICIENT_PERMISSIONS;
import static org.sonatype.nexus.rest.ApiDocConstants.REPOSITORY_CREATED;
import static org.sonatype.nexus.rest.ApiDocConstants.REPOSITORY_UPDATED;

/**
 * Manages Docker hosted repositories.
 */
@Tag(name = API_REPOSITORY_MANAGEMENT)
@Component
@Path(RepositoriesApiResourceV1.RESOURCE_URI + "/docker/hosted")
public class DockerHostedRepositoriesApiResource
    extends AbstractHostedRepositoriesApiResource<DockerHostedStorageAttributes, DockerHostedRepositoryApiRequest>
{
  @Autowired
  public void setConfigurationConverter(
      final DockerHostedRepositoryApiRequestToConfigurationConverter configurationConverter)
  {
    super.setConfigurationConverter(configurationConverter);
  }

  @Operation(summary = "Create Docker hosted repository")
  @ApiResponse(responseCode = "201", description = REPOSITORY_CREATED)
  @ApiResponse(responseCode = "400", description = BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = AUTHENTICATION_REQUIRED)
  @ApiResponse(responseCode = "403", description = INSUFFICIENT_PERMISSIONS)
  @POST
  @Override
  public Response createRepository(final DockerHostedRepositoryApiRequest request) {
    return super.createRepository(request);
  }

  @Operation(summary = "Update Docker hosted repository")
  @ApiResponse(responseCode = "204", description = REPOSITORY_UPDATED)
  @ApiResponse(responseCode = "400", description = BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = AUTHENTICATION_REQUIRED)
  @ApiResponse(responseCode = "403", description = INSUFFICIENT_PERMISSIONS)
  @PUT
  @Path("/{repositoryName}")
  @Override
  public Response updateRepository(
      final DockerHostedRepositoryApiRequest request,
      @Parameter(description = "Name of the repository to update") @PathParam("repositoryName") final String name)
  {
    return super.updateRepository(request, name);
  }

  @Operation(summary = "Get repository")
  @GET
  @Path("/{repositoryName}")
  @Override
  public AbstractApiRepository getRepository(
      @Parameter(hidden = true) @BeanParam final FormatAndType formatAndType,
      @PathParam("repositoryName") final String name)
  {
    return super.getRepository(formatAndType, name);
  }
}
