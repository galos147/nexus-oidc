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

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DockerManifestTest
{
  private static final String A = "sha256:" + "a".repeat(64);

  private static final String B = "sha256:" + "b".repeat(64);

  private static final String C = "sha256:" + "c".repeat(64);

  @Test
  void readsAnImage() {
    DockerManifest manifest = parse(DockerManifest.OCI_MANIFEST, """
        {"schemaVersion":2,"config":{"digest":"%s"},"layers":[{"digest":"%s"},
        {"digest":"%s","urls":["https://example.com/layer"]}]}""".formatted(A, B, C));

    assertThat(manifest.isIndex()).isFalse();
    assertThat(manifest.blobs()).containsExactly(A, B);
    assertThat(manifest.foreignBlobs()).containsExactly(C);
    assertThat(manifest.requiredContent()).as("without the foreign layer").containsExactly(A, B);
  }

  @Test
  void readsAnIndex() {
    DockerManifest manifest = parse(DockerManifest.DOCKER_LIST + "; charset=utf-8", """
        {"schemaVersion":2,"mediaType":"%s","manifests":[{"digest":"%s"},{"digest":"%s"}]}"""
        .formatted(DockerManifest.DOCKER_LIST, A, B));

    assertThat(manifest.isIndex()).isTrue();
    assertThat(manifest.manifests()).containsExactly(A, B);
  }

  @Test
  void takesTheMediaTypeFromTheContentIfTheHeaderSaysNothing() {
    assertThat(parse(null, """
        {"schemaVersion":2,"mediaType":"%s","manifests":[]}""".formatted(DockerManifest.OCI_INDEX)).mediaType())
        .isEqualTo(DockerManifest.OCI_INDEX);
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "", "x", "[]", "{}", "{\"schemaVersion\":1}",
      "{\"schemaVersion\":2}",
      "{\"schemaVersion\":2,\"config\":{\"digest\":\"x\"},\"layers\":[]}",
      "{\"schemaVersion\":2,\"config\":{},\"layers\":[]}",
      // neither an image nor an index, so that no two clients read it differently
      "{\"schemaVersion\":2,\"config\":{},\"layers\":[],\"manifests\":[]}",
      "{\"schemaVersion\":2,\"mediaType\":\"application/vnd.oci.image.index.v1+json\",\"manifests\":[]}"})
  void refusesWhatIsNotAnImage(final String content) {
    assertThatThrownBy(() -> parse(DockerManifest.OCI_MANIFEST, content)).isInstanceOf(DockerException.class);
  }

  private static DockerManifest parse(final String contentType, final String content) {
    return DockerManifest.parse(contentType, content.getBytes(StandardCharsets.UTF_8));
  }
}
