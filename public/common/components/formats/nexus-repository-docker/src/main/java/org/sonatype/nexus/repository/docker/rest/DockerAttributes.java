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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import jakarta.validation.constraints.AssertFalse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * How clients reach a Docker repository. They can always do so by its name in the path, so {@code pathEnabled} does not
 * matter.
 */
@JsonIgnoreProperties("pathEnabled")
public class DockerAttributes
{
  @Schema(description = "Whether clients have to log in even if Nexus allows anonymous access", example = "true")
  @NotNull
  private final Boolean forceBasicAuth;

  @Schema(description = "Port for this repository alone, with HTTP", example = "8082")
  @Min(1)
  @Max(65535)
  private final Integer httpPort;

  @Schema(description = "Port for this repository alone, with HTTPS", example = "8083")
  @Min(1)
  @Max(65535)
  private final Integer httpsPort;

  @Schema(description = "Not supported; can only be false", example = "false")
  @AssertFalse(message = "Version 1 of the registry API is not supported")
  private final Boolean v1Enabled;

  @Schema(description = "Not supported; can only be empty")
  @Size(max = 0, message = "Subdomains are not supported")
  private final String subdomain;

  @JsonCreator
  public DockerAttributes(
      @JsonProperty("forceBasicAuth") final Boolean forceBasicAuth,
      @JsonProperty("httpPort") @Nullable final Integer httpPort,
      @JsonProperty("httpsPort") @Nullable final Integer httpsPort,
      @JsonProperty("v1Enabled") @Nullable final Boolean v1Enabled,
      @JsonProperty("subdomain") @Nullable final String subdomain)
  {
    this.forceBasicAuth = forceBasicAuth;
    this.httpPort = httpPort;
    this.httpsPort = httpsPort;
    this.v1Enabled = v1Enabled;
    this.subdomain = subdomain;
  }

  public Boolean getForceBasicAuth() {
    return forceBasicAuth;
  }

  public Integer getHttpPort() {
    return httpPort;
  }

  public Integer getHttpsPort() {
    return httpsPort;
  }

  public Boolean getV1Enabled() {
    return v1Enabled;
  }

  public String getSubdomain() {
    return subdomain;
  }
}
