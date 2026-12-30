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
package org.sonatype.nexus.internal.app;

import java.util.Map;

import org.sonatype.nexus.common.app.BaseUrlManager;
import org.sonatype.nexus.common.event.EventManager;

import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class BaseUrlCapabilityTest
{
  private static final String URL = "https://nexus.example.com";

  private final BaseUrlManager manager = mock(BaseUrlManager.class);

  @Test
  void existingSettingsDoNotForceTheAddress() throws Exception {
    activate(false, Map.of("url", URL));
    verify(manager).setUrl(URL);
    verify(manager).setForce(false);
  }

  @Test
  void theAddressIsForcedWhenAskedTo() throws Exception {
    activate(false, Map.of("url", URL, "force", "true"));
    verify(manager).setForce(true);
  }

  @Test
  void thePropertyOfTheInstallationWins() throws Exception {
    activate(true, Map.of("url", URL, "force", "false"));
    verify(manager).setForce(true);
  }

  @Test
  void removingTheSettingsEndsIt() throws Exception {
    activate(false, Map.of("url", URL, "force", "true"))
        .onPassivate(new BaseUrlCapabilityConfiguration(Map.of("url", URL)));
    verify(manager).setForce(false);
    verify(manager).setUrl(null);
  }

  private BaseUrlCapability activate(final boolean property, final Map<String, String> settings) throws Exception {
    BaseUrlCapability capability = new BaseUrlCapability(manager, mock(EventManager.class), property);
    capability.onActivate(new BaseUrlCapabilityConfiguration(settings));
    return capability;
  }
}
