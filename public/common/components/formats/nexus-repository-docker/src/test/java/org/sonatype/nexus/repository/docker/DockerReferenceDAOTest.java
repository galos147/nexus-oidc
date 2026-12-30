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

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;

import org.sonatype.nexus.common.collect.NestedAttributesMap;
import org.sonatype.nexus.common.entity.EntityUUID;
import org.sonatype.nexus.datastore.api.DataSession;
import org.sonatype.nexus.repository.content.store.AssetData;
import org.sonatype.nexus.repository.content.store.BlobRefTypeHandler;
import org.sonatype.nexus.repository.content.store.ContentRepositoryData;
import org.sonatype.nexus.testdb.DataSessionRule;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.sonatype.nexus.datastore.api.DataStoreManager.DEFAULT_DATASTORE_NAME;
import static org.sonatype.nexus.repository.content.store.InternalIds.contentRepositoryId;
import static org.sonatype.nexus.repository.docker.DockerReferenceStore.UPLOAD;
import static org.sonatype.nexus.repository.docker.DockerReferenceStore.UPSTREAM;

public class DockerReferenceDAOTest
{
  private static final String LAYER = "sha256:layer";

  private static final String MANIFEST = "sha256:manifest";

  @Rule
  public DataSessionRule sessionRule = new DataSessionRule()
      .handle(new BlobRefTypeHandler())
      .access(DockerContentRepositoryDAO.class)
      .access(DockerComponentDAO.class)
      .access(DockerAssetBlobDAO.class)
      .access(DockerAssetDAO.class)
      .access(DockerReferenceDAO.class);

  private DataSession<?> session;

  private DockerReferenceDAO references;

  @Before
  public void setUp() {
    session = sessionRule.openSession(DEFAULT_DATASTORE_NAME);
    references = session.access(DockerReferenceDAO.class);
  }

  @After
  public void tearDown() {
    session.close();
  }

  @Test
  public void contentIsOnlyLinkedToImagesThatReferToIt() {
    references.put(1, "app", LAYER, UPLOAD);

    assertThat(references.isLinked(1, "app", LAYER)).isTrue();
    assertThat(references.isLinked(1, "other", LAYER)).isFalse();
    assertThat(references.isLinked(2, "app", LAYER)).isFalse();
    assertThat(references.isUsedByManifest(1, "app", LAYER)).isFalse();
    assertThat(references.isUsed(1, LAYER)).isTrue();
    assertThat(references.isUsed(2, LAYER)).isFalse();
  }

  @Test
  public void manifestsKeepTheirContent() {
    for (String owner : List.of(UPLOAD, MANIFEST, MANIFEST)) {
      references.put(1, "app", LAYER, owner);
    }
    assertThat(references.deleteUpload(1, "app", LAYER)).isTrue();
    assertThat(references.deleteUpload(1, "app", LAYER)).isFalse();
    assertThat(references.isUsedByManifest(1, "app", LAYER)).isTrue();

    references.deleteOwner(1, "app", MANIFEST);
    assertThat(references.isUsed(1, LAYER)).isFalse();
  }

  @Test
  public void whatUpstreamGivesOutIsNotUsedByAManifest() {
    references.put(1, "app", LAYER, UPSTREAM);

    assertThat(references.isLinkedBy(1, "app", LAYER, UPSTREAM)).isTrue();
    assertThat(references.isLinkedBy(1, "app", LAYER, UPLOAD)).isFalse();
    assertThat(references.isUsedByManifest(1, "app", LAYER)).isFalse();
    assertThat(references.isUsed(1, LAYER)).isFalse();

    references.deleteContent(1, LAYER);
    assertThat(references.isLinkedBy(1, "app", LAYER, UPSTREAM)).isFalse();
  }

  @Test
  public void referencesOfMissingManifestsAreRemoved() {
    ContentRepositoryData repository = new ContentRepositoryData();
    repository.setConfigRepositoryId(new EntityUUID());
    repository.setAttributes(new NestedAttributesMap("attributes", new HashMap<>()));
    session.access(DockerContentRepositoryDAO.class).createContentRepository(repository);
    AssetData manifest = new AssetData();
    manifest.setRepositoryId(contentRepositoryId(repository));
    manifest.setPath(DockerPath.manifest("team/app", MANIFEST));
    manifest.setKind(DockerContentFacet.KIND_MANIFEST);
    manifest.setAttributes(new NestedAttributesMap("attributes", new HashMap<>()));
    manifest.setLastUpdated(OffsetDateTime.now());
    session.access(DockerAssetDAO.class).createAsset(manifest, false);
    int id = contentRepositoryId(repository);
    references.put(id, "team/app", LAYER, MANIFEST);
    references.put(id, "other", LAYER, MANIFEST);
    references.put(id, "other", LAYER, UPLOAD);
    references.put(id, "other", LAYER, UPSTREAM);

    assertThat(references.deleteOrphans(id)).isEqualTo(1);
    assertThat(references.isUsedByManifest(id, "team/app", LAYER)).isTrue();
    assertThat(references.isUsedByManifest(id, "other", LAYER)).isFalse();
    assertThat(references.isLinkedBy(id, "other", LAYER, UPLOAD)).isTrue();
  }

  @Test
  public void onlyOldUploadsAreRemoved() {
    references.put(1, "app", LAYER, UPLOAD);
    references.put(1, "app", LAYER, MANIFEST);

    assertThat(references.deleteUploadsBefore(1, OffsetDateTime.now().minusHours(1))).isZero();
    assertThat(references.deleteUploadsBefore(1, OffsetDateTime.now().plusHours(1))).isEqualTo(1);
    assertThat(references.isUsedByManifest(1, "app", LAYER)).isTrue();
  }

  @Test
  public void repositoriesAreRemovedOneByOne() {
    references.put(1, "app", LAYER, MANIFEST);
    references.put(2, "app", LAYER, MANIFEST);

    references.deleteRepository(1);
    assertThat(references.isUsed(1, LAYER)).isFalse();
    assertThat(references.isUsed(2, LAYER)).isTrue();
  }
}
