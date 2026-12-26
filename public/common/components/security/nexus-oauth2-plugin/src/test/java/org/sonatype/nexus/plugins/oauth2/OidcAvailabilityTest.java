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

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * In which deployments OIDC exists at all.
 */
class OidcAvailabilityTest
{
  @Test
  void isAvailableWithServerSideSessionsUnlessSwitchedOff() {
    assertThat(isAvailable(Map.of("nexus.session.enabled", "true"))).isTrue();
    assertThat(isAvailable(Map.of("nexus.session.enabled", "true", "nexus.oidc.enabled", "true"))).isTrue();
    assertThat(isAvailable(Map.of("nexus.session.enabled", "true", "nexus.oidc.enabled", "false"))).isFalse();
  }

  @Test
  void isNeverAvailableWithoutServerSideSessions() {
    Map<String, Object> jwtMode =
        Map.of("nexus.session.enabled", "false", "nexus.jwt.enabled", "true", "nexus.oidc.enabled", "true");
    try (LogCapture log = new LogCapture()) {
      assertThat(isAvailable(jwtMode)).isFalse();
      assertThat(log.text()).contains("OIDC login is not available").contains("nexus.jwt.enabled");
    }
  }

  @Test
  void deploymentsThatNeverAskedForOidcAreNotWarned() {
    try (LogCapture log = new LogCapture()) {
      assertThat(isAvailable(Map.of("nexus.session.enabled", "false"))).isFalse();
      assertThat(log.text()).doesNotContain("OIDC login is not available");
    }
  }

  private static boolean isAvailable(final Map<String, Object> properties) {
    try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
      context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", properties));
      context.register(OidcAvailability.class, OidcDefaultRoleExemption.class);
      context.refresh();
      return !context.getBeansOfType(OidcDefaultRoleExemption.class).isEmpty();
    }
  }
}
