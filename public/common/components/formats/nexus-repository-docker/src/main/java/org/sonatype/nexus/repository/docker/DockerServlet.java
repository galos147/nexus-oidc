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
import java.util.LinkedHashMap;
import java.util.Map;
import javax.annotation.Nullable;

import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.httpbridge.internal.HttpResponseSenderSelector;
import org.sonatype.nexus.repository.httpbridge.internal.ViewServlet;
import org.sonatype.nexus.repository.httpbridge.internal.describe.DescriptionHelper;
import org.sonatype.nexus.repository.httpbridge.internal.describe.DescriptionRenderer;
import org.sonatype.nexus.repository.manager.RepositoryManager;
import org.sonatype.nexus.security.anonymous.AnonymousHelper;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.AuthorizationException;
import org.apache.shiro.subject.Subject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.repository.docker.DockerException.Code.DENIED;
import static org.sonatype.nexus.repository.docker.DockerException.Code.NAME_UNKNOWN;
import static org.sonatype.nexus.repository.docker.DockerException.Code.UNAVAILABLE;
import static org.sonatype.nexus.repository.docker.DockerException.Code.UNSUPPORTED;

/**
 * The address {@code /v2}, which the registry protocol demands at the root of a host. Finds out which repository is
 * meant and passes the request on to it. The name of the repository is the first part of the image name, unless the
 * request came through the repository's own port.
 */
@WebServlet({DockerServlet.MOUNT_POINT, DockerServlet.MOUNT_POINT + "/*"})
@Component
class DockerServlet
    extends ViewServlet
{
  static final String MOUNT_POINT = "/v2";

  private final transient RepositoryManager repositories;

  private final transient DockerTokens tokens;

  @Autowired
  DockerServlet(
      final RepositoryManager repositories,
      final HttpResponseSenderSelector senders,
      final DescriptionHelper descriptionHelper,
      final DescriptionRenderer descriptionRenderer,
      final DockerTokens tokens)
  {
    super(repositories, senders, descriptionHelper, descriptionRenderer);
    this.repositories = requireNonNull(repositories);
    this.tokens = requireNonNull(tokens);
  }

  @Override
  protected void doService(final HttpServletRequest request, final HttpServletResponse response) throws Exception {
    response.setHeader("Docker-Distribution-Api-Version", "registry/2.0");
    String path = request.getPathInfo() == null ? "/" : request.getPathInfo();
    if ("/".equals(path)) {
      ping(request, response);
    }
    else if (DockerChallenge.TOKEN_PATH.equals(path)) {
      token(request, response);
    }
    else {
      dispatch(request, response, path);
    }
  }

  /**
   * Clients ask this first to learn how to log in, also before requests that anonymous users may make. So it demands
   * a token even where none is needed.
   */
  private static void ping(final HttpServletRequest request, final HttpServletResponse response) throws IOException {
    Subject subject = SecurityUtils.getSubject();
    boolean hasToken = Boolean.TRUE.equals(request.getAttribute(DockerRequests.TOKEN));
    if (isUser(subject) || (hasToken && AnonymousHelper.isAnonymous(subject))) {
      DockerChallenge.body(request, response, DockerResponses.json(Map.of()));
    }
    else {
      DockerChallenge.send(request, response, null, false);
    }
  }

  private void token(final HttpServletRequest request, final HttpServletResponse response) throws IOException {
    if (!"GET".equals(request.getMethod())) {
      // clients that try the newer way, POST, then fall back to this one
      DockerChallenge.error(request, response, UNSUPPORTED, "Use GET to get a token");
      return;
    }
    Subject subject = SecurityUtils.getSubject();
    boolean hasToken = Boolean.TRUE.equals(request.getAttribute(DockerRequests.TOKEN));
    String token;
    // a token must not get another one, or access would never end after the credentials were revoked
    if (isUser(subject) && !hasToken) {
      token = tokens.issue(subject.getPrincipals());
    }
    else if (AnonymousHelper.isAnonymous(subject)) {
      token = DockerTokens.ANONYMOUS;
    }
    else {
      response.setHeader("WWW-Authenticate", "Basic realm=\"Nexus\"");
      DockerChallenge.error(request, response, DockerException.Code.UNAUTHORIZED, "Authentication is required");
      return;
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("token", token);
    body.put("access_token", token);
    body.put("expires_in", DockerTokens.LIFETIME.toSeconds());
    response.setHeader("Cache-Control", "no-store");
    DockerChallenge.body(request, response, DockerResponses.json(body));
  }

  private void dispatch(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final String path) throws Exception
  {
    String repositoryName = (String) request.getAttribute(DockerRequests.PORT_REPOSITORY);
    String prefix = request.getContextPath() + DockerPath.ROOT;
    String rest = path.substring(1);
    if (repositoryName == null) {
      int slash = rest.indexOf('/');
      repositoryName = slash < 0 ? rest : rest.substring(0, slash);
      rest = slash < 0 ? "" : rest.substring(slash + 1);
      prefix += repositoryName + '/';
    }

    boolean user = isUser(SecurityUtils.getSubject());
    Repository repository = repositories.get(repositoryName);
    if (repository == null || !DockerFormat.NAME.equals(repository.getFormat().getValue())) {
      if (user) {
        DockerChallenge.error(request, response, NAME_UNKNOWN,
            "There is no such Docker repository; images are addressed as <host>/<repository>/<image>");
      }
      else {
        DockerChallenge.send(request, response, null, false); // do not tell strangers which repositories exist
      }
      return;
    }
    String image = image(path);
    if (!user && DockerSecurityFacet.isLoginRequired(repository)) {
      DockerChallenge.send(request, response, image, false);
      return;
    }
    if (!repository.getConfiguration().isOnline()) {
      DockerChallenge.error(request, response, UNAVAILABLE, "The repository is offline");
      return;
    }

    request.setAttribute(DockerRequests.PREFIX, prefix);
    String viewPath = '/' + repositoryName + DockerPath.ROOT + rest;
    try {
      super.doService(new HttpServletRequestWrapper(request)
      {
        @Override
        public String getPathInfo() {
          return viewPath;
        }
      }, response);
    }
    catch (AuthorizationException e) {
      if (user) {
        DockerChallenge.error(request, response, DENIED, "You do not have permission for this");
      }
      else {
        DockerChallenge.send(request, response, image, false);
      }
    }
  }

  static boolean isUser(final Subject subject) {
    return subject.isAuthenticated() && !AnonymousHelper.isAnonymous(subject);
  }

  /** @return name of the image as the client sees it */
  @Nullable
  private static String image(final String path) {
    try {
      return DockerPath.parse(MOUNT_POINT + path).image();
    }
    catch (DockerException e) {
      return null;
    }
  }
}
