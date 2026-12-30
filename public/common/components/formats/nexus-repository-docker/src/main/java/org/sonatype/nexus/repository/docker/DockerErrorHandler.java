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

import org.sonatype.nexus.repository.IllegalOperationException;
import org.sonatype.nexus.repository.view.Context;
import org.sonatype.nexus.repository.view.Handler;
import org.sonatype.nexus.repository.view.Response;

import org.springframework.stereotype.Component;

import static org.sonatype.nexus.repository.docker.DockerException.Code.DENIED;
import static org.sonatype.nexus.repository.docker.DockerException.Code.NAME_UNKNOWN;

/**
 * Turns exceptions into errors of the registry protocol.
 */
@Component
class DockerErrorHandler
    implements Handler
{
  @Override
  public Response handle(final Context context) throws Exception {
    try {
      Response response = context.proceed();
      // what is remembered as missing comes without a body
      return response.getStatus().getCode() == 404 && response.getPayload() == null
          ? DockerResponses.error(NAME_UNKNOWN, 404, "There is no such content")
          : response;
    }
    catch (DockerException e) {
      return DockerResponses.error(e);
    }
    catch (IllegalOperationException e) {
      // the write policy forbids it
      return DockerResponses.error(DENIED, DENIED.status(), e.getMessage());
    }
  }
}
