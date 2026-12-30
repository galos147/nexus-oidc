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

import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.view.Context;

/**
 * What {@link DockerServlet} and the ports of repositories tell about a request, in its attributes.
 */
class DockerRequests
{
  /** Name of the repository whose own port received the request. */
  static final String PORT_REPOSITORY = "nexus.docker.port-repository";

  /** The start of all addresses of the repository, as the client sees them; ends with a slash. */
  static final String PREFIX = "nexus.docker.prefix";

  /** Set if the client presented a token. */
  static final String TOKEN = "nexus.docker.token";

  private DockerRequests() {
    // constants and static methods only
  }

  /** @return the prefix; it differs if somebody uses the general address of repositories */
  static String prefix(final Context context) {
    String prefix = context.getRequest().getAttributes().get(PREFIX, String.class);
    Repository repository = context.getRepository();
    return prefix != null ? prefix : "/repository/" + repository.getName() + DockerPath.ROOT;
  }

  /** @param path as understood by {@link DockerPath} */
  static String address(final Context context, final String path) {
    return prefix(context) + path.substring(DockerPath.ROOT.length());
  }
}
