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

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.sonatype.nexus.plugins.oauth2.SsoApi.Settings;
import org.sonatype.nexus.plugins.oauth2.SsoApi.SettingsUpdate;
import org.sonatype.nexus.plugins.oauth2.SsoApi.UserStatusUpdate;
import org.sonatype.nexus.rest.ValidationErrorsException;
import org.sonatype.nexus.rest.WebApplicationMessageException;
import org.sonatype.nexus.security.user.UserNotFoundException;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.ws.rs.Path;
import org.apache.shiro.authz.UnauthenticatedException;
import org.apache.shiro.authz.UnauthorizedException;
import org.apache.shiro.authz.annotation.RequiresAuthentication;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.util.ThreadContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SsoAdministrationResourceTest
{
  private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());

  private final OidcAdministration administration = mock(OidcAdministration.class);

  private final OidcDiagnostics diagnostics = mock(OidcDiagnostics.class);

  private final OidcSettings settings = TestSettings.mapping("devs=dev");

  private final SsoAdministrationResource resource =
      new SsoAdministrationResource(settings, administration, diagnostics);

  private final Subject subject = mock(Subject.class);

  @BeforeEach
  void setUp() {
    when(subject.isAuthenticated()).thenReturn(true);
    ThreadContext.bind(subject);
  }

  @AfterEach
  void tearDown() {
    ThreadContext.unbindSubject();
  }

  @Test
  void everyoneElseIsRefused() {
    doThrow(new UnauthorizedException()).when(subject).checkPermission("nexus:*");
    assertThatExceptionOfType(UnauthorizedException.class).isThrownBy(resource::getSettings);
    assertThatExceptionOfType(UnauthorizedException.class).isThrownBy(() -> resource.deleteUser("jdoe"));

    when(subject.isAuthenticated()).thenReturn(false);
    assertThatExceptionOfType(UnauthenticatedException.class).isThrownBy(resource::getMappings);
    verifyNoInteractions(administration);
  }

  @Test
  void everyOperationTakesAnAdministrator() {
    List<Method> operations = Arrays.stream(SsoAdministrationResource.class.getDeclaredMethods())
        .filter(method -> method.isAnnotationPresent(Path.class))
        .toList();

    assertThat(operations).hasSizeGreaterThan(10).allSatisfy(operation -> {
      assertThat(operation.isAnnotationPresent(RequiresAuthentication.class)).isTrue();
      assertThat(operation.getAnnotation(RequiresPermissions.class).value()).containsExactly("nexus:*");
    });
  }

  @Test
  void theSecretIsNeverSentToTheBrowser() throws Exception {
    Settings answer = resource.getSettings();

    assertThat(answer.clientSecretSet()).isTrue();
    assertThat(json.writeValueAsString(answer)).doesNotContain("\"secret\"").contains("\"clientSecretSet\":true");
  }

  @Test
  void aBlankSecretKeepsTheCurrentOne() throws Exception {
    resource.setSettings(update("{\"issuer\":\" https://idp.example.com \",\"clientSecret\":\" \",\"stored\":true}"));

    ArgumentCaptor<OidcSettingsData> data = ArgumentCaptor.forClass(OidcSettingsData.class);
    verify(administration).saveSettings(data.capture(), isNull());
    assertThat(data.getValue().getIssuer()).isEqualTo("https://idp.example.com");

    resource.setSettings(update("{\"clientSecret\":\"n3w\"}"));
    verify(administration).saveSettings(any(), eq("n3w"));
  }

  @Test
  void aRequestDoesNotRevealItsSecretWhenLogged() throws Exception {
    assertThat(update("{\"clientSecret\":\"n3w\"}").toString()).doesNotContain("n3w");
  }

  @Test
  void problemsAreReportedAtTheirField() throws Exception {
    doThrow(new InvalidSettingException("nexus.oidc.redirect-uri", "must use https", false)).when(administration)
        .saveSettings(any(), any());

    assertThatExceptionOfType(ValidationErrorsException.class)
        .isThrownBy(() -> resource.setSettings(update("{}")))
        .satisfies(e -> assertThat(e.getValidationErrors()).singleElement().satisfies(error -> {
          assertThat(error.getId()).isEqualTo("redirectUri");
          assertThat(error.getMessage()).isEqualTo("Must use https");
        }));
    assertThatExceptionOfType(ValidationErrorsException.class).isThrownBy(() -> resource.setSettings(null));
  }

  @Test
  void unknownUsersAreNotFound() throws Exception {
    when(administration.user("nobody")).thenReturn(Optional.empty());
    doThrow(new UserNotFoundException("nobody")).when(administration).setEnabled(eq("nobody"), anyBoolean());

    assertThatExceptionOfType(WebApplicationMessageException.class).isThrownBy(() -> resource.getUser("nobody"))
        .satisfies(e -> assertThat(e.getResponse().getStatus()).isEqualTo(404));
    assertThatExceptionOfType(WebApplicationMessageException.class)
        .isThrownBy(() -> resource.setStatus("nobody", new UserStatusUpdate(false)))
        .satisfies(e -> assertThat(e.getResponse().getStatus()).isEqualTo(404));
  }

  @Test
  void pageSizesAreLimited() {
    resource.getUsers(null, null, null, null, -1, 100_000);

    verify(administration).users(null, null, null, null, 1, 100);
  }

  @Test
  void testingSettingsNeverUsesTheStoredSecret() throws Exception {
    resource.testSettings(update("""
        {"issuer":"https://other.example.com","clientId":"nexus",
        "redirectUri":"https://nexus.example.com/oidc/callback"}"""));

    ArgumentCaptor<OidcConfiguration> candidate = ArgumentCaptor.forClass(OidcConfiguration.class);
    verify(diagnostics).test(candidate.capture());
    assertThat(candidate.getValue().issuer()).isEqualTo("https://other.example.com");
    assertThat(candidate.getValue().clientSecret()).isNotEqualTo("secret");
  }

  private SettingsUpdate update(final String text) throws Exception {
    return json.readValue(text, SettingsUpdate.class);
  }
}
