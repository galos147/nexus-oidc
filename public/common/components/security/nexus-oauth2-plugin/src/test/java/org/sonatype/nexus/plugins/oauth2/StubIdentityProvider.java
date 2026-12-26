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

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.oauth2.sdk.pkce.CodeChallenge;
import com.nimbusds.oauth2.sdk.pkce.CodeChallengeMethod;
import com.nimbusds.oauth2.sdk.pkce.CodeVerifier;
import com.nimbusds.oauth2.sdk.util.URLUtils;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

/**
 * A small but real identity provider on the loopback interface. It signs real tokens and enforces PKCE, client
 * authentication and single-use codes, so tests exercise the genuine protocol. Tests break one thing at a time.
 */
class StubIdentityProvider
    implements AutoCloseable
{
  static final String CLIENT_ID = "nexus";

  static final String CLIENT_SECRET = "client-secret-client-secret-client-secret";

  static final String REDIRECT_URI = "http://localhost:8081/oidc/callback";

  private final HttpServer server;

  private final Map<String, Map<String, List<String>>> codes = new HashMap<>();

  private int codeCounter;

  RSAKey publishedKey = newKey("key-1");

  RSAKey signingKey = publishedKey;

  Consumer<JWTClaimsSet.Builder> claims = builder -> { };

  /** Replaces the signed token by something else entirely. */
  UnaryOperator<String> rawToken = token -> token;

  UnaryOperator<String> metadata = json -> json;

  /** Path that answers with a redirect to an otherwise working copy of itself. */
  String redirectedPath = "";

  int jwksRequests;

  StubIdentityProvider() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
    serve("/.well-known/openid-configuration", exchange -> reply(exchange, 200, metadata.apply("""
        {"issuer":"%1$s","authorization_endpoint":"%1$s/authorize","token_endpoint":"%1$s/token",
        "jwks_uri":"%1$s/jwks","response_types_supported":["code"],"subject_types_supported":["public"],
        "id_token_signing_alg_values_supported":["RS256"],"code_challenge_methods_supported":["S256"]}"""
        .formatted(issuer()))));
    serve("/jwks", exchange -> {
      jwksRequests++;
      reply(exchange, 200, new JWKSet(publishedKey.toPublicJWK()).toString());
    });
    serve("/token", this::token);
    server.start();
  }

  private void serve(final String path, final HttpHandler handler) {
    server.createContext("/moved" + path, handler);
    server.createContext(path, exchange -> {
      if (path.equals(redirectedPath)) {
        exchange.getResponseHeaders().add("Location", issuer() + "/moved" + path);
        // 307 keeps method and body, so a followed token request would resend code and credentials
        reply(exchange, 307, "");
      }
      else {
        handler.handle(exchange);
      }
    });
  }

  static RSAKey newKey(final String id) {
    try {
      return new RSAKeyGenerator(2048).keyID(id).generate();
    }
    catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  String issuer() {
    return "http://127.0.0.1:" + server.getAddress().getPort();
  }

  Map<String, String> configuration() {
    return new HashMap<>(Map.of(
        "nexus.oidc.issuer", issuer(),
        "nexus.oidc.client-id", CLIENT_ID,
        "NEXUS_OIDC_CLIENT_SECRET", CLIENT_SECRET,
        "nexus.oidc.redirect-uri", REDIRECT_URI,
        "nexus.oidc.group-role-mapping", "nexus-admins=nx-admin;nexus-devs=dev,reader"));
  }

  /** Plays the browser and the user signing in: returns the callback parameters. */
  Map<String, List<String>> signIn(final URI authorizationUri) {
    Map<String, List<String>> request = URLUtils.parseParameters(authorizationUri.getRawQuery());
    String code = "code-" + ++codeCounter;
    codes.put(code, request);
    return new HashMap<>(Map.of("code", List.of(code), "state", request.get("state")));
  }

  private void token(final HttpExchange exchange) throws IOException {
    Map<String, List<String>> form =
        URLUtils.parseParameters(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
    Map<String, List<String>> request = codes.remove(first(form, "code"));
    String basic = "Basic " + Base64.getEncoder()
        .encodeToString((CLIENT_ID + ":" + CLIENT_SECRET).getBytes(StandardCharsets.UTF_8));

    if (!basic.equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
      reply(exchange, 401, "{\"error\":\"invalid_client\"}");
    }
    else if (request == null || !"S256".equals(first(request, "code_challenge_method"))
        || form.get("code_verifier") == null
        || !CodeChallenge.compute(CodeChallengeMethod.S256, new CodeVerifier(first(form, "code_verifier")))
            .getValue().equals(first(request, "code_challenge"))
        || !REDIRECT_URI.equals(first(form, "redirect_uri"))) {
      reply(exchange, 400, "{\"error\":\"invalid_grant\"}");
    }
    else {
      reply(exchange, 200, "{\"access_token\":\"access\",\"token_type\":\"Bearer\",\"id_token\":\"%s\"}"
          .formatted(rawToken.apply(idToken(first(request, "nonce")))));
    }
  }

  private String idToken(final String nonce) {
    try {
      Instant now = Instant.now();
      JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder()
          .issuer(issuer())
          .subject("subject-1")
          .audience(CLIENT_ID)
          .issueTime(Date.from(now))
          .expirationTime(Date.from(now.plusSeconds(300)))
          .claim("nonce", nonce)
          .claim("preferred_username", "jdoe")
          .claim("given_name", "Jo")
          .claim("family_name", "Doe")
          .claim("email", "jdoe@example.com")
          .claim("groups", List.of("nexus-devs", "unmapped", "nx-admin"));
      claims.accept(builder);
      SignedJWT jwt = new SignedJWT(
          new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(), builder.build());
      jwt.sign(new RSASSASigner(signingKey));
      return jwt.serialize();
    }
    catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static String first(final Map<String, List<String>> parameters, final String name) {
    List<String> values = parameters.get(name);
    return values == null ? null : values.get(0);
  }

  private static void reply(final HttpExchange exchange, final int status, final String json) throws IOException {
    byte[] body = json.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, body.length);
    exchange.getResponseBody().write(body);
    exchange.close();
  }

  @Override
  public void close() {
    server.stop(0);
  }
}
