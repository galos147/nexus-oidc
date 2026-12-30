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
import java.util.Map;

import org.sonatype.nexus.repository.view.ContentTypes;
import org.sonatype.nexus.repository.view.Payload;
import org.sonatype.nexus.repository.view.Response;
import org.sonatype.nexus.repository.view.Status;
import org.sonatype.nexus.repository.view.payloads.BytesPayload;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Responses in the form that the registry protocol prescribes.
 */
class DockerResponses
{
  static final String DIGEST_HEADER = "Docker-Content-Digest";

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private DockerResponses() {
    // static methods only
  }

  static Response error(final DockerException e) {
    return error(e.code(), e.status(), e.getMessage());
  }

  static Response error(final DockerException.Code code, final int status, final String message) {
    return new Response.Builder()
        .status(Status.failure(status))
        .payload(new BytesPayload(errorBody(code, message), ContentTypes.APPLICATION_JSON))
        .build();
  }

  static byte[] errorBody(final DockerException.Code code, final String message) {
    return json(Map.of("errors", List.of(Map.of("code", code.name(), "message", message))));
  }

  static Response ok(final Payload payload, final String digest) {
    return new Response.Builder().status(Status.success(200)).payload(payload).header(DIGEST_HEADER, digest).build();
  }

  static Payload jsonPayload(final Object value) {
    return new BytesPayload(json(value), ContentTypes.APPLICATION_JSON);
  }

  static byte[] json(final Object value) {
    try {
      return MAPPER.writeValueAsBytes(value);
    }
    catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }
}
