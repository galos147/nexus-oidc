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
import java.util.Properties;

import org.sonatype.nexus.blobstore.api.Blob;
import org.sonatype.nexus.blobstore.api.BlobStore;
import org.sonatype.nexus.blobstore.restore.datastore.BaseRestoreBlobStrategy;
import org.sonatype.nexus.blobstore.restore.datastore.DataStoreRestoreBlobData;
import org.sonatype.nexus.common.log.DryRunPrefix;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.manager.RepositoryManager;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Restores images from a blob store after the database has lost them.
 */
@Component
@Qualifier(DockerFormat.NAME)
class DockerRestoreBlobStrategy
    extends BaseRestoreBlobStrategy<DataStoreRestoreBlobData>
{
  private final RepositoryManager repositories;

  @Autowired
  DockerRestoreBlobStrategy(final DryRunPrefix dryRunPrefix, final RepositoryManager repositories) {
    super(dryRunPrefix);
    this.repositories = requireNonNull(repositories);
  }

  @Override
  protected boolean canAttemptRestore(final DataStoreRestoreBlobData data) {
    return data.getRepository().optionalFacet(DockerContentFacet.class).isPresent();
  }

  @Override
  protected void createAssetFromData(final DataStoreRestoreBlobData data) throws IOException {
    try {
      data.getRepository()
          .facet(DockerContentFacet.class)
          .restore(data.getBlobName(), data.createDetachedPayload());
    }
    catch (DockerException e) {
      // one damaged file must not keep the others from being restored
      log.warn("Cannot restore {} in {}: {}", data.getBlobName(), data.getRepository().getName(), e.getMessage());
    }
  }

  @Override
  protected String getAssetPath(final DataStoreRestoreBlobData data) {
    return data.getBlobName();
  }

  @Override
  protected DataStoreRestoreBlobData createRestoreData(
      final Properties properties,
      final Blob blob,
      final BlobStore blobStore)
  {
    return new DataStoreRestoreBlobData(blob, properties, blobStore, repositories);
  }

  /** Only tags have one. */
  @Override
  protected boolean isComponentRequired(final DataStoreRestoreBlobData data) {
    String path = data.getBlobName();
    return !DockerPath.isStoredBlob(path) && !DockerDigest.isDigest(path.substring(path.lastIndexOf('/') + 1));
  }

  @Override
  public void after(final boolean updateAssets, final Repository repository) {
    // nothing is derived from the assets
  }
}
