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

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nullable;

import org.sonatype.nexus.bootstrap.entrypoint.configuration.ApplicationDirectories;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static org.sonatype.nexus.repository.docker.DockerException.Code.BLOB_UPLOAD_INVALID;
import static org.sonatype.nexus.repository.docker.DockerException.Code.BLOB_UPLOAD_UNKNOWN;

/**
 * Blobs that are being uploaded. Clients send them in any number of parts, for which blob stores have no operation, so
 * they are collected in files. A restart ends all uploads; clients then start again.
 */
@Component
class DockerUploads
{
  static final Duration LIFETIME = Duration.ofHours(24);

  private static final Pattern RANGE = Pattern.compile("(?:bytes[ =])?(\\d{1,18})-(\\d{1,18})(?:/.*)?");

  private static final Logger log = LoggerFactory.getLogger(DockerUploads.class);

  private final Map<String, Upload> uploads = new ConcurrentHashMap<>();

  private final Path directory;

  /** Who uploads what to where. Nobody else can continue it. */
  record Target(String repository, String image, String user)
  {
  }

  static final class Upload
  {
    private final String id = UUID.randomUUID().toString();

    private final ReentrantLock lock = new ReentrantLock();

    private final Target target;

    private final Path file;

    private volatile long size;

    private volatile Instant lastUsed = Instant.now();

    private Upload(final Target target, final Path directory) {
      this.target = target;
      this.file = directory.resolve(id);
    }

    String id() {
      return id;
    }

    long size() {
      return size;
    }
  }

  @Autowired
  DockerUploads(final ApplicationDirectories directories) {
    File workDirectory = directories.getWorkDirectory("docker-uploads", true);
    directory = workDirectory.toPath();
    File[] leftovers = workDirectory.listFiles(File::isFile);
    if (leftovers != null) {
      for (File leftover : leftovers) {
        delete(leftover.toPath());
      }
    }
  }

  Upload start(final Target target) {
    removeUnused(Instant.now().minus(LIFETIME));
    Upload upload = new Upload(target, directory);
    try {
      Files.createFile(upload.file);
    }
    catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    uploads.put(upload.id, upload);
    return upload;
  }

  Upload find(final String id, final Target target) {
    Upload upload = uploads.get(id);
    if (upload == null || !upload.target.equals(target)) {
      throw new DockerException(BLOB_UPLOAD_UNKNOWN, "There is no such upload");
    }
    upload.lastUsed = Instant.now();
    return upload;
  }

  /**
   * Adds a part.
   *
   * @param range the position of the part, such as {@code 0-99}, if the client gave it
   */
  void append(final Upload upload, @Nullable final String range, final InputStream part) throws IOException {
    lock(upload);
    try {
      if (range != null) {
        Matcher matcher = RANGE.matcher(range.trim());
        if (!matcher.matches() || Long.parseLong(matcher.group(1)) != upload.size) {
          throw new DockerException(BLOB_UPLOAD_INVALID, 416, "The part does not follow the previous one");
        }
      }
      try (OutputStream out = Files.newOutputStream(upload.file, StandardOpenOption.APPEND)) {
        part.transferTo(out);
      }
      finally {
        // also after an interruption: the client asks how far it got, and continues there
        upload.size = Files.size(upload.file);
        upload.lastUsed = Instant.now();
      }
    }
    finally {
      upload.lock.unlock();
    }
  }

  interface Destination
  {
    void accept(InputStream content) throws IOException;
  }

  /** Hands over the complete content. The upload ends if that succeeds. */
  void finish(final Upload upload, final Destination destination) throws IOException {
    lock(upload);
    try {
      try (InputStream in = Files.newInputStream(upload.file)) {
        destination.accept(in);
      }
      remove(upload);
    }
    finally {
      upload.lock.unlock();
    }
  }

  void cancel(final Upload upload) {
    lock(upload);
    try {
      remove(upload);
    }
    finally {
      upload.lock.unlock();
    }
  }

  void removeUnused(final Instant before) {
    for (Upload upload : uploads.values()) {
      if (upload.lastUsed.isBefore(before) && upload.lock.tryLock()) {
        try {
          remove(upload);
        }
        finally {
          upload.lock.unlock();
        }
      }
    }
  }

  private void lock(final Upload upload) {
    if (!upload.lock.tryLock()) {
      throw new DockerException(BLOB_UPLOAD_INVALID, 409, "Another request is working on this upload");
    }
    if (!uploads.containsKey(upload.id)) {
      upload.lock.unlock();
      throw new DockerException(BLOB_UPLOAD_UNKNOWN, "There is no such upload");
    }
  }

  private void remove(final Upload upload) {
    uploads.remove(upload.id);
    delete(upload.file);
  }

  private static void delete(final Path file) {
    try {
      Files.deleteIfExists(file);
    }
    catch (IOException e) {
      log.warn("Cannot delete the upload {}", file, e);
    }
  }
}
