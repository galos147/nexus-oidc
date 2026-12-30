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

import org.sonatype.nexus.repository.httpclient.AutoBlockConfiguration;
import org.sonatype.nexus.repository.httpclient.ContentCompressionStrategy;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * How the HTTP client of proxy repositories treats other registries.
 */
@Component
@Qualifier(DockerFormat.NAME)
class DockerHttpClientStrategy
    implements AutoBlockConfiguration, ContentCompressionStrategy
{
  /** Other than in general, 401 is no failure: registries say so to every client that has no token yet. */
  @Override
  public boolean shouldBlock(final int statusCode) {
    return statusCode == 407 || statusCode >= 500;
  }

  /** Content must arrive as it is, or it would not match its digest. */
  @Override
  public boolean shouldDisableContentCompression(final String repositoryName) {
    return true;
  }
}
