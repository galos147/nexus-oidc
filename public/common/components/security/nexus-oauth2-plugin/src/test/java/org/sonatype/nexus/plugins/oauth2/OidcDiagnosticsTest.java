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

import java.util.List;
import java.util.Map;

import org.sonatype.nexus.httpclient.HttpClientManager;
import org.sonatype.nexus.httpclient.HttpClientPlan;
import org.sonatype.nexus.plugins.oauth2.OidcDiagnostics.Check;
import org.sonatype.nexus.plugins.oauth2.OidcDiagnostics.Failure;
import org.sonatype.nexus.plugins.oauth2.OidcLoginException.Reason;
import org.sonatype.nexus.security.realm.RealmManager;

import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OidcDiagnosticsTest
{
  private final RealmManager realmManager = mock(RealmManager.class);

  private final HttpClientManager httpClientManager = mock(HttpClientManager.class);

  private StubIdentityProvider provider;

  private Map<String, String> configuration;

  @BeforeEach
  void setUp() throws Exception {
    provider = new StubIdentityProvider();
    configuration = provider.configuration();
    when(realmManager.isRealmEnabled(anyString())).thenReturn(true);
    when(httpClientManager.create(any())).thenAnswer(call -> {
      HttpClientPlan plan = new HttpClientPlan();
      call.<HttpClientPlan.Customizer>getArgument(0).customize(plan);
      return plan.getClient().setDefaultRequestConfig(plan.getRequest().build()).build();
    });
  }

  @AfterEach
  void tearDown() {
    provider.close();
  }

  @Test
  void everythingIsFineWithAWorkingProvider() {
    assertThat(problems()).containsExactly("localAdministrator");
    assertThat(diagnostics().run()).extracting(Check::name)
        .containsExactly("localLogin", "localAdministrator", "settings", "realm", "mappings", "discovery", "issuer",
            "keys");
  }

  @Test
  void namesWhatIsWrongInNexus() {
    when(realmManager.isRealmEnabled(anyString())).thenReturn(false);
    configuration.put("nexus.oidc.group-role-mapping", "devs=deleted-role");

    assertThat(problems()).contains("localLogin", "realm", "mappings");

    configuration.remove("nexus.oidc.client-id");
    assertThat(problems()).contains("settings").doesNotContain("discovery");
  }

  @Test
  void namesWhatIsWrongAtTheProvider() throws Exception {
    provider.metadata = json -> json.replaceFirst("\"issuer\":\"[^\"]*\"", "\"issuer\":\"https://other.example.com\"");
    assertThat(problems()).contains("issuer").doesNotContain("discovery");

    provider.metadata = json -> json;
    provider.publishedKey = new RSAKey.Builder(provider.publishedKey).keyUse(KeyUse.ENCRYPTION).build();
    assertThat(problems()).contains("keys").doesNotContain("issuer");

    provider.close();
    assertThat(problems()).contains("discovery");
  }

  @Test
  void checkingSendsNoSecret() {
    try (LogCapture log = new LogCapture()) {
      diagnostics().run();

      assertThat(log.text()).doesNotContain(StubIdentityProvider.CLIENT_SECRET);
      assertThat(provider.jwksRequests).isEqualTo(1);
    }
  }

  @Test
  void repeatedFailuresAreCountedAndOldOnesDropped() {
    OidcDiagnostics diagnostics = diagnostics();
    diagnostics.failed("ref-1", Reason.INVALID_TOKEN, "expired");
    for (int i = 0; i < 100; i++) {
      diagnostics.failed("noise-" + i, Reason.INVALID_STATE, "no pending login");
    }

    assertThat(diagnostics.failures()).extracting(Failure::count).containsExactly(100, 1);
    assertThat(diagnostics.failures().get(0).reference()).isEqualTo("noise-99");

    for (int i = 0; i < 100; i++) {
      diagnostics.failed("ref", Reason.NOT_AUTHORIZED, "user " + i);
    }
    assertThat(diagnostics.failures()).hasSize(20);
  }

  @Test
  void remembersTheLastSuccess() {
    OidcDiagnostics diagnostics = diagnostics();
    assertThat(diagnostics.lastSuccess()).isNull();

    diagnostics.succeeded("jdoe");

    assertThat(diagnostics.lastSuccess().userId()).isEqualTo("jdoe");
  }

  private List<String> problems() {
    return diagnostics().run().stream().filter(check -> !check.ok()).map(Check::name).toList();
  }

  private OidcDiagnostics diagnostics() {
    OidcSettings settings = TestSettings.of(configuration::get);
    return new OidcDiagnostics(settings, TestSettings.roles(settings), realmManager,
        new OidcClientFactory(httpClientManager));
  }
}
