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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import org.sonatype.nexus.bootstrap.entrypoint.configuration.ApplicationDirectories;
import org.sonatype.nexus.repository.docker.DockerUploads.Target;
import org.sonatype.nexus.repository.docker.DockerUploads.Upload;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DockerUploadsTest
{
  private static final Target TARGET = new Target("repository", "app", "jane");

  @TempDir
  Path directory;

  private DockerUploads uploads;

  @BeforeEach
  void setUp() throws Exception {
    Files.writeString(directory.resolve("leftover"), "from before the restart");
    ApplicationDirectories directories = mock(ApplicationDirectories.class);
    when(directories.getWorkDirectory(anyString(), anyBoolean())).thenReturn(directory.toFile());
    uploads = new DockerUploads(directories);
  }

  @Test
  void joinsTheParts() throws Exception {
    Upload upload = uploads.start(TARGET);
    uploads.append(upload, null, stream("ab"));
    uploads.append(upload, "2-4", stream("cde"));
    uploads.append(upload, "bytes 5-5/6", stream("f"));

    assertThat(upload.size()).isEqualTo(6);
    StringBuilder content = new StringBuilder();
    uploads.finish(upload, in -> content.append(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
    assertThat(content).hasToString("abcdef");
    assertThat(directory).isEmptyDirectory();
    assertThatThrownBy(() -> uploads.find(upload.id(), TARGET)).isInstanceOf(DockerException.class);
  }

  @Test
  void refusesPartsInTheWrongPlace() throws Exception {
    Upload upload = uploads.start(TARGET);
    uploads.append(upload, "0-1", stream("ab"));

    for (String range : new String[]{"0-1", "3-4", "x", "-1-2", "99999999999999999999-1"}) {
      assertThatThrownBy(() -> uploads.append(upload, range, stream("cd")))
          .isInstanceOfSatisfying(DockerException.class, e -> assertThat(e.status()).isEqualTo(416));
    }
    assertThat(upload.size()).isEqualTo(2);
  }

  @Test
  void continuesAfterAnInterruption() throws Exception {
    Upload upload = uploads.start(TARGET);
    InputStream broken = new InputStream()
    {
      private int count;

      @Override
      public int read() throws IOException {
        if (count++ == 3) {
          throw new IOException("connection lost");
        }
        return 'a';
      }

      @Override
      public int read(final byte[] buffer, final int offset, final int length) throws IOException {
        buffer[offset] = (byte) read();
        return 1;
      }
    };

    assertThatThrownBy(() -> uploads.append(upload, null, broken)).isInstanceOf(IOException.class);
    assertThat(upload.size()).isEqualTo(3);
    uploads.append(upload, "3-3", stream("b"));
    assertThat(upload.size()).isEqualTo(4);
  }

  @Test
  void nobodyElseCanContinueAnUpload() {
    String id = uploads.start(TARGET).id();

    assertThat(uploads.find(id, TARGET)).isNotNull();
    for (Target other : new Target[]{
        new Target("other", "app", "jane"), new Target("repository", "other", "jane"),
        new Target("repository", "app", "joe")}) {
      assertThatThrownBy(() -> uploads.find(id, other)).isInstanceOf(DockerException.class);
    }
  }

  @Test
  void keepsTheUploadIfItCannotBeStored() throws Exception {
    Upload upload = uploads.start(TARGET);

    assertThatThrownBy(() -> uploads.finish(upload, in -> {
      throw new IOException("disk full");
    })).isInstanceOf(IOException.class);
    assertThat(uploads.find(upload.id(), TARGET)).isSameAs(upload);
  }

  @Test
  void removesFilesThatNobodyNeeds() {
    assertThat(directory).isEmptyDirectory();
    Upload upload = uploads.start(TARGET);

    uploads.removeUnused(Instant.now().minusSeconds(60));
    assertThat(directory).isNotEmptyDirectory();
    uploads.removeUnused(Instant.now().plusSeconds(1));
    assertThat(directory).isEmptyDirectory();
    assertThatThrownBy(() -> uploads.append(upload, null, stream("a"))).isInstanceOf(DockerException.class);
  }

  private static InputStream stream(final String text) {
    return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
  }
}
