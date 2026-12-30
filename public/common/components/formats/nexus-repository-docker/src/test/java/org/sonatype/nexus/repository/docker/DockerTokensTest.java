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

import java.util.concurrent.atomic.AtomicLong;

import org.sonatype.nexus.security.UserPrincipalsExpired;
import org.sonatype.nexus.security.UserPrincipalsHelper;
import org.sonatype.nexus.security.user.UserNotFoundException;
import org.sonatype.nexus.security.user.UserStatus;

import com.google.common.base.Ticker;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DockerTokensTest
{
  private final PrincipalCollection user = new SimplePrincipalCollection("jane", "realm");

  private final UserPrincipalsHelper users = mock(UserPrincipalsHelper.class);

  private final AtomicLong nanoseconds = new AtomicLong();

  private final DockerTokens tokens = new DockerTokens(users, new Ticker()
  {
    @Override
    public long read() {
      return nanoseconds.get();
    }
  });

  @BeforeEach
  void setUp() throws Exception {
    when(users.getUserStatus(user)).thenReturn(UserStatus.active);
  }

  @Test
  void findsTheUserUntilTheTokenExpires() {
    String token = tokens.issue(user);

    nanoseconds.addAndGet(DockerTokens.LIFETIME.toNanos() - 1);
    assertThat(tokens.find(token)).contains(user);

    nanoseconds.incrementAndGet();
    assertThat(tokens.find(token)).isEmpty();
  }

  @Test
  void refusesOtherTokens() {
    String token = tokens.issue(user);

    assertThat(tokens.find(token + "x")).isEmpty();
    assertThat(tokens.find("")).isEmpty();
    assertThat(tokens.issue(user)).isNotEqualTo(token);
  }

  @Test
  void refusesUsersWhoWereDisabledOrDeleted() throws Exception {
    String token = tokens.issue(user);

    when(users.getUserStatus(user)).thenReturn(UserStatus.disabled);
    assertThat(tokens.find(token)).isEmpty();

    when(users.getUserStatus(user)).thenThrow(new UserNotFoundException("jane"));
    assertThat(tokens.find(token)).isEmpty();
  }

  @Test
  void theNextUserWithTheSameNameCannotUseTheTokenOfADeletedOne() throws Exception {
    PrincipalCollection other = new SimplePrincipalCollection("john", "realm");
    when(users.getUserStatus(other)).thenReturn(UserStatus.active);
    String token = tokens.issue(user);
    String tokenOfOther = tokens.issue(other);

    tokens.on(new UserPrincipalsExpired("jane", "default"));

    assertThat(tokens.find(token)).isEmpty();
    assertThat(tokens.find(tokenOfOther)).contains(other);
  }
}
