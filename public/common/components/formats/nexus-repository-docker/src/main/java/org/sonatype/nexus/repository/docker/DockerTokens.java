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

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

import org.sonatype.nexus.common.event.EventAware;
import org.sonatype.nexus.security.UserPrincipalsExpired;
import org.sonatype.nexus.security.UserPrincipalsHelper;
import org.sonatype.nexus.security.user.UserNotFoundException;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Ticker;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.eventbus.AllowConcurrentEvents;
import com.google.common.eventbus.Subscribe;
import org.apache.shiro.subject.PrincipalCollection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Tokens that clients get for their credentials and then use for some requests. They live for a short time, because an
 * access token of single sign-on, or a password, may be revoked after it was exchanged for one. A token only tells who
 * the user is: what the user may do is decided for each request.
 */
@Component
class DockerTokens
    implements EventAware
{
  /** The token of everybody without an account. It is no secret and grants what anonymous access grants anyway. */
  static final String ANONYMOUS = "anonymous";

  static final Duration LIFETIME = Duration.ofMinutes(5);

  private static final int MAX_TOKENS = 100_000;

  private final SecureRandom random = new SecureRandom();

  private final Cache<String, PrincipalCollection> tokens;

  private final UserPrincipalsHelper users;

  @Autowired
  DockerTokens(final UserPrincipalsHelper users) {
    this(users, Ticker.systemTicker());
  }

  @VisibleForTesting
  DockerTokens(final UserPrincipalsHelper users, final Ticker ticker) {
    this.users = requireNonNull(users);
    this.tokens = CacheBuilder.newBuilder()
        .expireAfterWrite(LIFETIME)
        .maximumSize(MAX_TOKENS)
        .ticker(ticker)
        .build();
  }

  String issue(final PrincipalCollection user) {
    byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    tokens.put(token, user);
    return token;
  }

  /** @return the user, unless the token has expired or the user has been disabled or deleted since */
  Optional<PrincipalCollection> find(final String token) {
    return Optional.ofNullable(tokens.getIfPresent(token)).filter(this::isActive);
  }

  /** Tokens of a deleted user must not work for the next user with the same ID. */
  @Subscribe
  @AllowConcurrentEvents
  public void on(final UserPrincipalsExpired event) {
    String userId = event.getUserId();
    tokens.asMap().values().removeIf(user -> userId == null || userId.equals(user.getPrimaryPrincipal().toString()));
  }

  private boolean isActive(final PrincipalCollection user) {
    try {
      return users.getUserStatus(user).isActive();
    }
    catch (UserNotFoundException e) {
      return false;
    }
  }
}
