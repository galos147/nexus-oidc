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

import java.io.File;
import java.io.IOException;
import java.net.CookieHandler;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Signs in to a real Nexus distribution through a real Keycloak. Start Keycloak with
 * {@code src/test/keycloak/docker-compose.yml}, build the distribution, then run with
 * {@code -Dtest=KeycloakLoginIT -Dnexus.oidc.it.jar=<path to nexus-repository-core jar>}.
 */
@EnabledIfSystemProperty(named = "nexus.oidc.it.jar", matches = ".+")
class KeycloakLoginIT
{
  private static final String NEXUS = "http://localhost:18081";

  private static final String ISSUER = "http://localhost:8180/realms/nexus";

  private static final String CLIENT_SECRET = "nexus-development-secret";

  private static final String USERS = "/service/rest/v1/security/users";

  private static final String BLOB_STORES = "/service/rest/v1/blobstores";

  private static final Pattern FORM_ACTION = Pattern.compile("<form[^>]*\\saction=\"([^\"]+)\"");

  @TempDir
  static Path directory;

  private static Process nexus;

  private static Path data;

  private static String adminPassword;

  @BeforeAll
  static void startNexus() throws Exception {
    assertThat(send(newBrowser(), HttpRequest.newBuilder(URI.create(ISSUER + "/.well-known/openid-configuration")))
        .statusCode()).as("Keycloak must be running").isEqualTo(200);

    data = Files.createDirectories(directory.resolve("data"));
    Path secret = Files.writeString(directory.resolve("client-secret"), CLIENT_SECRET);
    Files.writeString(Files.createDirectories(data.resolve("etc")).resolve("nexus.properties"), """
        application-port=18081
        application-host=127.0.0.1
        nexus.oidc.enabled=true
        nexus.oidc.issuer=%s
        nexus.oidc.client-id=nexus
        nexus.oidc.client-secret-file=%s
        nexus.oidc.redirect-uri=%s/oidc/callback
        nexus.oidc.group-role-mapping=nexus-admins=nx-admin;nexus-developers=oidc-developer
        """.formatted(ISSUER, secret.toString().replace('\\', '/'), NEXUS));

    Path jar = Path.of(System.getProperty("nexus.oidc.it.jar")).toAbsolutePath();
    nexus = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
        "-Xmx1500m", "-Dkaraf.data=" + data, "-jar", jar.toString())
            .directory(jar.getParent().getParent().toFile())
            .redirectErrorStream(true)
            .redirectOutput(directory.resolve("console.log").toFile())
            .start();
    awaitNexus();
    adminPassword = Files.readString(data.resolve("admin.password"));

