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

import org.sonatype.nexus.datastore.api.ContentDataAccess;

import org.apache.ibatis.annotations.Param;

/**
 * Which images use which content. The owner of a reference is the digest of the manifest that has it, or
 * {@link DockerReferenceStore#UPLOAD} for content that no manifest uses yet, or {@link DockerReferenceStore#UPSTREAM} for
 * content that the registry behind a proxy gives out for this image.
 */
public interface DockerReferenceDAO
    extends ContentDataAccess
{
  void put(
      @Param("repositoryId") int repositoryId,
      @Param("image") String image,
      @Param("digest") String digest,
      @Param("owner") String owner);

  /** Whether the image has a reference to the content, from a manifest or an upload. */
  boolean isLinked(
      @Param("repositoryId") int repositoryId,
      @Param("image") String image,
      @Param("digest") String digest);

  /** Whether the image has a reference to the content from this owner. */
  boolean isLinkedBy(
      @Param("repositoryId") int repositoryId,
      @Param("image") String image,
      @Param("digest") String digest,
      @Param("owner") String owner);

  /** Whether a manifest of the image refers to the content. */
  boolean isUsedByManifest(
      @Param("repositoryId") int repositoryId,
      @Param("image") String image,
      @Param("digest") String digest);

  /** Whether any image uses the content. That a registry would give it out again does not count. */
  boolean isUsed(@Param("repositoryId") int repositoryId, @Param("digest") String digest);

  void deleteOwner(
      @Param("repositoryId") int repositoryId,
      @Param("image") String image,
      @Param("owner") String owner);

  boolean deleteUpload(
      @Param("repositoryId") int repositoryId,
      @Param("image") String image,
      @Param("digest") String digest);

  int deleteUploadsBefore(@Param("repositoryId") int repositoryId, @Param("before") OffsetDateTime before);

  /** Removes the references of manifests that no longer exist, as some ways to delete them leave these behind. */
  int deleteOrphans(@Param("repositoryId") int repositoryId);

  /** Removes all references to content that is itself removed. */
  void deleteContent(@Param("repositoryId") int repositoryId, @Param("digest") String digest);

  void deleteRepository(@Param("repositoryId") int repositoryId);
}
