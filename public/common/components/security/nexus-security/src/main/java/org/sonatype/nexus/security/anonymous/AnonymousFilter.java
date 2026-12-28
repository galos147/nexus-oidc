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
package org.sonatype.nexus.security.anonymous;

import java.util.Date;
import java.util.Set;
import java.util.concurrent.Callable;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletRequest;

import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.security.ClientInfo;

import com.google.common.base.Throwables;
import com.google.common.cache.CacheBuilder;
import com.google.common.net.HttpHeaders;
import org.springframework.beans.factory.annotation.Autowired;
import jakarta.inject.Provider;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.subject.ExecutionException;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.web.servlet.AdviceFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;
import static java.util.Collections.newSetFromMap;

/**
 * Binds special anonymous subject if current subject is guest and anonymous access is enabled.
 *
 * @see AnonymousManager
 * @since 3.0
 */
@WebFilter(filterName = AnonymousFilter.NAME)
@Component
public class AnonymousFilter
    extends AdviceFilter
{
  public static final String NAME = "nx-anonymous";

  private static final int CACHE_SIZE = 100;

  private static final String ANONYMOUS_SUBJECT = AnonymousFilter.class.getName() + ".anonymousSubject";

  private static final Logger log = LoggerFactory.getLogger(AnonymousFilter.class);

  private final Provider<AnonymousManager> anonymousManager;

  private final Provider<EventManager> eventManager;

  // keep a record of the most recent accesses
  private final Set<ClientInfo> cache = newSetFromMap(
      CacheBuilder.newBuilder().maximumSize(CACHE_SIZE).<ClientInfo, Boolean>build().asMap());

  @Autowired
  public AnonymousFilter(final Provider<AnonymousManager> anonymousManager, final Provider<EventManager> eventManager) {
    this.anonymousManager = requireNonNull(anonymousManager);
    this.eventManager = requireNonNull(eventManager);
  }

  @Override
  protected boolean preHandle(final ServletRequest request, final ServletResponse response) throws Exception {
    Subject subject = SecurityUtils.getSubject();
    AnonymousManager manager = anonymousManager.get();

    if ((subject.getPrincipal() == null || isAnonymousUser(manager, subject))
        && manager.isEnabled()) {
      subject = manager.buildSubject();
      request.setAttribute(ANONYMOUS_SUBJECT, subject);
      log.trace("Using anonymous subject: {}", subject);

      // fire an event if we haven't already seen this ClientInfo since the server started
      if (request instanceof HttpServletRequest) {
        String userId = manager.getConfiguration().getUserId();
        ClientInfo clientInfo = ClientInfo
            .builder()
            .userId(userId)
            .remoteIP(request.getRemoteAddr())
            .userAgent(((HttpServletRequest) request).getHeader(HttpHeaders.USER_AGENT))
            .path(((HttpServletRequest) request).getServletPath())
            .build();
        if (cache.add(clientInfo)) {
          log.trace("Tracking new anonymous access from: {}", clientInfo);
          eventManager.get().post(new AnonymousAccessEvent(clientInfo, new Date()));
        }
      }
    }

    return true;
  }

  /**
   * Runs the rest of the request as the anonymous subject, if {@link #preHandle} chose it. On Java 25 and later Shiro
   * keeps the subject of a request in a scoped value, and ignores one that is bound with {@code ThreadContext}.
   */
  @Override
  protected void executeChain(
      final ServletRequest request,
      final ServletResponse response,
      final FilterChain chain) throws Exception
  {
    Subject subject = (Subject) request.getAttribute(ANONYMOUS_SUBJECT);
    if (subject == null) {
      super.executeChain(request, response, chain);
      return;
    }
    request.removeAttribute(ANONYMOUS_SUBJECT);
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

  private boolean isAnonymousUser(final AnonymousManager manager, final Subject subject) {
    if (manager == null || manager.getConfiguration() == null || manager.getConfiguration().getUserId() == null) {
      return false;
    }
    return manager.getConfiguration().getUserId().equals(subject.getPrincipals().getPrimaryPrincipal());
  }
}