    // the module is installed and configured, but stays inert until an administrator activates its realm
    assertThat(browse(newBrowser(), NEXUS + "/oidc/login").statusCode()).isEqualTo(503);
    assertThat(asAdmin("GET", "/service/rest/v1/security/realms/available", "").body()).contains("OAuth2Realm");
    assertThat(asAdmin("PUT", "/service/rest/v1/security/realms/active",
        "[\"NexusAuthenticatingRealm\",\"OAuth2Realm\"]").statusCode()).isEqualTo(204);
    assertThat(asAdmin("POST", "/service/rest/v1/security/roles", """
        {"id":"oidc-developer","name":"Developer","description":"","privileges":["nx-blobstores-read"],"roles":[]}""")
            .statusCode()).isEqualTo(200);
  }

  @AfterAll
  static void stopNexus() throws Exception {
    if (nexus != null) {
      nexus.destroy();
      if (!nexus.waitFor(60, TimeUnit.SECONDS)) {
        nexus.destroyForcibly().waitFor();
      }
    }
  }

  @Test
  void anAdministratorSignsInAndLandsInTheUi() throws Exception {
    HttpClient browser = newBrowser();
    String target = Base64.getEncoder().encodeToString("#browse/browse".getBytes(UTF_8));

    HttpResponse<String> callback = signIn(browser, "alice", "/oidc/login?hash=" + encode(target));

    assertThat(callback.statusCode()).isEqualTo(302);
    assertThat(callback.headers().firstValue("Location")).contains(NEXUS + "/#browse/browse");
    assertThat(browse(browser, NEXUS + "/").statusCode()).isEqualTo(200);
    HttpResponse<String> users = browse(browser, NEXUS + USERS + "?source=OAuth2");
    assertThat(users.statusCode()).isEqualTo(200);
    assertThat(users.body()).contains("\"alice\"", "alice@example.com", "nx-admin");
  }

  @Test
  void aDeveloperGetsTheMappedRoleAndNothingMore() throws Exception {
    HttpClient browser = newBrowser();

    assertThat(signIn(browser, "bob", "/oidc/login").statusCode()).isEqualTo(302);

    assertThat(browse(browser, NEXUS + BLOB_STORES).statusCode()).isEqualTo(200);
    assertThat(browse(browser, NEXUS + USERS).statusCode()).isEqualTo(403);
  }

  @Test
  void aUserWithoutAMappedGroupIsRefused() throws Exception {
    HttpClient browser = newBrowser();

    assertThat(signIn(browser, "carol", "/oidc/login").statusCode()).isEqualTo(403);

    assertThat(sessionId(browser)).isNull();
    assertThat(asAdmin("GET", USERS + "?source=OAuth2", "").body()).doesNotContain("carol");
  }

  @Test
  void aKeycloakUserNamedAdminCannotBecomeTheLocalAdmin() throws Exception {
    HttpClient browser = newBrowser();

    assertThat(signIn(browser, "admin", "/oidc/login").statusCode()).isEqualTo(403);

    assertThat(sessionId(browser)).isNull();
    assertThat(browse(browser, NEXUS + USERS).statusCode()).isNotEqualTo(200);
  }

  @Test
  void aCallbackMovedToAnotherBrowserIsRefused() throws Exception {
    HttpClient attacker = newBrowser();
    HttpClient victim = newBrowser();
    String callback = authenticate(attacker, "alice", "/oidc/login");

    assertThat(browse(victim, callback).statusCode()).isEqualTo(400);
    assertThat(sessionId(victim)).isNull();
  }

  @Test
  void aCallbackCannotBeReplayed() throws Exception {
    HttpClient browser = newBrowser();
    String callback = authenticate(browser, "bob", "/oidc/login");

    assertThat(browse(browser, callback).statusCode()).isEqualTo(302);
    assertThat(browse(browser, callback).statusCode()).isEqualTo(400);
  }

  @Test
  void anEarlierSessionIsDiscardedNotPromoted() throws Exception {
    HttpClient browser = newBrowser();
    assertThat(localLogin(browser, "admin", adminPassword)).isEqualTo(204);
    String before = sessionId(browser);

    assertThat(signIn(browser, "bob", "/oidc/login").statusCode()).isEqualTo(302);

    assertThat(sessionId(browser)).isNotNull().isNotEqualTo(before);
    // bob's rights now, not the administrator's
    assertThat(browse(browser, NEXUS + USERS).statusCode()).isEqualTo(403);
    HttpResponse<String> old = send(HttpClient.newHttpClient(),
        HttpRequest.newBuilder(URI.create(NEXUS + USERS)).header("Cookie", "NXSESSIONID=" + before));
    assertThat(old.statusCode()).isNotEqualTo(200);
  }

  @Test
  void logoutEndsTheNexusSession() throws Exception {
    HttpClient browser = newBrowser();
    signIn(browser, "bob", "/oidc/login");
    HttpRequest.Builder logout = HttpRequest.newBuilder(URI.create(NEXUS + "/service/rapture/session"))
        .DELETE()
        .header("NX-ANTI-CSRF-TOKEN", "it")
        .header("Cookie", "NX-ANTI-CSRF-TOKEN=it; NXSESSIONID=" + sessionId(browser));

    assertThat(send(HttpClient.newHttpClient(), logout).statusCode()).isEqualTo(204);

    assertThat(browse(browser, NEXUS + BLOB_STORES).statusCode()).isNotEqualTo(200);
  }

  @Test
  void localLoginKeepsWorkingAlongside() throws Exception {
    assertThat(localLogin(newBrowser(), "admin", adminPassword)).isEqualTo(204);
    assertThat(localLogin(newBrowser(), "admin", "wrong")).isEqualTo(403);
    // OIDC users have no password
    assertThat(localLogin(newBrowser(), "alice", "alice-password")).isEqualTo(403);
  }

  @Test
  void theClientSecretAppearsInNoLog() throws Exception {
    signIn(newBrowser(), "bob", "/oidc/login");

    try (var files = Files.walk(data.resolve("log"))) {
      for (Path log : files.filter(Files::isRegularFile).toList()) {
        assertThat(new String(Files.readAllBytes(log), StandardCharsets.ISO_8859_1)).as(log.toString())
            .doesNotContain(CLIENT_SECRET);
      }
    }
  }

  /** Runs the whole login and returns the answer of the Nexus callback. */
  private static HttpResponse<String> signIn(final HttpClient browser, final String user, final String loginPath)
      throws Exception
  {
    return browse(browser, authenticate(browser, user, loginPath));
  }

  /** Signs in at Keycloak and returns the callback address it sends the browser to. */
  private static String authenticate(final HttpClient browser, final String user, final String loginPath)
      throws Exception
  {
    HttpResponse<String> login = browse(browser, NEXUS + loginPath);
    assertThat(login.statusCode()).isEqualTo(302);
    HttpResponse<String> form = browse(browser, login.headers().firstValue("Location").orElseThrow());
    Matcher action = FORM_ACTION.matcher(form.body());
    assertThat(action.find()).as("Keycloak login form, status " + form.statusCode()).isTrue();

    HttpResponse<String> answer = send(browser,
        HttpRequest.newBuilder(URI.create(action.group(1).replace("&amp;", "&")))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(BodyPublishers.ofString("username=" + user + "&password=" + user + "-password")));
    assertThat(answer.statusCode()).as("Keycloak accepts " + user).isEqualTo(302);
    String callback = answer.headers().firstValue("Location").orElseThrow();
    assertThat(callback).startsWith(NEXUS + "/oidc/callback?");
    return callback;
  }

  private static int localLogin(final HttpClient browser, final String user, final String password) throws Exception {
    return send(browser, HttpRequest.newBuilder(URI.create(NEXUS + "/service/rapture/session"))
        .header("Content-Type", "application/x-www-form-urlencoded")
        .POST(BodyPublishers.ofString("username=" + encode(base64(user)) + "&password=" + encode(base64(password)))))
            .statusCode();
  }

  private static HttpResponse<String> asAdmin(final String method, final String path, final String json)
      throws Exception
  {
    return send(HttpClient.newHttpClient(), HttpRequest.newBuilder(URI.create(NEXUS + path))
        .header("Authorization", "Basic " + base64("admin:" + adminPassword))
        .header("Content-Type", "application/json")
        .method(method, BodyPublishers.ofString(json)));
  }

  private static HttpClient newBrowser() {
    return HttpClient.newBuilder()
        .cookieHandler(new BrowserCookies())
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();
  }

  private static String sessionId(final HttpClient browser) {
    return ((BrowserCookies) browser.cookieHandler().orElseThrow()).of(URI.create(NEXUS)).get("NXSESSIONID");
  }

  /**
   * Cookies as a browser handles them on localhost, a trustworthy origin where Secure cookies also travel over http.
   * The JDK's own cookie manager withholds those, which breaks the Keycloak login form.
   */
  private static class BrowserCookies
      extends CookieHandler
  {
    private final Map<Integer, Map<String, String>> cookiesByPort = new ConcurrentHashMap<>();

    Map<String, String> of(final URI uri) {
      return cookiesByPort.computeIfAbsent(uri.getPort(), port -> new ConcurrentHashMap<>());
    }

    @Override
    public Map<String, List<String>> get(final URI uri, final Map<String, List<String>> headers) {
      return of(uri).isEmpty() ? Map.of() : Map.of("Cookie", List.of(of(uri).entrySet()
          .stream()
          .map(cookie -> cookie.getKey() + "=" + cookie.getValue())
          .collect(Collectors.joining("; "))));
    }

    @Override
    public void put(final URI uri, final Map<String, List<String>> headers) {
      headers.forEach((header, values) -> {
        if ("Set-Cookie".equalsIgnoreCase(header)) {
          values.forEach(value -> store(of(uri), value));
        }
      });
    }

    private static void store(final Map<String, String> cookies, final String header) {
      String[] cookie = header.split(";", 2)[0].split("=", 2);
      if (header.toLowerCase(Locale.ROOT).matches(".*;\\s*max-age=0\\b.*")) {
        cookies.remove(cookie[0]);
      }
      else {
        cookies.put(cookie[0], cookie[1]);
      }
    }
  }

  private static HttpResponse<String> browse(final HttpClient browser, final String uri) throws Exception {
    return send(browser, HttpRequest.newBuilder(URI.create(uri)));
  }

  private static HttpResponse<String> send(final HttpClient client, final HttpRequest.Builder request)
      throws Exception
  {
    return client.send(request.timeout(Duration.ofSeconds(30)).build(), BodyHandlers.ofString());
  }

  private static void awaitNexus() throws Exception {
    long deadline = System.nanoTime() + Duration.ofMinutes(4).toNanos();
    while (System.nanoTime() < deadline) {
      assertThat(nexus.isAlive()).as("Nexus process, see " + new File(directory.toFile(), "console.log")).isTrue();
      try {
        if (browse(newBrowser(), NEXUS + "/service/rest/v1/status").statusCode() == 200) {
          return;
        }
      }
      catch (IOException e) { // NOSONAR not listening yet
      }
      Thread.sleep(1000);
    }
    throw new IllegalStateException("Nexus did not start in time");
  }

  private static String base64(final String value) {
    return Base64.getEncoder().encodeToString(value.getBytes(UTF_8));
  }

  private static String encode(final String value) {
    return URLEncoder.encode(value, UTF_8);
  }
}
