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

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Administers single sign-on, and uses access tokens, while users are signed in through Keycloak.
 */
class SsoAdministrationIT
    extends KeycloakTestSupport
{
  private static final String SSO = "/service/rest/internal/ui/sso";

  private static final String TOKEN = "/service/rest/internal/ui/sso-token";

  private static final String FILE = "/repository/files/dir/hello.txt";

  private static final ObjectMapper JSON = new ObjectMapper();

  @BeforeAll
  static void createRepository() throws Exception {
    assertThat(asAdmin("POST", "/service/rest/v1/repositories/raw/hosted", """
        {"name":"files","online":true,
        "storage":{"blobStoreName":"default","strictContentTypeValidation":false,"writePolicy":"ALLOW"}}""")
            .statusCode()).isEqualTo(201);
    assertThat(asAdmin("PUT", FILE, "hello").statusCode()).isEqualTo(201);
    assertThat(asAdmin("PUT", "/service/rest/v1/security/roles/oidc-developer", """
        {"id":"oidc-developer","name":"Developer","description":"",
        "privileges":["nx-blobstores-read","nx-repository-view-*-*-read"],"roles":[]}""").statusCode()).isEqualTo(204);
  }

  @Test
  void onlyAdministratorsGetIn() throws Exception {
    HttpClient bob = newBrowser();
    signIn(bob, "bob", "/oidc/login");
    for (String path : List.of("/settings", "/diagnostics", "/mappings", "/users", "/users/bob")) {
      assertThat(browse(bob, NEXUS + SSO + path).statusCode()).as(path).isEqualTo(403);
      assertThat(browse(newBrowser(), NEXUS + SSO + path).statusCode()).as(path + " anonymously").isIn(401, 403);
    }
    assertThat(as(bob, "PUT", SSO + "/users/bob/roles", "{\"roles\":[\"nx-admin\"],\"confirmed\":true}").statusCode())
        .isEqualTo(403);
    assertThat(as(bob, "PUT", SSO + "/mappings",
        "{\"group\":\"nexus-developers\",\"roles\":[\"nx-admin\"],\"confirmed\":true}").statusCode()).isEqualTo(403);
    assertThat(as(bob, "PUT", SSO + "/settings", "{}").statusCode()).isEqualTo(403);

    HttpClient alice = newBrowser();
    signIn(alice, "alice", "/oidc/login");
    assertThat(browse(alice, NEXUS + SSO + "/settings").statusCode()).isEqualTo(200);
  }

  @Test
  void otherSitesCannotUseAnAdministratorsSession() throws Exception {
    HttpClient alice = newBrowser();
    signIn(alice, "alice", "/oidc/login");

    HttpRequest.Builder forged = HttpRequest.newBuilder(URI.create(NEXUS + SSO + "/mappings"))
        .header("Content-Type", "application/json")
        .PUT(BodyPublishers.ofString("{\"group\":\"evil\",\"roles\":[\"nx-admin\"],\"confirmed\":true}"));

    assertThat(send(alice, forged).statusCode()).isIn(401, 403);
    assertThat(asAdmin("GET", SSO + "/mappings", "").body()).doesNotContain("evil");
  }

  @Test
  void settingsAreSavedWithoutEverShowingTheSecret() throws Exception {
    ObjectNode settings = settings();
    assertThat(settings.get("clientSecretSet").asBoolean()).isTrue();

    HttpResponse<String> saved = save(settings.put("providerName", "Example ID"));

    assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
    assertThat(saved.body()).contains("Example ID", "\"stored\" : true").doesNotContain(CLIENT_SECRET);
    assertThat(asAdmin("GET", SSO + "/settings", "").body()).doesNotContain(CLIENT_SECRET);
    // the secret has moved from the file to the database and still works
    assertThat(signIn(newBrowser(), "bob", "/oidc/login").statusCode()).isEqualTo(302);

    HttpResponse<String> refused = save(settings.put("redirectUri", "http://nexus.example.com/oidc/callback"));
    assertThat(refused.statusCode()).isEqualTo(400);
    assertThat(refused.body()).contains("redirectUri");
  }

  @Test
  void switchingOffEndsSessionsAndSwitchingOnWorksWithoutARestart() throws Exception {
    HttpClient bob = newBrowser();
    signIn(bob, "bob", "/oidc/login");
    ObjectNode settings = settings();
    try {
      assertThat(save(settings.put("enabled", false)).statusCode()).isEqualTo(200);

      assertThat(browse(bob, NEXUS + BLOB_STORES).statusCode()).isEqualTo(401);
      assertThat(browse(newBrowser(), NEXUS + "/oidc/login").statusCode()).isEqualTo(404);
      assertThat(localLogin(newBrowser(), "admin", adminPassword)).isEqualTo(204);
    }
    finally {
      assertThat(save(settings.put("enabled", true)).statusCode()).isEqualTo(200);
    }
    assertThat(signIn(newBrowser(), "bob", "/oidc/login").statusCode()).isEqualTo(302);
  }

  @Test
  void theConnectionIsTestedBeforeItIsUsed() throws Exception {
    JsonNode checks = JSON.readTree(asAdmin("POST", SSO + "/settings/test", settings().toString()).body());
    assertThat(checks).hasSize(3).allMatch(check -> check.get("ok").asBoolean());

    String wrong = settings().put("issuer", ISSUER + "-typo").toString();
    assertThat(JSON.readTree(asAdmin("POST", SSO + "/settings/test", wrong).body()))
        .anyMatch(check -> !check.get("ok").asBoolean());
    assertThat(settings().get("issuer").asText()).isEqualTo(ISSUER);
  }

  @Test
  void aDisabledUserIsOutAtOnceAndStaysOut() throws Exception {
    KeycloakUser heidi = new KeycloakUser("heidi", "nexus-developers");
    try {
      HttpClient browser = newBrowser();
      signIn(browser, "heidi", "/oidc/login");
      String token = createToken(browser);
      assertThat(download("heidi", token)).isEqualTo(200);

      assertThat(asAdmin("PUT", SSO + "/users/heidi/status", "{\"enabled\":false}").statusCode()).isEqualTo(200);

      assertThat(browse(browser, NEXUS + BLOB_STORES).statusCode()).isEqualTo(401);
      assertThat(download("heidi", token)).isEqualTo(401);
      HttpResponse<String> refused = signIn(newBrowser(), "heidi", "/oidc/login");
      assertThat(refused.statusCode()).isEqualTo(403);
      assertThat(refused.body()).contains("administrator").doesNotContain("disabled");

      assertThat(asAdmin("PUT", SSO + "/users/heidi/status", "{\"enabled\":true}").statusCode()).isEqualTo(200);
      assertThat(signIn(newBrowser(), "heidi", "/oidc/login").statusCode()).isEqualTo(302);
      assertThat(asAdmin("GET", SSO + "/users/heidi", "").body()).contains("\"disabled\"", "\"login refused\"",
          "\"token created\"");
    }
    finally {
      heidi.delete();
    }
  }

  @Test
  void assignedRolesTakeEffectInAnOpenSession() throws Exception {
    createRole("auditor", "nx-users-read");
    HttpClient bob = newBrowser();
    signIn(bob, "bob", "/oidc/login");
    assertThat(browse(bob, NEXUS + USERS).statusCode()).isEqualTo(403);
    try {
      assertThat(asAdmin("PUT", SSO + "/users/bob/roles", "{\"roles\":[\"auditor\"]}").statusCode()).isEqualTo(200);
      assertThat(browse(bob, NEXUS + USERS).statusCode()).isEqualTo(200);
      // on top of the one from the group, and kept at the next login
      assertThat(browse(bob, NEXUS + BLOB_STORES).statusCode()).isEqualTo(200);
      HttpClient again = newBrowser();
      HttpResponse<String> callback = signIn(again, "bob", "/oidc/login");
      assertThat(callback.statusCode()).as(callback.body()).isEqualTo(302);
      assertThat(browse(again, NEXUS + USERS).statusCode()).isEqualTo(200);

      HttpResponse<String> unconfirmed = asAdmin("PUT", SSO + "/users/bob/roles", "{\"roles\":[\"nx-admin\"]}");
      assertThat(unconfirmed.statusCode()).isEqualTo(400);
      assertThat(unconfirmed.body()).contains("confirmed");
    }
    finally {
      assertThat(asAdmin("PUT", SSO + "/users/bob/roles", "{\"roles\":[]}").statusCode()).isEqualTo(200);
    }
    assertThat(browse(bob, NEXUS + USERS).statusCode()).isEqualTo(403);
  }

  @Test
  void rolesThatRunScriptsNeedConfirmation() throws Exception {
    createRole("scripter", "nx-script-*-add");

    HttpResponse<String> refused =
        asAdmin("PUT", SSO + "/mappings", "{\"group\":\"scripters\",\"roles\":[\"scripter\"]}");

    assertThat(refused.statusCode()).isEqualTo(400);
    assertThat(refused.body()).contains("confirmed");
  }

  @Test
  void aChangedMappingAppliesToThoseWhoAreSignedIn() throws Exception {
    KeycloakUser ivan = new KeycloakUser("ivan", "nexus-developers");
    try {
      HttpClient browser = newBrowser();
      signIn(browser, "ivan", "/oidc/login");
      String token = createToken(browser);
      String none = "{\"group\":\"nexus-developers\",\"roles\":[]}";
      assertThat(asAdmin("POST", SSO + "/mappings/preview", none).body()).containsPattern(
          "(?s)\"ivan\".*\"losesAccess\" : true");
      try {
        assertThat(asAdmin("PUT", SSO + "/mappings", none).statusCode()).isEqualTo(200);

        assertThat(browse(browser, NEXUS + BLOB_STORES).statusCode()).isEqualTo(401);
        assertThat(download("ivan", token)).isEqualTo(401);
        assertThat(signIn(newBrowser(), "ivan", "/oidc/login").statusCode()).isEqualTo(403);
      }
      finally {
        assertThat(asAdmin("PUT", SSO + "/mappings",
            "{\"group\":\"nexus-developers\",\"roles\":[\"oidc-developer\"]}").statusCode()).isEqualTo(200);
      }
      assertThat(signIn(newBrowser(), "ivan", "/oidc/login").statusCode()).isEqualTo(302);
    }
    finally {
      ivan.delete();
    }
  }

  @Test
  void sessionsCanBeEndedWithoutLockingTheUserOut() throws Exception {
    KeycloakUser judy = new KeycloakUser("judy", "nexus-developers");
    try {
      HttpClient browser = newBrowser();
      signIn(browser, "judy", "/oidc/login");

      assertThat(asAdmin("DELETE", SSO + "/users/judy/sessions", "").statusCode()).isEqualTo(200);

      assertThat(browse(browser, NEXUS + BLOB_STORES).statusCode()).isEqualTo(401);
      assertThat(signIn(newBrowser(), "judy", "/oidc/login").statusCode()).isEqualTo(302);
    }
    finally {
      judy.delete();
    }
  }

  @Test
  void aTokenDownloadsAndDoesNothingElse() throws Exception {
    HttpClient bob = newBrowser();
    signIn(bob, "bob", "/oidc/login");
    assertThat(download("bob", "bob-password")).isEqualTo(401);
    String token = createToken(bob);

    assertThat(download("bob", token)).isEqualTo(200);
    assertThat(download("alice", token)).isEqualTo(401);
    assertThat(withBasic("PUT", FILE, "bob", token).statusCode()).as("has no such permission").isEqualTo(403);
    assertThat(withBasic("GET", BLOB_STORES, "bob", token).statusCode()).isEqualTo(401);
    // odd spellings of an address must not make the REST API look like a repository
    assertThat(withBasic("GET", "/repository/..;/service/rest/v1/blobstores", "bob", token).statusCode())
        .isNotEqualTo(200);
    assertThat(withBasic("GET", "/repository/%2e%2e/service/rest/v1/blobstores", "bob", token).statusCode())
        .isNotEqualTo(200);
    assertThat(localLogin(newBrowser(), "bob", token)).isEqualTo(403);

    assertLogsLack(token);
  }

  @Test
  void aTokenWorksWithDockerToo() throws Exception {
    String blob = "/v2/images/app/blobs/sha256:2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824";
    assertThat(asAdmin("POST", "/service/rest/v1/repositories/docker/hosted", """
        {"name":"images","online":true,"docker":{"forceBasicAuth":true},
        "storage":{"blobStoreName":"default","strictContentTypeValidation":true,"writePolicy":"ALLOW"}}""")
            .statusCode()).isEqualTo(201);
    assertThat(asAdmin("POST", blob.replace("/sha256", "/uploads/?digest=sha256"), "hello").statusCode())
        .isEqualTo(201);
    KeycloakUser dora = new KeycloakUser("dora", "nexus-developers");
    try {
      HttpClient browser = newBrowser();
      signIn(browser, "dora", "/oidc/login");
      String token = createToken(browser);

      // docker login, then docker pull
      String login = "/v2/token?service=nexus&scope=repository:images/app:pull";
      HttpResponse<String> answer = withBasic("GET", login, "dora", token);
      assertThat(answer.statusCode()).isEqualTo(200);
      String dockerToken = JSON.readTree(answer.body()).get("token").asText();
      assertThat(withBearer("GET", blob, dockerToken)).isEqualTo(200);
      assertThat(withBearer("POST", "/v2/images/app/blobs/uploads/", dockerToken)).as("has no such permission")
          .isEqualTo(403);
      assertThat(withBearer("GET", BLOB_STORES, dockerToken)).as("only for Docker").isIn(401, 403);
      assertThat(withBasic("GET", "/v2/..;/service/rest/v1/blobstores", "dora", token).statusCode()).isNotEqualTo(200);

      assertThat(asAdmin("DELETE", SSO + "/users/dora/token", "").statusCode()).isEqualTo(200);
      assertThat(withBasic("GET", login, "dora", token).statusCode()).as("revoked").isEqualTo(401);
      // or 429, as Nexus slows down whoever fails several times
      assertThat(withBasic("GET", login, "dora", "dora-password").statusCode()).isIn(401, 429);
      assertThat(withBasic("GET", login, "nobody", token).statusCode()).isEqualTo(401);
      assertLogsLack(token, dockerToken);
    }
    finally {
      dora.delete();
    }
  }

  private static int withBearer(final String method, final String path, final String token) throws Exception {
    return send(HttpClient.newHttpClient(), HttpRequest.newBuilder(URI.create(NEXUS + path))
        .header("Authorization", "Bearer " + token)
        .method(method, BodyPublishers.noBody())).statusCode();
  }

  @Test
  void aReplacedOrRevokedTokenStopsWorking() throws Exception {
    KeycloakUser kate = new KeycloakUser("kate", "nexus-developers");
    try {
      HttpClient browser = newBrowser();
      signIn(browser, "kate", "/oidc/login");
      String first = createToken(browser);

      String second = createToken(browser);
      assertThat(download("kate", first)).as("replaced").isEqualTo(401);
      assertThat(download("kate", second)).isEqualTo(200);

      assertThat(asAdmin("GET", SSO + "/users/kate", "").body()).contains("tokenExpires").doesNotContain(second);
      assertThat(asAdmin("DELETE", SSO + "/users/kate/token", "").statusCode()).isEqualTo(200);
      assertThat(download("kate", second)).as("revoked").isEqualTo(401);
      assertLogsLack(first, second);
    }
    finally {
      kate.delete();
    }
  }

  @Test
  void localUsersHaveNoUseForTokens() throws Exception {
    assertThat(asAdmin("POST", TOKEN, "").statusCode()).isEqualTo(403);
  }

  @Test
  void logoutContinuesAtTheProviderWhenAskedTo() throws Exception {
    assertThat(browse(newBrowser(), NEXUS + "/oidc/logout").headers().firstValue("Location")).contains(NEXUS + "/");
    ObjectNode settings = settings();
    try {
      assertThat(save(settings.put("providerLogout", true)).statusCode()).isEqualTo(200);
      HttpClient bob = newBrowser();
      signIn(bob, "bob", "/oidc/login");

      String location = browse(bob, NEXUS + "/oidc/logout").headers().firstValue("Location").orElseThrow();

      assertThat(location).startsWith(ISSUER + "/protocol/openid-connect/logout?");
      // Keycloak accepts the address to return to, and asks the user
      HttpResponse<String> question = browse(bob, location);
      assertThat(question.statusCode()).isEqualTo(200);
      assertThat(question.body()).contains("<form");
    }
    finally {
      assertThat(save(settings.put("providerLogout", false)).statusCode()).isEqualTo(200);
    }
  }

  @Test
  void aCancelledLoginIsExplainedAndShowsUpInDiagnostics() throws Exception {
    HttpClient browser = newBrowser();
    String provider = browse(browser, NEXUS + "/oidc/login").headers().firstValue("Location").orElseThrow();

    HttpResponse<String> answer = browse(browser,
        NEXUS + "/oidc/callback?error=access_denied&state=" + parameter(provider, "state"));

    assertThat(answer.statusCode()).isEqualTo(401);
    assertThat(answer.body()).contains("cancelled");
    JsonNode diagnostics = JSON.readTree(asAdmin("GET", SSO + "/diagnostics", "").body());
    assertThat(diagnostics.get("checks")).hasSize(8).allMatch(check -> check.get("ok").asBoolean());
    assertThat(diagnostics.get("failures")).anyMatch(failure -> "CANCELLED".equals(failure.get("reason").asText())
        && answer.body().contains(failure.get("reference").asText()));
  }

  private static ObjectNode settings() throws Exception {
    return (ObjectNode) JSON.readTree(asAdmin("GET", SSO + "/settings", "").body());
  }

  private static HttpResponse<String> save(final ObjectNode settings) throws Exception {
    return asAdmin("PUT", SSO + "/settings", settings.toString());
  }

  private static String createToken(final HttpClient browser) throws Exception {
    HttpResponse<String> response = as(browser, "POST", TOKEN, "");
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return JSON.readTree(response.body()).get("token").asText();
  }

  private static int download(final String user, final String password) throws Exception {
    return withBasic("GET", FILE, user, password).statusCode();
  }

  private static HttpResponse<String> withBasic(
      final String method,
      final String path,
      final String user,
      final String password) throws Exception
  {
    return send(HttpClient.newHttpClient(), HttpRequest.newBuilder(URI.create(NEXUS + path))
        .header("Authorization", "Basic " + base64(user + ":" + password))
        .method(method, "GET".equals(method) ? BodyPublishers.noBody() : BodyPublishers.ofString("x")));
  }

  /** As the Nexus UI does it: with the session and the token against forged requests. */
  private static HttpResponse<String> as(
      final HttpClient browser,
      final String method,
      final String path,
      final String json) throws Exception
  {
    return send(HttpClient.newHttpClient(), HttpRequest.newBuilder(URI.create(NEXUS + path))
        .header("Cookie", "NX-ANTI-CSRF-TOKEN=it; NXSESSIONID=" + sessionId(browser))
        .header("NX-ANTI-CSRF-TOKEN", "it")
        .header("Content-Type", "application/json")
        .method(method, BodyPublishers.ofString(json)));
  }

  private static void assertLogsLack(final String... secrets) throws Exception {
    try (var files = Files.walk(directory)) {
      for (Path log : files.filter(file -> file.toString().endsWith(".log")).toList()) {
        String text = new String(Files.readAllBytes(log), StandardCharsets.ISO_8859_1);
        for (String secret : secrets) {
          assertThat(text.contains(secret)).as("token in " + log).isFalse();
        }
      }
    }
  }
}
