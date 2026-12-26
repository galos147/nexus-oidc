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

  private static final String KEYCLOAK_ADMIN = "http://localhost:8180/admin/realms/nexus";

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
        nexus.oidc.session-lifetime-minutes=1
        """.formatted(ISSUER, secret.toString().replace('\\', '/'), NEXUS));

    Path jar = Path.of(System.getProperty("nexus.oidc.it.jar")).toAbsolutePath();
    nexus = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
        "-Xmx1500m", "-Dkaraf.data=" + data,
        // Nexus locks a cache directory in there, which another local instance may hold
        "-Djava.io.tmpdir=" + Files.createDirectories(directory.resolve("tmp")), "-jar", jar.toString())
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
  void noLogRevealsLoginSecretsAtDefaultLevels() throws Exception {
    assertLogsRevealNothing();
  }

  @Test
  void noLogRevealsLoginSecretsEvenWhileDebugging() throws Exception {
    List<String> loggers = List.of("org.apache.http", "org.apache.http.wire", "org.apache.http.headers",
        "org.eclipse.jetty", "org.apache.shiro", "com.nimbusds", "org.sonatype.nexus.plugins.oauth2",
        "org.sonatype.nexus.httpclient", "org.sonatype.nexus.internal.httpclient");
    try {
      for (String logger : loggers) {
        setLogLevel(logger, "TRACE");
      }
      assertLogsRevealNothing();
    }
    finally {
      for (String logger : loggers) {
        setLogLevel(logger, "INFO");
      }
    }
  }

  @Test
  void theDefaultRoleReachesLocalUsersOnly() throws Exception {
    createRole("everyone", "nx-users-read");
    createLocalUser("lou", "oidc-developer");
    String capability = createDefaultRoleCapability("everyone");
    try {
      HttpClient local = newBrowser();
      assertThat(localLogin(local, "lou", "lou-password")).isEqualTo(204);
      assertThat(browse(local, NEXUS + USERS).statusCode()).as("local user has the default role").isEqualTo(200);

      HttpClient limited = newBrowser();
      signIn(limited, "bob", "/oidc/login");
      assertThat(browse(limited, NEXUS + BLOB_STORES).statusCode()).as("mapped role").isEqualTo(200);
      assertThat(browse(limited, NEXUS + USERS).statusCode()).as("no default role").isEqualTo(403);

      HttpClient administrator = newBrowser();
      signIn(administrator, "alice", "/oidc/login");
      assertThat(browse(administrator, NEXUS + USERS).statusCode()).as("mapped administrator").isEqualTo(200);

      assertThat(signIn(newBrowser(), "carol", "/oidc/login").statusCode()).as("no mapped group").isEqualTo(403);
    }
    finally {
      extDirect("capability_Capability", "remove", "\"" + capability + "\"");
    }
  }

  @Test
  void nexusRolesNamedLikeProviderGroupsGrantNothing() throws Exception {
    createRole("unrelated", "nx-all");
    createRole("nexus-developers", "nx-all");

    assertThat(signIn(newBrowser(), "carol", "/oidc/login").statusCode()).isEqualTo(403);
    HttpClient browser = newBrowser();
    signIn(browser, "bob", "/oidc/login");
    assertThat(browse(browser, NEXUS + USERS).statusCode()).isEqualTo(403);
  }

  @Test
  void aRefusedReturnEndsTheSessionsOfAUserWhoLostTheirGroups() throws Exception {
    KeycloakUser dave = new KeycloakUser("dave", "nexus-developers");
    try {
      HttpClient browser = newBrowser();
      assertThat(signIn(browser, "dave", "/oidc/login").statusCode()).isEqualTo(302);
      dave.leave("nexus-developers");
      // Keycloak does not tell Nexus: nothing changes until the user signs in again or the session reaches its limit
      assertThat(browse(browser, NEXUS + BLOB_STORES).statusCode()).isEqualTo(200);

      assertThat(signIn(newBrowser(), "dave", "/oidc/login").statusCode()).isEqualTo(403);

      assertThat(browse(browser, NEXUS + BLOB_STORES).statusCode()).isEqualTo(401);
    }
    finally {
      dave.delete();
    }
  }

  @Test
  void aSessionInConstantUseStillEndsAtItsLimitAfterTheUserIsDisabled() throws Exception {
    KeycloakUser erin = new KeycloakUser("erin", "nexus-developers");
    try {
      HttpClient browser = newBrowser();
      assertThat(signIn(browser, "erin", "/oidc/login").statusCode()).isEqualTo(302);
      long start = System.nanoTime();
      erin.disable();

      int status;
      do {
        Thread.sleep(2000);
        status = browse(browser, NEXUS + BLOB_STORES).statusCode();
      }
      while (status == 200 && System.nanoTime() - start < Duration.ofSeconds(110).toNanos());

      assertThat(status).isEqualTo(401);
      assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThan(Duration.ofSeconds(55));
    }
    finally {
      erin.delete();
    }
  }

  @Test
  void deletingTheNexusUserEndsTheirSessionsAtOnce() throws Exception {
    KeycloakUser frank = new KeycloakUser("frank", "nexus-developers");
    try {
      HttpClient browser = newBrowser();
      signIn(browser, "frank", "/oidc/login");
      frank.disable();

      assertThat(asAdmin("DELETE", USERS + "/frank?realm=OAuth2Realm", "").statusCode()).isEqualTo(204);

      assertThat(browse(browser, NEXUS + BLOB_STORES).statusCode()).isEqualTo(401);
    }
    finally {
      frank.delete();
    }
  }

  @Test
  void changedNameAndEmailNeverReachAnotherAccount() throws Exception {
    KeycloakUser grace = new KeycloakUser("grace", "nexus-developers");
    try {
      assertThat(signIn(newBrowser(), "grace", "/oidc/login").statusCode()).isEqualTo(302);
      // the address of the local administrator
      grace.update("{\"email\":\"admin@example.org\"}");

      HttpClient browser = newBrowser();
      assertThat(signIn(browser, "grace", "/oidc/login").statusCode()).isEqualTo(302);

      assertThat(browse(browser, NEXUS + USERS).statusCode()).isEqualTo(403);
      assertThat(asAdmin("GET", USERS + "?userId=admin&source=default", "").body()).contains("nx-admin")
          .doesNotContain("grace");
    }
    finally {
      grace.delete();
    }
  }

  /** Signs in, then searches every log for anything that would let a reader take part in that login. */
  private static void assertLogsRevealNothing() throws Exception {
    HttpClient browser = newBrowser();
    String callback = authenticate(browser, "bob", "/oidc/login");
    String code = parameter(callback, "code");
    String state = parameter(callback, "state");
    assertThat(browse(browser, callback).statusCode()).isEqualTo(302);
    // never reaches a pending login: the log line must be clean without any help from a successful one
    assertThat(browse(newBrowser(), callback).statusCode()).isEqualTo(400);
    // the same line for a request that is turned away before it reaches the servlet
    send(newBrowser(), HttpRequest.newBuilder(URI.create(callback)).header("Sec-Fetch-Site", "cross-site")
        .POST(BodyPublishers.noBody()));
    Thread.sleep(1000);

    String basic = base64("nexus:" + CLIENT_SECRET);
    try (var files = Files.walk(directory)) {
      for (Path log : files.filter(file -> file.toString().endsWith(".log")).toList()) {
        String text = new String(Files.readAllBytes(log), StandardCharsets.ISO_8859_1);
        // not assertThat(text).doesNotContain(...): a failure would print the whole log
        assertThat(text.contains(code)).as("authorization code in " + log).isFalse();
        assertThat(text.contains(state)).as("state in " + log).isFalse();
        assertThat(text.contains(CLIENT_SECRET) || text.contains(basic)).as("client secret in " + log).isFalse();
        assertThat(text.contains("eyJ")).as("token in " + log).isFalse();
        assertThat(text.contains("code_verifier=")).as("PKCE verifier in " + log).isFalse();
      }
    }
    assertThat(Files.readString(data.resolve("log/request.log"))).as("the request itself is still logged")
        .contains("GET /oidc/callback");
  }

  private static String parameter(final String uri, final String name) {
    Matcher value = Pattern.compile("[?&]" + name + "=([^&]+)").matcher(uri);
    assertThat(value.find()).isTrue();
    return value.group(1);
  }

  private static void setLogLevel(final String logger, final String level) throws Exception {
    assertThat(asAdmin("PUT", "/service/rest/internal/ui/loggingConfiguration/" + logger,
        "{\"level\":\"" + level + "\"}").statusCode()).isEqualTo(204);
  }

  private static void createRole(final String id, final String privilege) throws Exception {
    assertThat(asAdmin("POST", "/service/rest/v1/security/roles", """
        {"id":"%s","name":"%s","description":"","privileges":["%s"],"roles":[]}""".formatted(id, id, privilege))
            .statusCode()).isEqualTo(200);
  }

  private static void createLocalUser(final String id, final String role) throws Exception {
    assertThat(asAdmin("POST", USERS, """
        {"userId":"%1$s","firstName":"L","lastName":"L","emailAddress":"%1$s@example.org","password":"%1$s-password",
        "status":"active","roles":["%2$s"]}""".formatted(id, role)).statusCode()).isEqualTo(200);
  }

  private static String createDefaultRoleCapability(final String role) throws Exception {
    String answer = extDirect("capability_Capability", "create", """
        {"typeId":"defaultrole","enabled":true,"notes":"","properties":{"role":"%s"}}""".formatted(role));
    Matcher id = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(answer);
    assertThat(id.find()).as(answer).isTrue();
    return id.group(1);
  }

  private static String extDirect(final String action, final String method, final String argument) throws Exception {
    HttpResponse<String> response = asAdmin("POST", "/service/extdirect", """
        {"action":"%s","method":"%s","data":[%s],"type":"rpc","tid":1}""".formatted(action, method, argument));
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).containsPattern("\"success\"\\s*:\\s*true");
    return response.body();
  }

  /** A throwaway user of the local development Keycloak. */
  private static class KeycloakUser
  {
    private final String uri;

    KeycloakUser(final String name, final String group) throws Exception {
      HttpResponse<String> created = asKeycloakAdmin("POST", KEYCLOAK_ADMIN + "/users", """
          {"username":"%1$s","enabled":true,"email":"%1$s@example.com","emailVerified":true,"firstName":"T",
          "lastName":"T","groups":["/%2$s"],
          "credentials":[{"type":"password","value":"%1$s-password","temporary":false}]}""".formatted(name, group));
      assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
      uri = created.headers().firstValue("Location").orElseThrow();
    }

    void leave(final String group) throws Exception {
      Matcher id = Pattern.compile("\"id\":\"([^\"]+)\",\"name\":\"" + group + "\"")
          .matcher(asKeycloakAdmin("GET", uri + "/groups", "").body());
      assertThat(id.find()).isTrue();
      assertThat(asKeycloakAdmin("DELETE", uri + "/groups/" + id.group(1), "").statusCode()).isEqualTo(204);
    }

    void disable() throws Exception {
      update("{\"enabled\":false}");
    }

    void update(final String json) throws Exception {
      assertThat(asKeycloakAdmin("PUT", uri, json).statusCode()).isEqualTo(204);
    }

    void delete() throws Exception {
      assertThat(asKeycloakAdmin("DELETE", uri, "").statusCode()).isEqualTo(204);
    }

    private static HttpResponse<String> asKeycloakAdmin(final String method, final String uri, final String json)
        throws Exception
    {
      String answer = send(HttpClient.newHttpClient(),
          HttpRequest.newBuilder(URI.create("http://localhost:8180/realms/master/protocol/openid-connect/token"))
              .header("Content-Type", "application/x-www-form-urlencoded")
              .POST(BodyPublishers.ofString("grant_type=password&client_id=admin-cli&username=admin&password=admin")))
                  .body();
      Matcher token = Pattern.compile("\"access_token\":\"([^\"]+)\"").matcher(answer);
      assertThat(token.find()).as("Keycloak administrator login").isTrue();
      return send(HttpClient.newHttpClient(), HttpRequest.newBuilder(URI.create(uri))
          .header("Authorization", "Bearer " + token.group(1))
          .header("Content-Type", "application/json")
          .method(method, BodyPublishers.ofString(json)));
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
