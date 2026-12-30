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

import java.net.URI;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;

import org.sonatype.nexus.common.app.BaseUrlHolder;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.rest.api.AssetXODescriptor;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * What the user interface and the REST API show about images.
 */
@Component
@Qualifier(DockerFormat.NAME)
class DockerAssetXODescriptor
    implements AssetXODescriptor
{
  @Override
  public Set<String> listExposedAttributeKeys() {
    return Set.of(DockerContentFacet.CONTENT_DIGEST);
  }

  /** @return what stands before the image name in pull commands */
  @Nullable
  @Override
  public String computeRegistryUrl(final Repository repository) {
    if (repository == null || !BaseUrlHolder.isSet()) {
      return null;
    }
    URI base = URI.create(BaseUrlHolder.get());
    Map<String, Integer> ports = DockerConnectorFacet.ports(repository.getConfiguration());
    Integer port = ports.getOrDefault("httpsPort", ports.get("httpPort"));
    return port == null ? base.getRawAuthority() + "/" + repository.getName() : base.getHost() + ":" + port;
  }
}
