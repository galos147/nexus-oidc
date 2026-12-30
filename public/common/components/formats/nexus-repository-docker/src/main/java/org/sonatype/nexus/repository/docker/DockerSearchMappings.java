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

import java.util.List;

import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.content.search.sql.SearchCustomFieldContributor;
import org.sonatype.nexus.repository.rest.SearchMapping;
import org.sonatype.nexus.repository.rest.SearchMappings;
import org.sonatype.nexus.repository.search.sql.SearchRecord;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static org.sonatype.nexus.repository.rest.sql.SearchField.FORMAT_FIELD_1;
import static org.sonatype.nexus.repository.rest.sql.SearchField.NAME;
import static org.sonatype.nexus.repository.rest.sql.SearchField.VERSION;

/**
 * Finds images by name, tag and digest.
 */
@Component
@Qualifier(DockerFormat.NAME)
class DockerSearchMappings
    implements SearchMappings, SearchCustomFieldContributor
{
  private static final List<SearchMapping> MAPPINGS = List.of(
      new SearchMapping("docker.imageName", "attributes.docker.imageName", "Docker image name", NAME),
      new SearchMapping("docker.imageTag", "attributes.docker.imageTag", "Docker image tag", VERSION),
      new SearchMapping("docker.contentDigest", "assets.attributes.docker.content_digest", "Docker content digest",
          FORMAT_FIELD_1));

  @Override
  public Iterable<SearchMapping> get() {
    return MAPPINGS;
  }

  @Override
  public void populateSearchCustomFields(final SearchRecord searchRecord, final Asset asset) {
    String digest = DockerContentFacet.digestOf(asset);
    if (digest != null) {
      searchRecord.addFormatFieldValue1(digest, true);
    }
  }
}
