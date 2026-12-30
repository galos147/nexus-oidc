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

import java.sql.Connection;
import java.util.List;

import org.sonatype.nexus.repository.Format;
import org.sonatype.nexus.repository.content.upgrades.AssetBlobAddedToRepositoryMigrationStep_2_27;
import org.sonatype.nexus.repository.content.upgrades.AssetBlobIndexesMigrationStep_2_67;
import org.sonatype.nexus.repository.content.upgrades.AssetIndexesMigrationStep_2_68;
import org.sonatype.nexus.repository.content.upgrades.AssetTableIndexesMigrationStep_2_32;
import org.sonatype.nexus.repository.content.upgrades.BrowseNodeIndexesMigrationStep_2_66;
import org.sonatype.nexus.repository.content.upgrades.ComponentIndexesMigrationStep_2_71;
import org.sonatype.nexus.repository.content.upgrades.ComponentTableIndexesMigrationStep_2_50;
import org.sonatype.nexus.repository.content.upgrades.RetainNCompositeIndexMigrationStep_2_144;
import org.sonatype.nexus.upgrade.datastore.DatabaseMigrationStep;
import org.sonatype.nexus.upgrade.datastore.RepeatableDatabaseMigrationStep;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * Creates the indexes of this format's tables. The versioned steps that do so for each format have already run in a
 * database that is older than the format, and will not run again. They do nothing where an index exists.
 */
@Component
class DockerIndexMigrationStep
    implements RepeatableDatabaseMigrationStep
{
  private static final int VERSION = 1;

  private final List<DatabaseMigrationStep> steps;

  @Autowired
  DockerIndexMigrationStep(@Qualifier(DockerFormat.NAME) final Format format) {
    List<Format> formats = List.of(format);
    steps = List.of(
        new AssetBlobAddedToRepositoryMigrationStep_2_27(formats),
        new AssetTableIndexesMigrationStep_2_32(formats),
        new ComponentTableIndexesMigrationStep_2_50(formats),
        new BrowseNodeIndexesMigrationStep_2_66(formats),
        new AssetBlobIndexesMigrationStep_2_67(formats),
        new AssetIndexesMigrationStep_2_68(formats),
        new ComponentIndexesMigrationStep_2_71(formats),
        new RetainNCompositeIndexMigrationStep_2_144(formats));
  }

  @Override
  public Integer getChecksum() {
    return VERSION;
  }

  /** Two of the steps create indexes concurrently, which PostgreSQL only does outside of transactions. */
  @Override
  public boolean canExecuteInTransaction() {
    return false;
  }

  @Override
  public void migrate(final Connection connection) throws Exception {
    for (DatabaseMigrationStep step : steps) {
      step.migrate(connection);
    }
  }
}
