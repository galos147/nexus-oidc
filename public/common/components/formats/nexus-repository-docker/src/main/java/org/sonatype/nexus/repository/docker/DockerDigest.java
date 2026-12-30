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

import java.util.Map;
import java.util.regex.Pattern;

import org.sonatype.nexus.common.hash.HashAlgorithm;

import com.google.common.hash.HashCode;

import static org.sonatype.nexus.repository.docker.DockerException.Code.DIGEST_INVALID;

/**
 * Names content by its hash, such as {@code sha256:44136f...}.
 */
record DockerDigest(HashAlgorithm algorithm, String hex)
{
  private static final Pattern SHA256 = Pattern.compile("[a-f0-9]{64}");

  private static final Pattern SHA512 = Pattern.compile("[a-f0-9]{128}");

  static boolean isDigest(final String text) {
    return text.indexOf(':') >= 0;
  }

  static DockerDigest parse(final String text) {
    if (text != null) {
      int colon = text.indexOf(':');
      String hex = text.substring(colon + 1);
      if (text.startsWith("sha256:") && SHA256.matcher(hex).matches()) {
        return new DockerDigest(HashAlgorithm.SHA256, hex);
      }
      if (text.startsWith("sha512:") && SHA512.matcher(hex).matches()) {
        return new DockerDigest(HashAlgorithm.SHA512, hex);
      }
    }
    throw new DockerException(DIGEST_INVALID, "The digest is not valid");
  }

  static DockerDigest sha256(final byte[] content) {
    return of(HashAlgorithm.SHA256, content);
  }

  static DockerDigest of(final HashAlgorithm algorithm, final byte[] content) {
    return new DockerDigest(algorithm, algorithm.function().hashBytes(content).toString());
  }

  void verify(final Map<HashAlgorithm, HashCode> hashes) {
    if (!hashes.containsKey(algorithm) || !hex.equals(hashes.get(algorithm).toString())) {
      throw new DockerException(DIGEST_INVALID, "The content does not match its digest");
    }
  }

  @Override
  public String toString() {
    return algorithm.name() + ':' + hex;
  }
}
