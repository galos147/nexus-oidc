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

import org.sonatype.nexus.repository.docker.DockerPath.Kind;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DockerPathTest
{
  private static final String DIGEST = "sha256:" + "a".repeat(64);

  @Test
  void understandsAllAddresses() {
    assertThat(DockerPath.parse("/v2/_catalog")).isEqualTo(new DockerPath(Kind.CATALOG, null, null));
    assertThat(DockerPath.parse("/v2/app/tags/list")).isEqualTo(new DockerPath(Kind.TAGS, "app", null));
    assertThat(DockerPath.parse("/v2/a/b-c/d__e/manifests/v1.0"))
        .isEqualTo(new DockerPath(Kind.MANIFEST, "a/b-c/d__e", "v1.0"));
    assertThat(DockerPath.parse("/v2/app/manifests/" + DIGEST))
        .isEqualTo(new DockerPath(Kind.MANIFEST, "app", DIGEST));
    assertThat(DockerPath.parse("/v2/app/blobs/" + DIGEST)).isEqualTo(new DockerPath(Kind.BLOB, "app", DIGEST));
    assertThat(DockerPath.parse("/v2/app/blobs/uploads/")).isEqualTo(new DockerPath(Kind.UPLOAD, "app", null));
    assertThat(DockerPath.parse("/v2/app/blobs/uploads")).isEqualTo(new DockerPath(Kind.UPLOAD, "app", null));
    assertThat(DockerPath.parse("/v2/app/blobs/uploads/1-2")).isEqualTo(new DockerPath(Kind.UPLOAD, "app", "1-2"));
  }

  @Test
  void imagesMayBeNamedLikePartsOfAddresses() {
    assertThat(DockerPath.parse("/v2/manifests/blobs/tags/manifests/list").image()).isEqualTo("manifests/blobs/tags");
    assertThat(DockerPath.parse("/v2/blobs/uploads/blobs/uploads/").image()).isEqualTo("blobs/uploads");
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "/v2/App/tags/list", "/v2/-/tags/list", "/v2/a//b/tags/list", "/v2/a/../b/tags/list", "/v2/a/b_/tags/list",
      "/v2/app/manifests/-tag", "/v2/app/manifests/sha256:abc", "/v2/app/manifests/md5:abc", "/v2/app/blobs/latest",
      "/v2/", "/v2/app", "/v2/app/other/x", "/app/tags/list"})
  void refusesEverythingElse(final String path) {
    assertThatThrownBy(() -> DockerPath.parse(path)).isInstanceOf(DockerException.class);
  }

  @Test
  void noImageCanReachTheStoredBlobs() {
    assertThatThrownBy(() -> DockerPath.parse(DockerPath.storedBlob(DIGEST))).isInstanceOf(DockerException.class);
  }

  @Test
  void limitsTheLengthOfNames() {
    assertThat(DockerPath.isName("a".repeat(255))).isTrue();
    assertThat(DockerPath.isName("a".repeat(256))).isFalse();
  }
}
