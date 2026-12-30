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

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.Set;

import org.sonatype.nexus.common.time.Time;
import org.sonatype.nexus.rest.WebApplicationMessageException;
import org.sonatype.nexus.security.authc.apikey.ApiKey;
import org.sonatype.nexus.security.authc.apikey.ApiKeyService;
import org.sonatype.nexus.security.authz.PrincipalPermissionsCacheFactory;

import jakarta.servlet.http.HttpServletRequest;
import org.apache.shiro.authc.AuthenticationException;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.session.Session;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.util.ThreadContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OidcTokensTest
{
  private final ApiKeyService apiKeys = mock(ApiKeyService.class);

  private final OidcIdentityStore store = mock(OidcIdentityStore.class);

  private final OidcSettings settings = TestSettings.mapping("devs=dev");

  private final OidcRoles roles = TestSettings.roles(settings);

  private final OidcTokens tokens = new OidcTokens(() -> apiKeys, settings, roles, store);

  private final HttpServletRequest request = mock(HttpServletRequest.class);

  private final Subject subject = mock(Subject.class);

  private final OidcIdentityData account = new OidcIdentityData();

  private final char[] token = tokens.makeApiKey();

  private OffsetDateTime created = OffsetDateTime.now().minusDays(1);

  private OidcRealm realm;

  @BeforeEach
  void setUp() {
    account.setUserId("jdoe");
    account.setIssuer("https://idp.example.com");
    account.setGroupNames(Set.of("devs"));
    account.setCreated(OffsetDateTime.now().minusDays(100));
    when(store.read(anyString())).thenReturn(Optional.empty());
    when(store.read("jdoe")).thenReturn(Optional.of(account));
    ApiKey key = mock(ApiKey.class);
    when(key.getPrimaryPrincipal()).thenReturn("jdoe");
    when(key.getCreated()).thenAnswer(call -> created);
    when(apiKeys.getApiKeyByToken(any(), any())).thenReturn(Optional.empty());
    when(apiKeys.getApiKeyByToken("OidcToken", token)).thenReturn(Optional.of(key));
    when(apiKeys.getApiKey(eq("OidcToken"), any())).thenReturn(Optional.of(key));
    when(apiKeys.createApiKey(eq("OidcToken"), any())).thenReturn(token);

    realm = new OidcRealm(roles, store, tokens, () -> request,
        new PrincipalPermissionsCacheFactory(true, 10, () -> Time.minutes(2), false, 1));
    when(request.getServletPath()).thenReturn("/repository");
    when(subject.isAuthenticated()).thenReturn(true);
    when(subject.getPrincipals()).thenReturn(new SimplePrincipalCollection("jdoe", OidcRealm.NAME));
    ThreadContext.bind(subject);
  }

  @AfterEach
  void tearDown() {
    ThreadContext.unbindSubject();
  }

  @Test
  void tokensAreLongRandomAndRecognisable() {
    assertThat(tokens.makeApiKey()).hasSize(70).startsWith("nxsso_".toCharArray()).isNotEqualTo(tokens.makeApiKey());
    assertThat(OidcTokens.isToken(tokens.makeApiKey())).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"/repository", "/v2"})
  void aTokenSignsItsOwnerInForDownloads(final String servletPath) {
    when(request.getServletPath()).thenReturn(servletPath);

    PrincipalCollection principals = signIn("JDoe", token).getPrincipals();

    assertThat(principals.getPrimaryPrincipal()).isEqualTo("jdoe");
    assertThat(principals.getRealmNames()).containsExactly("OAuth2Realm");
  }

  @ParameterizedTest
  @ValueSource(strings = {"/service/rest", "/service/rapture/session", "/service/extdirect", "/content/groups", ""})
  void aTokenWorksNowhereElse(final String servletPath) {
    when(request.getServletPath()).thenReturn(servletPath);

    assertRefused("jdoe", token);
  }

  @Test
  void aTokenNeverTurnsIntoASession() {
    when(subject.getSession(false)).thenReturn(mock(Session.class));

    assertRefused("jdoe", token);
  }

  @Test
  void aTokenIsRefusedForAnotherNameOrWhenChanged() {
    assertRefused("admin", token);
    char[] changed = token.clone();
    changed[69] = changed[69] == 'A' ? 'B' : 'A';
    assertRefused("jdoe", changed);
  }

  @Test
  void ordinaryPasswordsAreLeftToTheLocalRealm() {
    assertThat(realm.supports(new UsernamePasswordToken("jdoe", "password"))).isFalse();
    assertThat(realm.supports(new UsernamePasswordToken("jdoe", "nxsso_short"))).isFalse();
    assertThat(realm.supports(new UsernamePasswordToken("jdoe", (char[]) null))).isFalse();
    assertThat(realm.supports(new UsernamePasswordToken("jdoe", token))).isTrue();
  }

  @Test
  void aTokenStopsWithItsAccount() {
    account.setEnabled(false);
    assertRefused("jdoe", token);

    account.setEnabled(true);
    account.setGroupNames(Set.of("unmapped"));
    assertRefused("jdoe", token);

    when(store.read("jdoe")).thenReturn(Optional.empty());
    assertRefused("jdoe", token);
  }

  @Test
  void aTokenExpires() {
    created = OffsetDateTime.now().minusDays(29);
    assertThat(tokens.find("jdoe").orElseThrow().expires()).isEqualTo(created.plusDays(30));
    signIn("jdoe", token);

    created = OffsetDateTime.now().minusDays(31);
    assertRefused("jdoe", token);
    assertThat(tokens.find("jdoe")).isEmpty();
  }

  @Test
  void aTokenOfAnEarlierUserOfThisNameIsWorthless() {
    account.setCreated(OffsetDateTime.now().minusHours(1));

    assertRefused("jdoe", token);
  }

  @Test
  void aNewTokenReplacesTheOldOne() {
    assertThat(tokens.create("jdoe")).contains(token);
    verify(apiKeys).deleteApiKey("OidcToken", new SimplePrincipalCollection("jdoe", OidcRealm.NAME));
  }

  @Test
  void onlyThoseWithAccessGetAToken() {
    account.setEnabled(false);
    assertThat(tokens.create("jdoe")).isEmpty();
    assertThat(tokens.create("nobody")).isEmpty();
    verify(apiKeys, never()).createApiKey(any(), any());
  }

  @Test
  void usersManageTheirOwnTokenAndLocalUsersNone() {
    OidcAudit audit = mock(OidcAudit.class);
    SsoTokenResource resource = new SsoTokenResource(tokens, audit);

    assertThat(resource.get().username()).isEqualTo("jdoe");
    assertThat(resource.create().getHeaderString("Cache-Control")).isEqualTo("no-store");
    verify(audit).user(eq("token created"), eq("jdoe"), any());
    assertThat(new SsoTokenResource.NewToken("jdoe", new String(token), null).toString())
        .doesNotContain(new String(token));

    when(subject.getPrincipals()).thenReturn(new SimplePrincipalCollection("jdoe", "NexusAuthenticatingRealm"));
    assertThatExceptionOfType(WebApplicationMessageException.class).isThrownBy(resource::get)
        .satisfies(e -> assertThat(e.getResponse().getStatus()).isEqualTo(403));
    assertThatExceptionOfType(WebApplicationMessageException.class).isThrownBy(resource::create);
    assertThatExceptionOfType(WebApplicationMessageException.class).isThrownBy(resource::revoke);
  }

  private org.apache.shiro.authc.AuthenticationInfo signIn(final String username, final char[] password) {
    return realm.getAuthenticationInfo(new UsernamePasswordToken(username, password));
  }

  private void assertRefused(final String username, final char[] password) {
    assertThatExceptionOfType(AuthenticationException.class).isThrownBy(() -> signIn(username, password));
  }
}
