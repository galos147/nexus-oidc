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
package org.sonatype.nexus.extdirect.internal;

import java.util.concurrent.Callable;

import org.sonatype.nexus.common.app.BaseUrlHolder;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.softwarementors.extjs.djn.servlet.ssm.WebContextManager;
import org.apache.shiro.mgt.DefaultSecurityManager;
import org.apache.shiro.subject.Subject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertNotNull;
import static org.mockito.Mockito.mock;

public class ExtDirectJsonRequestProcessorThreadTest
{
  @Before
  public void setUp() {
    BaseUrlHolder.set("http://localhost:8081", "");
    WebContextManager.initializeWebContextForCurrentThread(mock(HttpServlet.class), mock(HttpServletRequest.class),
        mock(HttpServletResponse.class));
  }

  @After
  public void tearDown() {
    BaseUrlHolder.unset();
    WebContextManager.detachFromCurrentThread();
  }

  /**
   * The user interface needs one for each request. Shiro 3 refuses some ways to pass on the subject on Java 25.
   */
  @Test
  public void canBeCreatedWithinRequest() throws Exception {
    Subject subject = new Subject.Builder(new DefaultSecurityManager()).buildSubject();

    assertNotNull(subject.execute((Callable<Object>) ExtDirectJsonRequestProcessorThread::new));
  }
}
