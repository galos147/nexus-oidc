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
import jakarta.validation.constraints.Pattern;

/**
 * The index of a Docker proxy repository. It has no effect here, as pulling needs none, but the forms and existing
 * scripts have it.
 */
@JsonIgnoreProperties({"foreignLayerUrlWhitelist", "layerDownloadTimeoutMinutes"})
public class DockerProxyAttributes
{
  @Schema(description = "Kept for existing scripts; has no effect", allowableValues = {"HUB", "REGISTRY", "CUSTOM"},
      example = "HUB")
  @Pattern(regexp = "HUB|REGISTRY|CUSTOM")
  private final String indexType;

  @Schema(description = "Kept for existing scripts; has no effect")
  private final String indexUrl;

  @Schema(description = "Not supported; can only be false", example = "false")
  @AssertFalse(message = "Foreign layers are not cached")
  private final Boolean cacheForeignLayers;

  @JsonCreator
  public DockerProxyAttributes(
      @JsonProperty("indexType") @Nullable final String indexType,
      @JsonProperty("indexUrl") @Nullable final String indexUrl,
      @JsonProperty("cacheForeignLayers") @Nullable final Boolean cacheForeignLayers)
  {
    this.indexType = indexType;
    this.indexUrl = indexUrl;
    this.cacheForeignLayers = cacheForeignLayers;
  }

  public String getIndexType() {
    return indexType;
  }

  public String getIndexUrl() {
    return indexUrl;
  }

  public Boolean getCacheForeignLayers() {
    return cacheForeignLayers;
  }
}
