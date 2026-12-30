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
import java.util.Map;
import java.util.Set;

import org.sonatype.nexus.common.hash.HashAlgorithm;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.content.fluent.FluentAssetBuilder;
import org.sonatype.nexus.repository.content.fluent.FluentAssets;
import org.sonatype.nexus.repository.content.fluent.FluentBlobs;
import org.sonatype.nexus.repository.content.fluent.FluentComponents;
import org.sonatype.nexus.repository.content.store.FormatStoreManager;
import org.sonatype.nexus.repository.view.Payload;
import org.sonatype.nexus.repository.view.payloads.BytesPayload;
import org.sonatype.nexus.repository.view.payloads.TempBlob;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DockerRestoreTest
{
  private static final String CONFIG = "sha256:" + "a".repeat(64);

  private static final String FOREIGN = "sha256:" + "b".repeat(64);

  private static final byte[] MANIFEST = """
      {"schemaVersion": 2, "mediaType": "%1$s", "config": {"digest": "%2$s", "size": 1}, "layers": [
        {"mediaType": "application/vnd.docker.image.rootfs.foreign.diff.tar.gzip", "digest": "%3$s", "size": 1,
         "urls": ["https://example.com/layer"]}]}""".formatted(DockerManifest.DOCKER_MANIFEST, CONFIG, FOREIGN)
      .getBytes(StandardCharsets.UTF_8);

  private final DockerReferenceStore references = mock();

  private final FluentAssets assets = mock();

  private final FluentAssetBuilder asset = mock(RETURNS_SELF);

  private final FluentComponents components = mock(RETURNS_DEEP_STUBS);

  private final FluentBlobs blobs = mock();

  private DockerContentFacet facet;

  @BeforeEach
  void setUp() {
    facet = spy(new DockerContentFacet(mock(FormatStoreManager.class)));
    ReflectionTestUtils.setField(facet, "references", references);
    doReturn(7).when(facet).contentRepositoryId();
    doReturn(mock(Repository.class)).when(facet).repository();
    doReturn(assets).when(facet).assets();
    doReturn(components).when(facet).components();
    doReturn(blobs).when(facet).blobs();
    when(assets.path(anyString())).thenReturn(asset);
    when(blobs.ingest(any(Payload.class), any())).thenAnswer(call -> {
      byte[] content = call.<Payload>getArgument(0).openInputStream().readAllBytes();
      TempBlob blob = mock();
      when(blob.getHashes()).thenReturn(
          Map.of(HashAlgorithm.SHA256, HashAlgorithm.SHA256.function().hashBytes(content)));
      return blob;
    });
  }

  @Test
  void manifestsGetTheirReferencesBackExceptForUncheckedOnes() throws Exception {
    String digest = DockerDigest.sha256(MANIFEST).toString();

    facet.restore("/v2/team/app/manifests/" + digest, new BytesPayload(MANIFEST, DockerManifest.DOCKER_MANIFEST));

    verify(references).putManifest(7, "team/app", digest, Set.of(CONFIG));
    verify(asset).kind(DockerContentFacet.KIND_MANIFEST);
    verify(asset).save();
    verifyNoInteractions(components);
  }

  @Test
  void tagsGetTheirComponentBack() throws Exception {
    facet.restore("/v2/team/app/manifests/1.0", new BytesPayload(MANIFEST, DockerManifest.DOCKER_MANIFEST));

    verify(components).name("team/app");
    verify(asset).kind(DockerContentFacet.KIND_TAG);
    verify(asset).attributes(DockerFormat.NAME,
        Map.of(DockerContentFacet.CONTENT_DIGEST, DockerDigest.sha256(MANIFEST).toString()));
    verify(asset).save();
  }

  @Test
  void damagedLayersAreNotRestored() {
    assertThatThrownBy(() -> facet.restore(DockerPath.storedBlob(CONFIG), new BytesPayload(MANIFEST, null)))
        .isInstanceOf(DockerException.class);
    verify(asset, never()).save();
  }

  @Test
  void layersAreRestored() throws Exception {
    facet.restore(DockerPath.storedBlob(DockerDigest.sha256(MANIFEST).toString()), new BytesPayload(MANIFEST, null));

    verify(asset).kind(DockerContentFacet.KIND_BLOB);
    verify(asset).save();
  }
}
