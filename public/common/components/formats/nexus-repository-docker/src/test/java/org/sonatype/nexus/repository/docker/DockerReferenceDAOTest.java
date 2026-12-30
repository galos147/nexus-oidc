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
import java.util.List;

import org.sonatype.nexus.datastore.api.DataSession;
import org.sonatype.nexus.testdb.DataSessionRule;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.sonatype.nexus.datastore.api.DataStoreManager.DEFAULT_DATASTORE_NAME;
import static org.sonatype.nexus.repository.docker.DockerReferenceStore.UPLOAD;
import static org.sonatype.nexus.repository.docker.DockerReferenceStore.UPSTREAM;

public class DockerReferenceDAOTest
{
  private static final String LAYER = "sha256:layer";

  private static final String MANIFEST = "sha256:manifest";

  @Rule
  public DataSessionRule sessionRule = new DataSessionRule().access(DockerReferenceDAO.class);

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
