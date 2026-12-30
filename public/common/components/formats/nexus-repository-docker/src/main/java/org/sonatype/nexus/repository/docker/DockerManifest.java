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
import java.util.LinkedHashSet;
import java.util.Set;
import javax.annotation.Nullable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.sonatype.nexus.repository.docker.DockerException.Code.MANIFEST_INVALID;

/**
 * The parts of an image manifest, or of an index of manifests, that a registry has to understand.
 *
 * @param blobs the configuration and the layers
 * @param foreignBlobs layers that may be kept elsewhere, so that the registry need not have them
 * @param manifests the manifests an index consists of, one for each platform
 */
record DockerManifest(String mediaType, Set<String> blobs, Set<String> foreignBlobs, Set<String> manifests)
{
  static final int MAX_SIZE = 4 * 1024 * 1024;

  static final String DOCKER_MANIFEST = "application/vnd.docker.distribution.manifest.v2+json";

  static final String DOCKER_LIST = "application/vnd.docker.distribution.manifest.list.v2+json";

  static final String OCI_MANIFEST = "application/vnd.oci.image.manifest.v1+json";

  static final String OCI_INDEX = "application/vnd.oci.image.index.v1+json";

  private static final Set<String> TYPES = Set.of(DOCKER_MANIFEST, DOCKER_LIST, OCI_MANIFEST, OCI_INDEX);

  private static final ObjectMapper MAPPER = new ObjectMapper();

  static DockerManifest parse(@Nullable final String contentType, final byte[] content) {
    JsonNode json;
    try {
      json = MAPPER.readTree(content);
    }
    catch (IOException e) {
      throw invalid("it is not JSON");
    }
    if (json == null || !json.isObject() || json.path("schemaVersion").asInt() != 2) {
      throw invalid("only schema version 2 is supported");
    }
    String declared = json.path("mediaType").textValue();
    String mediaType = withoutParameters(contentType);
    if (mediaType == null || !TYPES.contains(mediaType)) {
      mediaType = declared;
    }
    if (mediaType == null || !TYPES.contains(mediaType)) {
      throw invalid("its media type is not supported");
    }
    if (declared != null && !declared.equals(mediaType)) {
      throw invalid("its media type differs from the content type");
    }

    Set<String> blobs = new LinkedHashSet<>();
    Set<String> foreign = new LinkedHashSet<>();
    Set<String> manifests = new LinkedHashSet<>();
    if (DOCKER_LIST.equals(mediaType) || OCI_INDEX.equals(mediaType)) {
      if (json.has("layers") || json.has("config") || !json.path("manifests").isArray()) {
        throw invalid("an index must consist of manifests");
      }
      json.path("manifests").forEach(manifest -> manifests.add(digest(manifest)));
    }
    else {
      if (json.has("manifests") || !json.path("config").isObject() || !json.path("layers").isArray()) {
        throw invalid("it must have a configuration and layers");
      }
      blobs.add(digest(json.path("config")));
      json.path("layers").forEach(layer -> (isForeign(layer) ? foreign : blobs).add(digest(layer)));
    }
    foreign.removeAll(blobs);
    return new DockerManifest(mediaType, blobs, foreign, manifests);
  }

  boolean isIndex() {
    return DOCKER_LIST.equals(mediaType) || OCI_INDEX.equals(mediaType);
  }

  /** Everything this manifest refers to. */
  Set<String> references() {
    Set<String> references = new LinkedHashSet<>(blobs);
    references.addAll(foreignBlobs);
    references.addAll(manifests);
    return references;
  }

  private static boolean isForeign(final JsonNode layer) {
    String type = layer.path("mediaType").asText();
    return !layer.path("urls").isEmpty() || type.contains(".foreign.") || type.contains(".nondistributable.");
  }

  private static String digest(final JsonNode descriptor) {
    String digest = descriptor.path("digest").textValue();
    try {
      return DockerDigest.parse(digest).toString();
    }
    catch (DockerException e) {
      throw invalid("it has a digest that is not valid");
    }
  }

  @Nullable
  private static String withoutParameters(@Nullable final String contentType) {
    return contentType == null ? null : contentType.split(";", 2)[0].trim();
  }

  private static DockerException invalid(final String reason) {
    return new DockerException(MANIFEST_INVALID, "The manifest is not valid: " + reason);
  }
}
