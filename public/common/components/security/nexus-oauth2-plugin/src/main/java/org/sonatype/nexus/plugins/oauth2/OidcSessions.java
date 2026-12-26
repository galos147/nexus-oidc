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
package org.sonatype.nexus.plugins.oauth2;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.apache.shiro.nexus.NexusWebSessionManager;
import org.apache.shiro.session.InvalidSessionException;
import org.apache.shiro.session.Session;
import org.apache.shiro.session.mgt.DefaultSessionKey;
import org.apache.shiro.subject.PrincipalCollection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;
import static org.apache.shiro.subject.support.DefaultSubjectContext.PRINCIPALS_SESSION_KEY;

/**
 * Ends sessions opened through OIDC, and only those. The {@code SessionInvalidator} of Nexus goes by username alone,
 * so it would also end the sessions of a local user who has the same name.
 */
@Component
@ConditionalOnOidcAvailable
class OidcSessions
{
  private static final Logger log = LoggerFactory.getLogger(OidcSessions.class);

  private final NexusWebSessionManager sessionManager;

  @Autowired
  OidcSessions(final NexusWebSessionManager sessionManager) {
    this.sessionManager = requireNonNull(sessionManager);
  }

  int endAllOf(final String userId, final String reason) {
    int ended = end(session -> userId.equals(userIdOf(session)));
    log.info("Ended {} session(s) of OIDC user {}: {}", ended, userId, reason);
    return ended;
  }

  int endOlderThan(final Duration lifetime) {
    long latestStart = System.currentTimeMillis() - lifetime.toMillis();
    int ended = end(session -> userIdOf(session) != null && session.getStartTimestamp().getTime() <= latestStart);
    if (ended > 0) {
      log.info("Ended {} OIDC session(s) that reached the maximum lifetime", ended);
    }
    return ended;
  }

  /** Ends the sessions of users who would not get in any more, given the user ID. */
  int endWithoutAccess(final Predicate<String> hasAccess) {
    Map<String, Boolean> known = new HashMap<>();
    int ended = end(session -> {
      String userId = userIdOf(session);
      return userId != null && !known.computeIfAbsent(userId, hasAccess::test);
    });
    if (ended > 0) {
      log.info("Ended {} OIDC session(s) of users who no longer have access", ended);
    }
    return ended;
  }

  int countOf(final String userId) {
    int count = 0;
    for (Session session : List.copyOf(sessionManager.getSessionDAO().getActiveSessions())) {
      try {
        if (userId.equals(userIdOf(session))) {
          count++;
        }
      }
      catch (InvalidSessionException e) {
        log.trace("Session has already ended", e);
      }
    }
    return count;
  }

  private int end(final Predicate<Session> condition) {
    int ended = 0;
    for (Session session : List.copyOf(sessionManager.getSessionDAO().getActiveSessions())) {
      try {
        if (condition.test(session)) {
          // unlike deleting it, this also marks the session itself, so a request in progress cannot bring it back
          sessionManager.stop(new DefaultSessionKey(session.getId()));
          ended++;
        }
      }
      catch (InvalidSessionException e) {
        log.trace("Session has already ended", e);
      }
    }
    return ended;
  }

  private static String userIdOf(final Session session) {
    return session.getAttribute(PRINCIPALS_SESSION_KEY) instanceof PrincipalCollection principals
        && !principals.fromRealm(OidcRealm.NAME).isEmpty()
            ? principals.getPrimaryPrincipal().toString()
            : null;
  }
}
