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

import java.io.IOException;
import javax.annotation.Nullable;

import org.sonatype.nexus.common.app.BaseUrlHolder;
import org.sonatype.nexus.repository.view.ContentTypes;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import static org.sonatype.nexus.repository.docker.DockerException.Code.UNAUTHORIZED;

/**
 * Writes responses that are not made by a repository.
 */
class DockerChallenge
{
  static final String TOKEN_PATH = "/token";

  private DockerChallenge() {
    // static methods only
  }

  /**
   * Tells the client to get a token.
   *
   * @param image name of the image as the client sees it, if the request was for one
   */
  static void send(
      final HttpServletRequest request,
      final HttpServletResponse response,
      @Nullable final String image,
      final boolean invalidToken) throws IOException
  {
    StringBuilder challenge = new StringBuilder("Bearer realm=\"")
        .append(address(request))
        .append(DockerServlet.MOUNT_POINT)
        .append(TOKEN_PATH)
        .append("\",service=\"nexus\"");
    if (DockerPath.isName(image)) {
      boolean read = "GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod());
      challenge.append(",scope=\"repository:").append(image).append(read ? ":pull\"" : ":pull,push\"");
    }
    if (invalidToken) {
      challenge.append(",error=\"invalid_token\"");
    }
    response.setHeader("WWW-Authenticate", challenge.toString());
    response.setHeader("Cache-Control", "no-store"); // the address may come from the request
    error(request, response, UNAUTHORIZED, "Authentication is required");
  }

  static void error(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final DockerException.Code code,
      final String message) throws IOException
  {
    response.setStatus(code.status());
    body(request, response, DockerResponses.errorBody(code, message));
  }

  static void body(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final byte[] json) throws IOException
  {
    response.setContentType(ContentTypes.APPLICATION_JSON);
    response.setContentLength(json.length);
    if (!"HEAD".equals(request.getMethod())) {
      response.getOutputStream().write(json);
    }
  }

  /**
   * The address of Nexus. A repository with a port of its own answers under the address that the client used, because
   * the configured address does not contain that port.
   */
  private static String address(final HttpServletRequest request) {
    if (request.getAttribute(DockerRequests.PORT_REPOSITORY) == null && BaseUrlHolder.isSet()) {
      return BaseUrlHolder.get();
    }
    String url = request.getRequestURL().toString();
    int path = url.indexOf('/', url.indexOf("://") + 3);
    return (path < 0 ? url : url.substring(0, path)) + request.getContextPath();
  }
}
