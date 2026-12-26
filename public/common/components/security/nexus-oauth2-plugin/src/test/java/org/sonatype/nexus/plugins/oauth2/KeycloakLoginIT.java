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
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.Test;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Signs in to Nexus through Keycloak.
 */
class KeycloakLoginIT
    extends KeycloakTestSupport
{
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
}
