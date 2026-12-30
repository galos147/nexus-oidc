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

import org.sonatype.nexus.common.upgrade.AvailabilityVersion;
import org.sonatype.nexus.repository.Format;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.Type;
import org.sonatype.nexus.repository.types.HostedType;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Repositories for one's own images.
 */
@AvailabilityVersion(from = "1.0")
@Component
@Qualifier(DockerHostedRecipe.NAME)
class DockerHostedRecipe
    extends DockerRecipeSupport
{
  static final String NAME = "docker-hosted";

  private final DockerHandler handler;

  @Autowired
  DockerHostedRecipe(
      @Qualifier(HostedType.NAME) final Type type,
      @Qualifier(DockerFormat.NAME) final Format format,
      final DockerHandler handler)
  {
    super(type, format);
    this.handler = requireNonNull(handler);
  }

  @Override
  public void apply(final Repository repository) throws Exception {
    attachCommon(repository, handler);
    attachContent(repository);
  }
}
