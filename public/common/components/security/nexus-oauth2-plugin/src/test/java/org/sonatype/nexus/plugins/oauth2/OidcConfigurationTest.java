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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import com.nimbusds.jose.JWSAlgorithm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OidcConfigurationTest
{
  private static final String SECRET = "s3cr3t-value";

  private final Map<String, String> properties = new HashMap<>(Map.of(
      "nexus.oidc.issuer", "https://idp.example.com/realms/nexus",
      "nexus.oidc.client-id", "nexus",
      "NEXUS_OIDC_CLIENT_SECRET", SECRET,
      "nexus.oidc.redirect-uri", "https://nexus.example.com/ctx/oidc/callback",
      "nexus.oidc.group-role-mapping", "admins=nx-admin; /team/dev=dev,reader"));

  @Test
  void loadsValidConfigurationWithSafeDefaults() {
    OidcConfiguration config = load();

    assertThat(config.issuer()).isEqualTo("https://idp.example.com/realms/nexus");
    assertThat(config.clientId()).isEqualTo("nexus");
    assertThat(config.clientSecret()).isEqualTo(SECRET);
    assertThat(config.scopes()).containsExactly("openid", "profile", "email");
    assertThat(config.usernameClaim()).isEqualTo("preferred_username");
    assertThat(config.groupsClaim()).isEqualTo("groups");
    assertThat(config.allowedAlgorithms()).containsExactly(JWSAlgorithm.RS256);
    assertThat(config.groupRoles())
        .isEqualTo(Map.of("admins", Set.of("nx-admin"), "/team/dev", Set.of("dev", "reader")));
  }

  @Test
  void limitsSessionsToAWorkingDayUnlessToldOtherwise() {
    assertThat(load().sessionLifetime()).hasHours(8);

    properties.put("nexus.oidc.session-lifetime-minutes", "30");
    assertThat(load().sessionLifetime()).hasMinutes(30);
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "-1", "10081", "1h", "99999999999"})
  void rejectsAnUnlimitedOrUnreadableSessionLifetime(final String minutes) {
    properties.put("nexus.oidc.session-lifetime-minutes", minutes);

    assertInvalid("nexus.oidc.session-lifetime-minutes");
  }

  @Test
  void derivesUiAddressFromTheConfiguredRedirectUri() {
    assertThat(load().uiBaseUrl()).isEqualTo("https://nexus.example.com/ctx/");
  }

  @Test
  void neverIncludesTheSecretInToString() {
    assertThat(load().toString()).doesNotContain(SECRET);
  }

  @Test
  void readsTheSecretFromAFile(@TempDir final Path dir) throws Exception {
    Path file = Files.writeString(dir.resolve("secret"), "from-file\n");
    properties.remove("NEXUS_OIDC_CLIENT_SECRET");
    properties.put("nexus.oidc.client-secret-file", file.toString());

    assertThat(load().clientSecret()).isEqualTo("from-file");
  }

  @Test
  void refusesASecretStoredAsAPlainProperty() {
    properties.put("nexus.oidc.client-secret", "another-value");

    assertInvalid("nexus.oidc.client-secret-file");
  }

  @Test
  void refusesASecretStoredAsAPlainPropertyAlone() {
    properties.remove("NEXUS_OIDC_CLIENT_SECRET");
    properties.put("nexus.oidc.client-secret", SECRET);

    assertInvalid("nexus.oidc.client-secret-file");
  }

  /** Spring finds the variable under the name of the refused property as well. */
  @Test
  void readsTheSecretFromARealEnvironmentVariable() {
    StandardEnvironment environment = new StandardEnvironment();
    environment.getPropertySources()
        .replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
            new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                Map.of("NEXUS_OIDC_CLIENT_SECRET", SECRET)));
    assertThat(environment.getProperty("nexus.oidc.client-secret")).isEqualTo(SECRET);

    assertThat(OidcConfiguration.readSecret(environment::getProperty)).isEqualTo(SECRET);
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "nexus.oidc.issuer", "nexus.oidc.client-id", "NEXUS_OIDC_CLIENT_SECRET", "nexus.oidc.redirect-uri"})
  void requiresEverySecurityRelevantSetting(final String property) {
    properties.remove(property);

    assertInvalid(property);
  }

  @ParameterizedTest
  @CsvSource({
      "nexus.oidc.issuer, http://idp.example.com/realms/nexus",
      "nexus.oidc.issuer, https://idp.example.com/?a=b",
      "nexus.oidc.issuer, not a url",
      "nexus.oidc.redirect-uri, http://nexus.example.com/oidc/callback",
      "nexus.oidc.redirect-uri, https://nexus.example.com/elsewhere",
      "nexus.oidc.redirect-uri, https://nexus.example.com/oidc/callback?x=y",
      "nexus.oidc.redirect-uri, https://user@nexus.example.com/oidc/callback"})
  void rejectsUnsafeUris(final String property, final String value) {
    properties.put(property, value);

    assertInvalid(property);
  }

  @ParameterizedTest
  @ValueSource(strings = {"localhost", "127.0.0.1", "[::1]"})
  void allowsPlainHttpOnlyOnLoopbackForDevelopment(final String host) {
    properties.put("nexus.oidc.issuer", "http://" + host + ":8080/realms/nexus");

    assertThat(load().issuer()).startsWith("http://" + host);
  }

  @ParameterizedTest
  @ValueSource(strings = {"none", "HS256", "RS256,HS512", "bogus"})
  void rejectsSymmetricUnsignedAndUnknownAlgorithms(final String algorithms) {
    properties.put("nexus.oidc.allowed-algorithms", algorithms);

    assertInvalid("nexus.oidc.allowed-algorithms");
  }

  @ParameterizedTest
  @ValueSource(strings = {"admins", "=nx-admin", "admins=", "admins=nx-admin;;", "a=b;a=c"})
  void rejectsMalformedGroupMappings(final String mapping) {
    properties.put("nexus.oidc.group-role-mapping", mapping);

    assertInvalid("nexus.oidc.group-role-mapping");
  }

  @Test
  void withoutMappingsNoGroupHasAnyRole() {
    properties.remove("nexus.oidc.group-role-mapping");

    assertThat(load().groupRoles()).isEmpty();
  }

  @ParameterizedTest
  @CsvSource({
      "nexus.oidc.redirect-uri, redirectUri", "nexus.oidc.issuer, issuer", "NEXUS_OIDC_CLIENT_SECRET, clientSecret"})
  void problemsNameTheFieldOfTheUserInterface(final String property, final String field) {
    properties.remove(property);

    assertThatThrownBy(this::load).isInstanceOfSatisfying(InvalidSettingException.class, e -> {
      assertThat(e.field()).isEqualTo(field);
      assertThat(e.problem()).isEqualTo("is required");
      assertThat(e.isMissing()).isTrue();
    });
  }

  @Test
  void requiresTheOpenidScope() {
    properties.put("nexus.oidc.scopes", "profile email");

    assertInvalid("nexus.oidc.scopes");
  }

  private OidcConfiguration load() {
    return OidcConfiguration.load(properties::get);
  }

  private void assertInvalid(final String mentioned) {
    assertThatThrownBy(this::load)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining(mentioned)
        .hasMessageNotContaining(SECRET);
  }
}
