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

import java.util.Optional;
import java.util.concurrent.Callable;

import com.google.common.base.Throwables;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.shiro.subject.ExecutionException;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.web.servlet.AdviceFilter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Lets requests with a token of {@link DockerTokens} run as the user it was issued to.
 */
@WebFilter(filterName = DockerTokenFilter.NAME)
@Component
class DockerTokenFilter
    extends AdviceFilter
{
  static final String NAME = "nx-docker-token";

  private static final String BEARER = "Bearer ";

  private static final String SUBJECT = DockerTokenFilter.class.getName() + ".subject";

  private final DockerTokens tokens;

  @Autowired
  DockerTokenFilter(final DockerTokens tokens) {
    this.tokens = requireNonNull(tokens);
  }

  @Override
  protected boolean preHandle(final ServletRequest request, final ServletResponse response) throws Exception {
    HttpServletRequest httpRequest = (HttpServletRequest) request;
    String header = httpRequest.getHeader("Authorization");
    if (header == null || !header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
      return true;
    }
    String token = header.substring(BEARER.length()).trim();
    if (!DockerTokens.ANONYMOUS.equals(token)) {
      Optional<PrincipalCollection> user = tokens.find(token);
      if (user.isEmpty()) {
        DockerChallenge.send(httpRequest, (HttpServletResponse) response, null, true);
        return false;
      }
      request.setAttribute(SUBJECT, new Subject.Builder()
          .principals(user.get())
          .authenticated(true)
          .sessionCreationEnabled(false)
          .buildSubject());
    }
    request.setAttribute(DockerRequests.TOKEN, Boolean.TRUE);
    return true;
  }

  @Override
  protected void executeChain(
      final ServletRequest request,
      final ServletResponse response,
      final FilterChain chain) throws Exception
  {
    Subject subject = (Subject) request.getAttribute(SUBJECT);
    if (subject == null) {
      super.executeChain(request, response, chain);
      return;
    }
    request.removeAttribute(SUBJECT);
    try {
      subject.execute((Callable<Void>) () -> {
        super.executeChain(request, response, chain);
        return null;
      });
    }
    catch (ExecutionException e) {
      Throwables.throwIfInstanceOf(e.getCause(), Exception.class);
      Throwables.throwIfUnchecked(e.getCause());
      throw e;
    }
  }
}
