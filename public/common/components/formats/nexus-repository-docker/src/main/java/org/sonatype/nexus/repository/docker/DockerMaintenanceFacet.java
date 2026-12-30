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

import java.util.Set;

import org.sonatype.nexus.repository.IllegalOperationException;
import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.content.maintenance.LastAssetMaintenanceFacet;

import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

/**
 * Keeps the references in step with the manifests, also if these are deleted in the user interface.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class DockerMaintenanceFacet
    extends LastAssetMaintenanceFacet
{
  @Override
  public Set<String> deleteAsset(final Asset asset) {
    return facet(DockerContentFacet.class).exclusively(() -> {
      validateAssetDeletable(asset);
      Set<String> deleted = super.deleteAsset(asset);
      forget(asset);
      return deleted;
    });
  }

  /** Without this, one click in the user interface could break all images that share a layer. */
  @Override
  public void validateAssetDeletable(final Asset asset) {
    if (DockerContentFacet.KIND_BLOB.equals(asset.kind())
        && facet(DockerContentFacet.class).isBlobUsed(DockerPath.digestOfStoredBlob(asset.path()))) {
      throw new IllegalOperationException("The blob is in use by an image");
    }
  }

  @Override
  public void afterAssetPurged(final Asset asset) {
    forget(asset);
  }

  private void forget(final Asset asset) {
    if (DockerContentFacet.KIND_MANIFEST.equals(asset.kind())) {
      DockerPath path = DockerPath.parse(asset.path());
      facet(DockerContentFacet.class).manifestDeleted(path.image(), path.reference());
    }
    else if (DockerContentFacet.KIND_BLOB.equals(asset.kind())) {
      facet(DockerContentFacet.class).blobDeleted(DockerPath.digestOfStoredBlob(asset.path()));
    }
  }
}
