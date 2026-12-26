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
import java.util.Optional;
import java.util.function.UnaryOperator;

import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.crypto.secrets.SecretsService;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Settings that come from properties, with nothing in the database.
 */
class TestSettings
{
  private TestSettings() {
    // static helpers only
  }

  static OidcSettings of(final UnaryOperator<String> properties) {
    OidcSettingsStore store = mock(OidcSettingsStore.class);
    when(store.load()).thenReturn(Optional.empty());
    return new OidcSettings(name -> "nexus.oidc.enabled".equals(name) ? "true" : properties.apply(name), store,
        mock(SecretsService.class), mock(EventManager.class));
  }

  static OidcSettings mapping(final String groupRoleMapping) {
    return of(Map.of(
        "nexus.oidc.issuer", "https://idp.example.com",
        "nexus.oidc.client-id", "nexus",
        "NEXUS_OIDC_CLIENT_SECRET", "secret",
        "nexus.oidc.redirect-uri", "https://nexus.example.com/oidc/callback",
        "nexus.oidc.group-role-mapping", groupRoleMapping)::get);
  }
}
