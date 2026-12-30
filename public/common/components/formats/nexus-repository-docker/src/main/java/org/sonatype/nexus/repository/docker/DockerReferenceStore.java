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
import java.util.Collection;

import org.sonatype.nexus.datastore.api.DataSessionSupplier;
import org.sonatype.nexus.datastore.api.DuplicateKeyException;
import org.sonatype.nexus.repository.content.store.ContentStoreSupport;
import org.sonatype.nexus.transaction.Transactional;

import org.springframework.beans.factory.annotation.Autowired;

/**
 * Persists which images use which content, see {@link DockerReferenceDAO}.
 */
public class DockerReferenceStore
    extends ContentStoreSupport<DockerReferenceDAO>
{
  static final String UPLOAD = "upload";

  static final String UPSTREAM = "upstream";

  @Autowired
  public DockerReferenceStore(final DataSessionSupplier sessionSupplier, final String contentStoreName) {
    super(sessionSupplier, contentStoreName, DockerReferenceDAO.class);
  }

  /** Remembers that the image received this content, or asked for it again, just now. */
  @Transactional(retryOn = DuplicateKeyException.class)
  public void putUpload(final int repositoryId, final String image, final String digest) {
    dao().put(repositoryId, image, digest, UPLOAD);
  }

  /** Remembers that the registry behind a proxy gives out this content for the image. */
  @Transactional(retryOn = DuplicateKeyException.class)
  public void putUpstream(final int repositoryId, final String image, final String digest) {
    dao().put(repositoryId, image, digest, UPSTREAM);
  }

  /** Records what a manifest refers to. The uploads have then served their purpose. */
  @Transactional(retryOn = DuplicateKeyException.class)
  public void putManifest(
      final int repositoryId,
      final String image,
      final String manifest,
      final Collection<String> digests)
  {
    for (String digest : digests) {
      dao().put(repositoryId, image, digest, manifest);
      dao().deleteUpload(repositoryId, image, digest);
    }
  }

  @Transactional
  public boolean isLinked(final int repositoryId, final String image, final String digest) {
    return dao().isLinked(repositoryId, image, digest);
  }

  @Transactional
  public boolean isGivenOutUpstream(final int repositoryId, final String image, final String digest) {
    return dao().isLinkedBy(repositoryId, image, digest, UPSTREAM);
  }

  @Transactional
  public boolean isUsedByManifest(final int repositoryId, final String image, final String digest) {
    return dao().isUsedByManifest(repositoryId, image, digest);
  }

  @Transactional
  public boolean isUsed(final int repositoryId, final String digest) {
    return dao().isUsed(repositoryId, digest);
  }

  @Transactional
  public void deleteManifest(final int repositoryId, final String image, final String manifest) {
    dao().deleteOwner(repositoryId, image, manifest);
  }

  @Transactional
  public boolean deleteUpload(final int repositoryId, final String image, final String digest) {
    return dao().deleteUpload(repositoryId, image, digest);
  }

  @Transactional
  public int deleteUploadsBefore(final int repositoryId, final OffsetDateTime before) {
    return dao().deleteUploadsBefore(repositoryId, before);
  }

  @Transactional
  public int deleteOrphans(final int repositoryId) {
    return dao().deleteOrphans(repositoryId);
  }

  @Transactional
  public void deleteContent(final int repositoryId, final String digest) {
    dao().deleteContent(repositoryId, digest);
  }

  @Transactional
  public void deleteRepository(final int repositoryId) {
    dao().deleteRepository(repositoryId);
  }
}
