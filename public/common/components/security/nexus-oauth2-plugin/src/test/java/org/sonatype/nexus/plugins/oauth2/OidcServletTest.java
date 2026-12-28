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

import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.httpclient.HttpClientManager;
import org.sonatype.nexus.httpclient.HttpClientPlan;
import org.sonatype.nexus.plugins.oauth2.OidcLoginException.Reason;
import org.sonatype.nexus.security.authc.LoginEvent;
import org.sonatype.nexus.security.realm.RealmManager;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.shiro.authc.AuthenticationException;
import org.apache.shiro.authc.AuthenticationToken;
import org.apache.shiro.session.Session;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.util.ThreadContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OidcServletTest
{
  private final OidcAccounts accounts = mock(OidcAccounts.class);

  private final RealmManager realmManager = mock(RealmManager.class);

  private final EventManager eventManager = mock(EventManager.class);

  private final OidcDiagnostics diagnostics = mock(OidcDiagnostics.class);

  private final OidcAudit audit = mock(OidcAudit.class);

  private final Subject subject = mock(Subject.class);

  private StubIdentityProvider provider;

  private Map<String, String> configuration;

  private OidcServlet servlet;

  @BeforeEach
  void setUp() throws Exception {
    provider = new StubIdentityProvider();
    configuration = provider.configuration();
    servlet = newServlet();
    when(realmManager.isRealmEnabled(OidcRealm.NAME)).thenReturn(true);
    when(accounts.admit(any())).thenAnswer(call -> call.<OidcIdentity>getArgument(0).username());
    ThreadContext.bind(subject);
  }

  @AfterEach
  void tearDown() throws Exception {
    ThreadContext.unbindSubject();
    provider.close();
  }

  @Test
  void loginRedirectsToTheProviderAndBindsTheBrowser() throws Exception {
    Exchange login = get("/login", Map.of(), null);

    assertThat(login.location()).startsWith(provider.issuer() + "/authorize?");
    Cookie cookie = login.cookie();
    assertThat(cookie.isHttpOnly()).isTrue();
    assertThat(cookie.getAttribute("SameSite")).isEqualTo("Lax");
    assertThat(cookie.getMaxAge()).isEqualTo(300);
    // the browser learns nothing but an opaque handle
    assertThat(login.location()).doesNotContain(cookie.getValue());
  }

  @Test
  void theCookieIsHostBoundAndSecureWhenNexusIsServedOverHttps() throws Exception {
    configuration.put("nexus.oidc.redirect-uri", "https://nexus.example.com/oidc/callback");
    servlet = newServlet();

    Cookie cookie = get("/login", Map.of(), null).cookie();

    assertThat(cookie.getName()).startsWith("__Host-");
    assertThat(cookie.getSecure()).isTrue();
    assertThat(cookie.getPath()).isEqualTo("/");
    assertThat(cookie.getDomain()).isNull();
  }

  @Test
  void callbackLogsInAndReturnsToTheUi() throws Exception {
    Exchange login = get("/login", Map.of("hash", List.of(base64("#browse/browse:maven"))), null);
    Exchange callback = get("/callback", provider.signIn(URI.create(login.location())), login.cookie());

    assertThat(callback.location()).isEqualTo("http://localhost:8081/#browse/browse:maven");
    ArgumentCaptor<AuthenticationToken> token = ArgumentCaptor.forClass(AuthenticationToken.class);
    verify(subject).login(token.capture());
    assertThat(token.getValue()).isInstanceOf(OidcAuthenticationToken.class);
    assertThat(token.getValue().getPrincipal()).isEqualTo("jdoe");
    verify(eventManager).post(any(LoginEvent.class));
    assertThat(callback.cookie().getMaxAge()).isZero();
  }

  @Test
  void loginsAreRecordedForTheAdministrator() throws Exception {
    signIn();
    verify(diagnostics).succeeded("jdoe");
    verify(audit).user("login", "jdoe", Map.of());

    OidcIdentityData account = new OidcIdentityData();
    account.setUserId("jdoe");
    when(accounts.find(provider.issuer(), "subject-1")).thenReturn(Optional.of(account));
    doThrow(new OidcLoginException(Reason.ACCOUNT_DISABLED, "disabled")).when(accounts).admit(any());
    signIn();

    verify(audit).user("login refused", "jdoe", Map.of("reason", Reason.ACCOUNT_DISABLED));
    verify(diagnostics).failed(anyString(), eq(Reason.ACCOUNT_DISABLED), eq("disabled"));
  }

  @Test
  void discardsAnyEarlierSessionBeforeLoggingIn() throws Exception {
    when(subject.getSession(false)).thenReturn(mock(Session.class));

    signIn();

    InOrder order = inOrder(subject);
    order.verify(subject).logout();
    order.verify(subject).login(any());
  }

  @Test
  void refusesACallbackFromABrowserThatDidNotStartTheLogin() throws Exception {
    Exchange login = get("/login", Map.of(), null);
    Map<String, List<String>> parameters = provider.signIn(URI.create(login.location()));

    assertRefused(get("/callback", parameters, null), 400);
  }

  @Test
  void refusesACallbackCarryingAnotherLoginsState() throws Exception {
    Exchange attacker = get("/login", Map.of(), null);
    Exchange victim = get("/login", Map.of(), null);

    assertRefused(get("/callback", provider.signIn(URI.create(attacker.location())), victim.cookie()), 400);
  }

  @Test
  void theCookieWorksOnlyOnce() throws Exception {
    Exchange login = get("/login", Map.of(), null);
    get("/callback", provider.signIn(URI.create(login.location())), login.cookie());
    verify(subject, times(1)).login(any());

    Exchange replay = get("/callback", provider.signIn(URI.create(login.location())), login.cookie());

    assertThat(replay.status).isEqualTo(400);
    verify(subject, times(1)).login(any());
  }

  @Test
  void aRefusedAccountIsNotLoggedInAndLearnsNoDetails() throws Exception {
    doThrow(new OidcLoginException(Reason.USERNAME_COLLISION, "secret detail")).when(accounts).admit(any());

    Exchange callback = signIn();

    assertRefused(callback, 403);
    assertThat(callback.body.toString()).doesNotContain("secret detail", "COLLISION").contains("Reference");
    verify(subject, never()).logout();
  }

  @Test
  void anInvalidTokenIsRefused() throws Exception {
    provider.claims = claims -> claims.audience("other");

    assertRefused(signIn(), 401);
  }

  @Test
  void aRealmRefusalIsReportedAsFailure() throws Exception {
    doThrow(new AuthenticationException()).when(subject).login(any());

    Exchange callback = signIn();

    assertThat(callback.status).isEqualTo(403);
    verify(eventManager, never()).post(any(LoginEvent.class));
  }

  @Test
  void anUnexpectedErrorIsRefusedWithoutQuotingIt() throws Exception {
    doThrow(new IllegalStateException("s3cr3t")).when(accounts).admit(any());

    try (LogCapture log = new LogCapture()) {
      Exchange callback = signIn();

      assertRefused(callback, 500);
      assertThat(callback.body.toString()).contains("Reference").doesNotContain("s3cr3t");
      assertThat(log.text()).contains("IllegalStateException").doesNotContain("s3cr3t");
    }
  }

  @Test
  void nothingSecretIsLoggedEvenWhenEverythingIsTraced() throws Exception {
    provider.claims = claims -> claims.subject("s3cr3t-subject");
    List<String> tokens = new ArrayList<>();
    provider.rawToken = token -> {
      tokens.add(token);
      return token;
    };

    try (LogCapture log = new LogCapture()) {
      // one login that works and one that fails on each side
      signIn();
      provider.claims = claims -> claims.subject("s3cr3t-subject").audience("other");
      signIn();
      Exchange login = get("/login", Map.of(), null);
      Map<String, List<String>> badCode = provider.signIn(URI.create(login.location()));
      badCode.put("code", List.of("s3cr3t-code"));
      Exchange refused = get("/callback", badCode, login.cookie());

      assertThat(refused.status).isEqualTo(401);
      assertThat(tokens).hasSize(2);
      String text = log.text();
      // proves that the client library was being traced at all
      assertThat(text).contains("/token");
      String basic = base64(StubIdentityProvider.CLIENT_ID + ":" + StubIdentityProvider.CLIENT_SECRET);
      for (String secret : List.of(StubIdentityProvider.CLIENT_SECRET, basic, "s3cr3t", "code-1", "code-2", "eyJ",
          "code_verifier", "access_token", "id_token", "jdoe@example.com", login.cookie().getValue())) {
        assertThat(text.contains(secret)).as(secret).isFalse();
      }
    }
  }

  @Test
  void isUnavailableWhileTheRealmIsNotEnabled() throws Exception {
    when(realmManager.isRealmEnabled(OidcRealm.NAME)).thenReturn(false);

    assertRefused(get("/login", Map.of(), null), 503);
    assertRefused(get("/callback", Map.of(), null), 503);
  }

  @Test
  void changedSettingsApplyToTheNextLoginAndVoidPendingOnes() throws Exception {
    OidcSettings changing = mock(OidcSettings.class);
    when(changing.isEnabled()).thenReturn(true);
    Optional<OidcConfiguration> before = TestSettings.of(configuration::get).get();
    when(changing.get()).thenReturn(before);
    servlet = newServlet(changing);
    Exchange pending = get("/login", Map.of(), null);

    try (StubIdentityProvider another = new StubIdentityProvider()) {
      Map<String, String> changed = another.configuration();
      Optional<OidcConfiguration> after = TestSettings.of(changed::get).get();
      when(changing.get()).thenReturn(after);

      // the code of the former provider must not be sent to the new one
      assertRefused(get("/callback", provider.signIn(URI.create(pending.location())), pending.cookie()), 400);
      assertThat(get("/login", Map.of(), null).location()).startsWith(another.issuer() + "/authorize?");
    }
  }

  @Test
  void doesNotExistWhileSwitchedOff() throws Exception {
    servlet = newServlet(mock(OidcSettings.class));

    assertRefused(get("/login", Map.of(), null), 404);
    assertRefused(get("/callback", Map.of(), null), 404);
  }

  @Test
  void isUnavailableWithInvalidSettings() throws Exception {
    configuration.remove("nexus.oidc.issuer");
    servlet = newServlet();

    assertRefused(get("/login", Map.of(), null), 503);
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "https://attacker.example.com/", "//attacker.example.com", "/\\attacker", "#a\r\nSet-Cookie: x=y", "#<script>",
      "@attacker.example.com", ".attacker.example.com"})
  void onlyReturnsToLocationsInsideTheUi(final String target) throws Exception {
    Exchange login = get("/login", Map.of("hash", List.of(base64(target))), null);
    Exchange callback = get("/callback", provider.signIn(URI.create(login.location())), login.cookie());

    assertThat(callback.location()).isEqualTo("http://localhost:8081/");
  }

  @Test
  void toleratesAHashThatIsNotBase64() throws Exception {
    assertThat(get("/login", Map.of("hash", List.of("%%%")), null).location()).startsWith(provider.issuer());
  }

  @Test
  void responsesAreNeitherCachedNorLeakedThroughReferrer() throws Exception {
    Exchange login = get("/login", Map.of(), null);

    verify(login.response).setHeader("Cache-Control", "no-store");
    verify(login.response).setHeader("Referrer-Policy", "no-referrer");
  }

  @Test
  void aCancelledLoginSaysSoAndOffersAnother() throws Exception {
    Exchange login = get("/login", Map.of(), null);
    Map<String, List<String>> callback = new java.util.HashMap<>(provider.signIn(URI.create(login.location())));
    callback.remove("code");
    callback.put("error", List.of("access_denied"));

    Exchange answer = get("/callback", callback, login.cookie());

    verify(answer.response).setStatus(401);
    assertThat(answer.body.toString()).contains("cancelled", "href=\"login\"");
    verify(subject, never()).login(any());
  }

  @Test
  void anExpiredLoginSaysSo() throws Exception {
    Exchange answer = get("/callback", Map.of("code", List.of("c"), "state", List.of("s")), null);

    assertThat(answer.body.toString()).contains("The login expired", "href=\"login\"");
  }

  @Test
  void everyLackOfAccessLooksTheSame() throws Exception {
    java.util.Set<String> pages = new java.util.HashSet<>();
    for (Reason reason : List.of(Reason.ACCOUNT_DISABLED, Reason.NOT_AUTHORIZED, Reason.USERNAME_COLLISION,
        Reason.INVALID_USERNAME)) {
      doThrow(new OidcLoginException(reason, "detail")).when(accounts).admit(any());
      Exchange login = get("/login", Map.of(), null);
      Exchange answer = get("/callback", provider.signIn(URI.create(login.location())), login.cookie());
      pages.add(answer.body.toString().replaceAll("[0-9a-f-]{36}", "reference"));
    }

    assertThat(pages).singleElement().asString().contains("administrator").doesNotContain("detail", "disabled");
  }

  @Test
  void logoutEndsTheSessionAtTheProviderToo() throws Exception {
    configuration.put("nexus.oidc.provider-logout", "true");
    provider.metadata = withLogoutAt(provider.issuer() + "/logout");
    servlet = newServlet();

    String location = get("/logout", Map.of("post_logout_redirect_uri", List.of("https://evil.example.com")), null)
        .location();

    assertThat(location).startsWith(provider.issuer() + "/logout?")
        .contains("client_id=nexus", "post_logout_redirect_uri=http%3A%2F%2Flocalhost%3A8081%2F")
        .doesNotContain("evil", "id_token_hint");
  }

  @Test
  void logoutStaysInNexusUnlessTheProviderCanAndShouldTakePart() throws Exception {
    provider.metadata = withLogoutAt(provider.issuer() + "/logout");
    assertThat(get("/logout", Map.of(), null).location()).isEqualTo("http://localhost:8081/");

    configuration.put("nexus.oidc.provider-logout", "true");
    for (String endpoint : new String[]{null, "http://idp.example.com/logout"}) {
      provider.metadata = endpoint == null ? json -> json : withLogoutAt(endpoint);
      servlet = newServlet();
      assertThat(get("/logout", Map.of(), null).location()).isEqualTo("http://localhost:8081/");
    }

    provider.close();
    servlet = newServlet();
    assertThat(get("/logout", Map.of(), null).location()).isEqualTo("http://localhost:8081/");
  }

  private static java.util.function.UnaryOperator<String> withLogoutAt(final String endpoint) {
    return json -> json.replaceFirst("\\{", "{\"end_session_endpoint\":\"" + endpoint + "\",");
  }

  @Test
  void theUiLearnsWhatItNeedsForThisUser() {
    configuration.put("nexus.oidc.provider-name", "Example ID");
    OidcStateContributor state = new OidcStateContributor(TestSettings.of(configuration::get), realmManager);
    assertThat(state.getState()).containsEntry("ssoAdministration", true)
        .containsEntry("ssoProviderName", "Example ID")
        .containsEntry("ssoProviderLogout", false)
        .containsEntry("ssoDownloadToken", false);

    when(subject.getPrincipals())
        .thenReturn(new org.apache.shiro.subject.SimplePrincipalCollection("jdoe", OidcRealm.NAME));
    assertThat(state.getState()).containsEntry("ssoDownloadToken", true);
    configuration.put("nexus.oidc.token-lifetime-days", "0");
    assertThat(new OidcStateContributor(TestSettings.of(configuration::get), realmManager).getState())
        .containsEntry("ssoDownloadToken", false);
  }

  @Test
  void unknownPathsAreNotFound() throws Exception {
    assertThat(get("/other", Map.of(), null).status).isEqualTo(404);
  }

  @Test
  void theLoginButtonAppearsOnlyWhenLoginCanWork() {
    OidcStateContributor state = new OidcStateContributor(TestSettings.of(configuration::get), realmManager);
    assertThat(state.getState()).containsEntry("oauth2Enabled", true);

    when(realmManager.isRealmEnabled(OidcRealm.NAME)).thenReturn(false);
    assertThat(state.getState()).containsEntry("oauth2Enabled", false);

    when(realmManager.isRealmEnabled(OidcRealm.NAME)).thenReturn(true);
    assertThat(new OidcStateContributor(TestSettings.of(name -> null), realmManager).getState())
        .containsEntry("oauth2Enabled", false);
  }

  private OidcServlet newServlet() {
    return newServlet(TestSettings.of(configuration::get));
  }

  private OidcServlet newServlet(final OidcSettings settings) {
    HttpClientManager httpClientManager = mock(HttpClientManager.class);
    // as Nexus does it: apply the customizer to a plan, then build the client
    when(httpClientManager.create(any())).thenAnswer(call -> {
      HttpClientPlan plan = new HttpClientPlan();
      call.<HttpClientPlan.Customizer>getArgument(0).customize(plan);
      return plan.getClient().setDefaultRequestConfig(plan.getRequest().build()).build();
    });
    return new OidcServlet(settings, new OidcClientFactory(httpClientManager), accounts, realmManager, eventManager,
        diagnostics, audit);
  }

  private Exchange signIn() throws Exception {
    Exchange login = get("/login", Map.of(), null);
    return get("/callback", provider.signIn(URI.create(login.location())), login.cookie());
  }

  private void assertRefused(final Exchange exchange, final int status) throws Exception {
    assertThat(exchange.status).isEqualTo(status);
    verify(exchange.response, never()).sendRedirect(anyString());
    verify(subject, never()).login(any());
  }

  private static String base64(final String value) {
    return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
  }

  private Exchange get(final String path, final Map<String, List<String>> parameters, final Cookie cookie)
      throws Exception
  {
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getPathInfo()).thenReturn(path);
    Map<String, String[]> all = new HashMap<>();
    parameters.forEach((name, values) -> all.put(name, values.toArray(String[]::new)));
    when(request.getParameterMap()).thenReturn(all);
    when(request.getCookies()).thenReturn(cookie == null ? null : new Cookie[]{cookie});

    Exchange exchange = new Exchange();
    servlet.doGet(request, exchange.response);
    return exchange;
  }

  /** Records what the servlet answered. */
  private static class Exchange
  {
    final HttpServletResponse response = mock(HttpServletResponse.class);

    final StringWriter body = new StringWriter();

    int status;

    Exchange() throws Exception {
      when(response.getWriter()).thenReturn(new PrintWriter(body, true));
      doAnswer(call -> status = call.getArgument(0)).when(response).setStatus(
          anyInt());
    }

    String location() throws Exception {
      ArgumentCaptor<String> location = ArgumentCaptor.forClass(String.class);
      verify(response).sendRedirect(location.capture());
      return location.getValue();
    }

    Cookie cookie() {
      ArgumentCaptor<Cookie> cookie = ArgumentCaptor.forClass(Cookie.class);
      verify(response).addCookie(cookie.capture());
      return cookie.getValue();
    }
  }
}
