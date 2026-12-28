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

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import jakarta.inject.Provider;
import jakarta.servlet.http.HttpServletRequest;

import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.security.subject.FakeAlmightySubject;

import org.apache.shiro.SecurityUtils;
import org.apache.shiro.mgt.DefaultSecurityManager;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.util.ThreadContext;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.Silent.class)
public class AnonymousFilterTest
{
  private AnonymousFilter underTest;

  private static String ANONYMOUS_USER = "anonymousUser";

  @Mock
  private Provider<AnonymousManager> anonymousManagerProvider;

  @Mock
  private Provider<EventManager> eventManager;

  @Mock
  private HttpServletRequest request;

  @Mock
  private AnonymousManager anonymousManager;

  @Before
  public void setup() {
    underTest = new AnonymousFilter(anonymousManagerProvider, eventManager);
    ThreadContext.bind(FakeAlmightySubject.forUserId(ANONYMOUS_USER));
  }

  @Test
  public void testBuildSubjectWhenIsAnonymousUser() throws Exception {
    when(eventManager.get()).thenReturn(mock(EventManager.class));
    when(anonymousManagerProvider.get()).thenReturn(anonymousManager);
    when(anonymousManager.isEnabled()).thenReturn(true);
    when(anonymousManager.getConfiguration()).thenReturn(mock(AnonymousConfiguration.class));
    when(anonymousManager.getConfiguration().getUserId()).thenReturn(ANONYMOUS_USER);

    underTest.preHandle(request, null);

    verify(anonymousManager).buildSubject();
  }

  /**
   * As in a real request, where Shiro runs the filter within the subject it found. A subject that is only bound with
   * {@code ThreadContext} would be ignored there on Java 25.
   */
  @Test
  public void restOfRequestRunsAsAnonymous() throws Exception {
    DefaultSecurityManager securityManager = new DefaultSecurityManager();
    Subject unknown = new Subject.Builder(securityManager).sessionCreationEnabled(false).buildSubject();
    Subject anonymous = new Subject.Builder(securityManager).sessionCreationEnabled(false)
        .principals(new AnonymousPrincipalCollection(ANONYMOUS_USER, "realm"))
        .buildSubject();
    when(eventManager.get()).thenReturn(mock(EventManager.class));
    when(anonymousManagerProvider.get()).thenReturn(anonymousManager);
    when(anonymousManager.isEnabled()).thenReturn(true);
    when(anonymousManager.getConfiguration()).thenReturn(mock(AnonymousConfiguration.class));
    when(anonymousManager.getConfiguration().getUserId()).thenReturn(ANONYMOUS_USER);
    when(anonymousManager.buildSubject()).thenReturn(anonymous);
    Map<String, Object> attributes = new HashMap<>();
    doAnswer(call -> attributes.put(call.getArgument(0), call.getArgument(1)))
        .when(request).setAttribute(any(), any());
    doAnswer(call -> attributes.remove(call.<String>getArgument(0))).when(request).removeAttribute(any());
    when(request.getAttribute(any())).thenAnswer(call -> attributes.get(call.<String>getArgument(0)));

    List<Boolean> seen = new ArrayList<>();
    unknown.execute((Callable<Void>) () -> {
      underTest.doFilterInternal(request, null,
          (req, res) -> seen.add(AnonymousHelper.isAnonymous(SecurityUtils.getSubject())));
      seen.add(AnonymousHelper.isAnonymous(SecurityUtils.getSubject()));
      return null;
    });

    assertEquals(List.of(true, false), seen);
  }

  @Test
  public void failureOfRequestIsPassedOn() throws Exception {
    Subject anonymous = new Subject.Builder(new DefaultSecurityManager()).buildSubject();
    when(request.getAttribute(any())).thenReturn(anonymous);

    IOException thrown = assertThrows(IOException.class, () -> underTest.executeChain(request, null, (req, res) -> {
      throw new IOException("expected");
    }));

    assertEquals("expected", thrown.getMessage());
  }

  @After
  public void cleanup() {
    ThreadContext.remove();
  }

}
