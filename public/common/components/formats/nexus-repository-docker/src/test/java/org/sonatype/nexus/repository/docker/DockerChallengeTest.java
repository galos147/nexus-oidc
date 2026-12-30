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

import org.sonatype.nexus.common.app.BaseUrlHolder;

import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DockerChallengeTest
{
  private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v2/");

  DockerChallengeTest() {
    request.setServerName("evil.example");
    request.setServerPort(5000);
  }

  @Test
  void theLoginIsAtTheAddressOfNexus() throws Exception {
    assertTrue(challenge().startsWith("Bearer realm=\"https://nexus.example.com/v2/token\""), challenge());
  }

  @Test
  void aPortOfARepositoryKeepsTheAddressOfTheClient() throws Exception {
    request.setAttribute(DockerRequests.PORT_REPOSITORY, "mine");
    assertTrue(challenge().startsWith("Bearer realm=\"http://evil.example:5000/v2/token\""), challenge());
  }

  private String challenge() throws Exception {
    HttpServletResponse response = mock(HttpServletResponse.class);
    when(response.getOutputStream()).thenReturn(mock(ServletOutputStream.class));
    ArgumentCaptor<String> challenge = ArgumentCaptor.forClass(String.class);
    BaseUrlHolder.call("https://nexus.example.com", "", () -> {
      DockerChallenge.send(request, response, null, false);
      return null;
    });
    verify(response).setHeader("Cache-Control", "no-store");
    verify(response).setHeader(eq("WWW-Authenticate"), challenge.capture());
    return challenge.getValue();
  }
}
