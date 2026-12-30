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

import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.RepositoryTaskSupport;
import org.sonatype.nexus.scheduling.Cancelable;

import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

/**
 * Deletes layers that no image uses any more. Deleting an image leaves them, as others may share them.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class DockerDeleteUnusedTask
    extends RepositoryTaskSupport
    implements Cancelable
{
  @Override
  protected void execute(final Repository repository) {
    boolean untagged = getConfiguration().getBoolean(DockerDeleteUnusedTaskDescriptor.UNTAGGED, false);
    int deleted = repository.facet(DockerContentFacet.class)
        .deleteUnused(OffsetDateTime.now().minus(DockerUploads.LIFETIME), untagged);
    log.info("Deleted {} unused layers and manifests from {}", deleted, repository.getName());
  }

  @Override
  protected boolean appliesTo(final Repository repository) {
    return DockerFormat.NAME.equals(repository.getFormat().getValue()) && !isGroupRepository(repository);
  }

  @Override
  public String getMessage() {
    return "Deleting unused Docker layers from " + getRepositoryField();
  }
}
