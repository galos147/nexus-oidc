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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.crypto.secrets.Secret;
import org.sonatype.nexus.crypto.secrets.SecretsService;
import org.sonatype.nexus.security.authz.AuthorizationConfigurationChanged;
import org.sonatype.nexus.testdb.DataSessionRule;

import org.apache.shiro.subject.Subject;
import org.apache.shiro.util.ThreadContext;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class OidcSettingsTest
{
  @Rule
  public DataSessionRule sessionRule = new DataSessionRule().access(OidcSettingsDAO.class);

  private final EventManager eventManager = mock(EventManager.class);

  private final SecretsService secrets = mock(SecretsService.class);

  /** Plays the encrypted store: ID to plain value. */
  private final Map<String, String> encrypted = new HashMap<>();

  private final Map<String, String> properties = new HashMap<>();

  private OidcSettingsStore store;

  @Before
  public void setUp() {
    ThreadContext.bind(mock(Subject.class));
    store = spy(new OidcSettingsStore(sessionRule));
    store.setDependencies(eventManager);
    when(secrets.encrypt(any(), any(), any())).thenAnswer(call -> {
      String id = "_" + (encrypted.size() + 1);
      encrypted.put(id, new String(call.<char[]>getArgument(1)));
      return secret(id);
    });
    when(secrets.from(any())).thenAnswer(call -> secret(call.getArgument(0)));
  }

  @After
  public void tearDown() {
    ThreadContext.unbindSubject();
  }

  @Test
  public void nothingConfiguredMeansSwitchedOff() {
    OidcSettings settings = settings();

    assertThat(settings.isEnabled()).isFalse();
    assertThat(settings.get()).isEmpty();
    assertThat(settings.data().getScopes()).isEqualTo("openid profile email");
  }

  @Test
  public void propertiesApplyUntilSomethingIsSaved() {
    configureByProperties();
    assertThat(settings().get().orElseThrow().clientId()).isEqualTo("from-properties");

    OidcSettingsData data = settings().data();
    data.setClientId("from-ui");
    settings().save(data, null);

    OidcSettings restarted = settings();
    assertThat(restarted.get().orElseThrow().clientId()).isEqualTo("from-ui");
    // everything else was carried over, including the secret and the mappings
    assertThat(restarted.get().orElseThrow().clientSecret()).isEqualTo("property-secret");
    assertThat(restarted.get().orElseThrow().groupRoles()).containsOnlyKeys("devs");
  }

  @Test
  public void aChangeAppliesAtOnceAndAfterARestart() {
    OidcSettings settings = settings();

    settings.save(valid(), "s3cr3t".toCharArray());

    for (OidcSettings each : List.of(settings, settings())) {
      OidcConfiguration configuration = each.get().orElseThrow();
      assertThat(configuration.issuer()).isEqualTo("https://idp.example.com");
      assertThat(configuration.clientSecret()).isEqualTo("s3cr3t");
      assertThat(configuration.providerName()).isEqualTo("Company SSO");
    }
    verify(eventManager).post(any(AuthorizationConfigurationChanged.class));
  }

  @Test
  public void theDatabaseNeverHoldsTheSecretItself() {
    settings().save(valid(), "s3cr3t".toCharArray());

    assertThat(store.load().orElseThrow().getClientSecret()).isEqualTo("_1");
    assertThat(store.load().orElseThrow().toString()).doesNotContain("s3cr3t", "_1");
  }

  @Test
  public void theSecretIsKeptUntilReplacedAndTheOldOneIsRemoved() {
    OidcSettings settings = settings();
    settings.save(valid(), "first".toCharArray());

    settings.save(valid(), null);
    assertThat(settings.get().orElseThrow().clientSecret()).isEqualTo("first");
    verify(secrets, never()).remove(any());

    settings.save(valid(), "second".toCharArray());
    assertThat(settings.get().orElseThrow().clientSecret()).isEqualTo("second");
    verify(secrets).remove(any());
  }

  @Test
  public void anotherIssuerNeverReceivesTheStoredSecret() {
    OidcSettings settings = settings();
    settings.save(valid(), "s3cr3t".toCharArray());
    OidcSettingsData moved = valid();
    moved.setIssuer("https://attacker.example.com");

    assertInvalid(settings, moved, null, "clientSecret");
    // nor by switching SSO off in between
    moved.setEnabled(false);
    assertInvalid(settings, moved, null, "clientSecret");

    assertThat(settings.get().orElseThrow().issuer()).isEqualTo("https://idp.example.com");
  }

  @Test
  public void invalidSettingsCannotBeEnabled() {
    OidcSettings settings = settings();
    OidcSettingsData data = valid();

    assertInvalid(settings, data, null, "clientSecret");
    data.setRedirectUri("http://nexus.example.com/oidc/callback");
    assertInvalid(settings, data, "s3cr3t", "redirectUri");
    data.setRedirectUri("https://nexus.example.com/oidc/callback");
    data.setSessionLifetimeMinutes("0");
    assertInvalid(settings, data, "s3cr3t", "sessionLifetimeMinutes");

    assertThat(store.load()).isEmpty();
    assertThat(encrypted).isEmpty();
    assertThat(settings.isEnabled()).isFalse();
  }

  @Test
  public void incompleteSettingsCanBeSavedWhileSwitchedOffButNotUnsafeOnes() {
    OidcSettings settings = settings();
    OidcSettingsData data = settings.data();
    data.setIssuer("https://idp.example.com");
    settings.save(data, null);
    assertThat(settings.data().getIssuer()).isEqualTo("https://idp.example.com");
    assertThat(settings.get()).isEmpty();

    data.setIssuer("http://idp.example.com");
    assertInvalid(settings, data, null, "issuer");
  }

  @Test
  public void aFailedSaveLeavesNoSecretBehindAndChangesNothing() {
    OidcSettings settings = settings();
    doThrow(new IllegalStateException("database")).when(store).save(any());

    assertThatExceptionOfType(IllegalStateException.class)
        .isThrownBy(() -> settings.save(valid(), "s3cr3t".toCharArray()));

    verify(secrets).remove(any());
    assertThat(settings.isEnabled()).isFalse();
  }

  @Test
  public void groupsAreMappedOneAtATime() {
    OidcSettings settings = settings();
    settings.save(valid(), "s3cr3t".toCharArray());

    settings.mapGroup("a;b=c", List.of("dev", "reader"));
    settings.mapGroup("admins", List.of("nx-admin"));
    settings.mapGroup("admins", List.of());

    assertThat(settings.get().orElseThrow().groupRoles()).containsOnlyKeys("a;b=c");
    assertThat(settings().get().orElseThrow().groupRoles().get("a;b=c")).containsExactly("dev", "reader");
    // a change of settings leaves mappings alone, whatever the caller sends
    OidcSettingsData data = valid();
    data.setGroupRoles(Map.of("everyone", List.of("nx-admin")));
    settings.save(data, null);
    assertThat(settings.get().orElseThrow().groupRoles()).containsOnlyKeys("a;b=c");
  }

  @Test
  public void anUnreadableSecretDisablesLoginButNotNexus() {
    settings().save(valid(), "s3cr3t".toCharArray());
    when(secrets.from(any())).thenThrow(new IllegalStateException("key _1 lost"));

    OidcSettings restarted = settings();

    assertThat(restarted.get()).isEmpty();
    assertThat(restarted.isEnabled()).isTrue();
    assertThat(restarted.problem()).contains("clientSecret").doesNotContain("_1");
  }

  @Test
  public void aSecretThatIsUnreadableForNowIsNotSentToAnotherIssuerLater() {
    settings().save(valid(), "s3cr3t".toCharArray());
    when(secrets.from(any())).thenThrow(new IllegalStateException("temporarily unavailable"));
    OidcSettings restarted = settings();
    OidcSettingsData moved = valid();
    moved.setIssuer("https://attacker.example.com");
    moved.setEnabled(false);

    assertInvalid(restarted, moved, null, "clientSecret");

    assertThat(store.load().orElseThrow().getIssuer()).isEqualTo("https://idp.example.com");
  }

  @Test
  public void changingTheReturnedDataDoesNotChangeTheSettings() {
    OidcSettings settings = settings();
    settings.save(valid(), "s3cr3t".toCharArray());

    settings.data().setIssuer("https://other.example.com");

    assertThat(settings.data().getIssuer()).isEqualTo("https://idp.example.com");
  }

  private void configureByProperties() {
    properties.putAll(Map.of(
        "nexus.oidc.enabled", "true",
        "nexus.oidc.issuer", "https://idp.example.com",
        "nexus.oidc.client-id", "from-properties",
        "NEXUS_OIDC_CLIENT_SECRET", "property-secret",
        "nexus.oidc.redirect-uri", "https://nexus.example.com/oidc/callback",
        "nexus.oidc.group-role-mapping", "devs=dev"));
  }

  private OidcSettings settings() {
    return new OidcSettings(properties::get, store, secrets, eventManager);
  }

  private OidcSettingsData valid() {
    OidcSettingsData data = new OidcSettingsData();
    data.setEnabled(true);
    data.setProviderName("Company SSO");
    data.setIssuer("https://idp.example.com");
    data.setClientId("nexus");
    data.setRedirectUri("https://nexus.example.com/oidc/callback");
    return data;
  }

  private static void assertInvalid(
      final OidcSettings settings,
      final OidcSettingsData data,
      final String secret,
      final String field)
  {
    assertThatExceptionOfType(InvalidSettingException.class)
        .isThrownBy(() -> settings.save(data, secret == null ? null : secret.toCharArray()))
        .satisfies(e -> assertThat(e.field()).isEqualTo(field));
  }

  private Secret secret(final String id) {
    Secret secret = mock(Secret.class);
    when(secret.getId()).thenReturn(id);
    when(secret.decrypt()).thenAnswer(call -> Optional.ofNullable(encrypted.get(id)).orElseThrow().toCharArray());
    return secret;
  }
}
