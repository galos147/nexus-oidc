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

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nullable;

import static org.sonatype.nexus.repository.docker.DockerException.Code.MANIFEST_UNKNOWN;
import static org.sonatype.nexus.repository.docker.DockerException.Code.NAME_INVALID;
import static org.sonatype.nexus.repository.docker.DockerException.Code.NAME_UNKNOWN;

/**
 * What a request to a registry is about: {@code /v2/<image>/manifests/<reference>} and so on. Assets are stored under
 * the same paths, so content selectors work alike for requests and for browsing.
 *
 * @param reference tag, digest or upload ID; null for the start of an upload and for lists
 */
record DockerPath(Kind kind, @Nullable String image, @Nullable String reference)
{
  enum Kind
  {
    CATALOG, TAGS, MANIFEST, BLOB, UPLOAD
  }

  static final String ROOT = "/v2/";

  /** Holds the blobs of all images of a repository. No image can have this name. */
  private static final String BLOBS = ROOT + "-/blobs/";

  private static final int MAX_NAME = 255;

  private static final String NAME_PART = "[a-z0-9]+(?:(?:\\.|_|__|-+)[a-z0-9]+)*";

  private static final Pattern NAME = Pattern.compile(NAME_PART + "(?:/" + NAME_PART + ")*");

  private static final Pattern TAG = Pattern.compile("[a-zA-Z0-9_][a-zA-Z0-9._-]{0,127}");

  private static final Pattern MANIFEST = Pattern.compile("/v2/(.+)/manifests/([^/]+)");

  private static final Pattern UPLOAD = Pattern.compile("/v2/(.+)/blobs/uploads(?:/([^/]*))?");

  private static final Pattern BLOB = Pattern.compile("/v2/(.+)/blobs/([^/]+)");

  private static final Pattern TAGS = Pattern.compile("/v2/(.+)/tags/list");

  static DockerPath parse(final String path) {
    if ((ROOT + "_catalog").equals(path)) {
      return new DockerPath(Kind.CATALOG, null, null);
    }
    Matcher matcher = MANIFEST.matcher(path);
    if (matcher.matches()) {
      String reference = matcher.group(2);
      if (DockerDigest.isDigest(reference)) {
        DockerDigest.parse(reference);
      }
      else if (!isTag(reference)) {
        throw new DockerException(MANIFEST_UNKNOWN, "The tag is not valid");
      }
      return new DockerPath(Kind.MANIFEST, name(matcher), reference);
    }
    matcher = UPLOAD.matcher(path);
    if (matcher.matches()) {
      String id = matcher.group(2);
      return new DockerPath(Kind.UPLOAD, name(matcher), id == null || id.isEmpty() ? null : id);
    }
    matcher = BLOB.matcher(path);
    if (matcher.matches()) {
      DockerDigest.parse(matcher.group(2));
      return new DockerPath(Kind.BLOB, name(matcher), matcher.group(2));
    }
    matcher = TAGS.matcher(path);
    if (matcher.matches()) {
      return new DockerPath(Kind.TAGS, name(matcher), null);
    }
    throw new DockerException(NAME_UNKNOWN, "There is nothing at this address");
  }

  static boolean isName(@Nullable final String name) {
    return name != null && name.length() <= MAX_NAME && NAME.matcher(name).matches();
  }

  static boolean isTag(final String tag) {
    return TAG.matcher(tag).matches();
  }

  static String manifest(final String image, final String reference) {
    return ROOT + image + "/manifests/" + reference;
  }

  /** The address clients use for a blob. */
  static String blob(final String image, final DockerDigest digest) {
    return ROOT + image + "/blobs/" + digest;
  }

  /** Where a blob is stored, once for all images. */
  static String storedBlob(final String digest) {
    return BLOBS + digest;
  }

  static String digestOfStoredBlob(final String path) {
    return path.substring(BLOBS.length());
  }

  static boolean isStoredBlob(final String path) {
    return path.startsWith(BLOBS);
  }

  private static String name(final Matcher matcher) {
    String name = matcher.group(1);
    if (!isName(name)) {
      throw new DockerException(NAME_INVALID, "The image name is not valid; it must be in lower case");
    }
    return name;
  }
}
