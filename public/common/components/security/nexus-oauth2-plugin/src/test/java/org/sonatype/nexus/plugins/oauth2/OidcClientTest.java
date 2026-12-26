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
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.ArrayList;
import java.util.Set;
import java.util.function.Consumer;

import org.sonatype.nexus.plugins.oauth2.OidcLoginException.Reason;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.oauth2.sdk.util.URLUtils;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.impl.client.LaxRedirectStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class OidcClientTest
{
  private final CloseableHttpClient http = HttpClients.custom().setRedirectStrategy(new LaxRedirectStrategy()).build();

  private StubIdentityProvider provider;

  private OidcClient client;

  private final PendingLogin pending = PendingLogin.create(null, "#browse");

  @BeforeEach
  void setUp() throws Exception {
    provider = new StubIdentityProvider();
    client = newClient();
  }

  @AfterEach
  void tearDown() throws Exception {
    provider.close();
    http.close();
  }

  @Test
  void successfulLoginYieldsTheVerifiedIdentity() throws Exception {
    OidcIdentity identity = login();

    assertThat(identity.issuer()).isEqualTo(provider.issuer());
    assertThat(identity.subject()).isEqualTo("subject-1");
    assertThat(identity.username()).isEqualTo("jdoe");
    assertThat(identity.firstName()).isEqualTo("Jo");
    assertThat(identity.lastName()).isEqualTo("Doe");
    assertThat(identity.email()).isEqualTo("jdoe@example.com");
  }

  @Test
  void keepsOnlyGroupsTheAdministratorMapped() throws Exception {
    assertThat(login().groups()).isEqualTo(Set.of("nexus-devs", "unmapped", "nx-admin"));
  }

  @Test
  void authorizationRequestUsesCodeFlowWithS256AndConfiguredRedirect() throws Exception {
    URI uri = client.authorizationUri(pending);
    Map<String, List<String>> query = URLUtils.parseParameters(uri.getRawQuery());

    assertThat(uri.toString()).startsWith(provider.issuer() + "/authorize?");
    assertThat(query).containsEntry("response_type", List.of("code"))
        .containsEntry("code_challenge_method", List.of("S256"))
        .containsEntry("redirect_uri", List.of(StubIdentityProvider.REDIRECT_URI))
        .containsEntry("state", List.of(pending.state().getValue()))
        .containsEntry("nonce", List.of(pending.nonce().getValue()))
        .containsEntry("scope", List.of("openid profile email"));
    assertThat(uri.toString()).doesNotContain(pending.verifier().getValue());
  }

  @Test
  void rejectsInvalidState() throws Exception {
    Map<String, List<String>> callback = provider.signIn(client.authorizationUri(pending));
    callback.put("state", List.of("forged"));

    assertRejected(callback, Reason.INVALID_STATE, "state");
  }

  @Test
  void rejectsMissingState() throws Exception {
    Map<String, List<String>> callback = provider.signIn(client.authorizationUri(pending));
    callback.remove("state");

    assertRejected(callback, Reason.INVALID_STATE, "state");
  }

  @Test
  void rejectsACallbackNamingAnotherIssuer() throws Exception {
    Map<String, List<String>> callback = provider.signIn(client.authorizationUri(pending));
    callback.put("iss", List.of("https://attacker.example.com"));

    assertRejected(callback, Reason.INVALID_STATE, "issuer");
  }

  @Test
  void rejectsRepeatedParameters() throws Exception {
    Map<String, List<String>> callback = provider.signIn(client.authorizationUri(pending));
    callback.put("code", List.of("one", "two"));

    assertRejected(callback, Reason.PROVIDER_ERROR, "code");
  }

  @Test
  void reportsAProviderErrorWithoutEchoingArbitraryText() throws Exception {
    Map<String, List<String>> callback = provider.signIn(client.authorizationUri(pending));
    callback.remove("code");
    callback.put("error", List.of("bad\r\nforged log line"));

    assertThatExceptionOfType(OidcLoginException.class)
        .isThrownBy(() -> client.redeem(callback, pending))
        .satisfies(e -> assertThat(e.getReason()).isEqualTo(Reason.PROVIDER_ERROR))
        .withMessageNotContaining("forged");
  }

  @Test
  void rejectsInvalidNonce() {
    assertTokenRejected(claims -> claims.claim("nonce", "replayed"), "nonce");
  }

  @Test
  void aNonceIsNeverQuoted() {
    provider.claims = claims -> claims.claim("nonce", "s3cr3t");

    assertThatExceptionOfType(OidcLoginException.class).isThrownBy(this::login).withMessageNotContaining("s3cr3t");
  }

  @Test
  void anIdentityDescribesItselfWithoutPersonalData() throws Exception {
    assertThat(login().toString()).contains("jdoe").doesNotContain("subject-1", "example.com", "Doe");
  }

  @Test
  void rejectsMissingNonce() {
    assertTokenRejected(claims -> claims.claim("nonce", null), "nonce");
  }

  @Test
  void rejectsInvalidSignature() {
    // same key ID as the published key, different key material
    provider.signingKey = StubIdentityProvider.newKey("key-1");

    assertRejected(Reason.INVALID_TOKEN, "signature");
  }

  @Test
  void rejectsUnknownSigningKey() {
    provider.signingKey = StubIdentityProvider.newKey("never-published");

    assertRejected(Reason.INVALID_TOKEN, "no matching key");
  }

  @Test
  void acceptsARotatedKeyOnceItIsPublished() throws Exception {
    login();
    provider.publishedKey = StubIdentityProvider.newKey("key-2");
    provider.signingKey = provider.publishedKey;

    assertThat(login().subject()).isEqualTo("subject-1");
  }

  @Test
  void doesNotFetchKeysAgainForEveryLogin() throws Exception {
    login();
    login();

    assertThat(provider.jwksRequests).isEqualTo(1);
  }

  @Test
  void rejectsInvalidIssuer() {
    assertTokenRejected(claims -> claims.issuer("https://attacker.example.com"), "issuer");
  }

  @Test
  void rejectsInvalidAudience() {
    assertTokenRejected(claims -> claims.audience("other-client"), "audience");
  }

  @Test
  void rejectsMultipleAudiencesWithoutAuthorizedParty() {
    assertTokenRejected(claims -> claims.audience(List.of("nexus", "other")), "azp");
  }

  @Test
  void rejectsATokenIssuedToAnotherParty() {
    assertTokenRejected(claims -> claims.claim("azp", "other"), "azp");
  }

  @Test
  void rejectsExpiredToken() {
    Instant past = Instant.now().minusSeconds(600);
    assertTokenRejected(claims -> claims.issueTime(Date.from(past.minusSeconds(60))).expirationTime(Date.from(past)),
        "expired");
  }

  @Test
  void anEndlessGroupListNeitherFillsTheDatabaseNorHidesAMappedGroup() throws Exception {
    List<String> many = new ArrayList<>(IntStream.range(0, 2000).mapToObj(i -> "group-" + i).toList());
    many.add("x".repeat(256));
    many.add("nexus-admins");
    provider.claims = claims -> claims.claim("groups", many);

    assertThat(login().groups()).hasSize(501).contains("nexus-admins").doesNotContain("x".repeat(256));
  }

  @Test
  void toleratesAMinuteOfClockDifferenceAndNoMore() throws Exception {
    provider.claims = claims -> claims.expirationTime(Date.from(Instant.now().minusSeconds(30)));
    assertThat(login().subject()).isEqualTo("subject-1");

    assertTokenRejected(claims -> claims.expirationTime(Date.from(Instant.now().minusSeconds(90))), "expired");
  }

  @Test
  void rejectsATokenFromTheFuture() {
    assertTokenRejected(claims -> claims.issueTime(Date.from(Instant.now().plusSeconds(600)))
        .expirationTime(Date.from(Instant.now().plusSeconds(900))), "ahead");
  }

  @Test
  void rejectsATokenWithoutExpiryOrIssueTime() {
    assertTokenRejected(claims -> claims.expirationTime(null), "exp");
    assertTokenRejected(claims -> claims.issueTime(null), "iat");
  }

  @Test
  void rejectsMissingSubject() {
    assertTokenRejected(claims -> claims.subject(null), "sub");
  }

  @Test
  void rejectsUnsignedToken() {
    provider.rawToken = token -> new PlainJWT(claimsOf(token)).serialize();

    assertRejected(Reason.INVALID_TOKEN, "signed");
  }

  @Test
  void rejectsTokenSignedWithTheClientSecret() {
    provider.rawToken = token -> {
      try {
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256).keyID("key-1").build(), claimsOf(token));
        jwt.sign(new MACSigner(StubIdentityProvider.CLIENT_SECRET));
        return jwt.serialize();
      }
      catch (Exception e) {
        throw new IllegalStateException(e);
      }
    };

    assertRejected(Reason.INVALID_TOKEN, "algorithm");
  }

  @Test
  void aCodeCannotBeRedeemedWithAnotherVerifier() throws Exception {
    Map<String, List<String>> callback = provider.signIn(client.authorizationUri(pending));
    PendingLogin other = new PendingLogin(null, pending.state(), pending.nonce(), PendingLogin.create(null, "").verifier(), "");

    assertThatExceptionOfType(OidcLoginException.class)
        .isThrownBy(() -> client.redeem(callback, other))
        .satisfies(e -> assertThat(e.getReason()).isEqualTo(Reason.PROVIDER_ERROR))
        .withMessageContaining("invalid_grant");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "two words", "line\nbreak", "../admin", "\u0430dmin", "\u212Aevin"})
  void rejectsUnsafeUsernames(final String username) {
    provider.claims = claims -> claims.claim("preferred_username", username);

    assertRejected(Reason.INVALID_USERNAME, "preferred_username");
  }

  @Test
  void rejectsMissingUsernameInsteadOfFallingBackToEmail() {
    provider.claims = claims -> claims.claim("preferred_username", null);

    assertRejected(Reason.INVALID_USERNAME, "preferred_username");
  }

  @Test
  void normalisesUsernameCase() throws Exception {
    provider.claims = claims -> claims.claim("preferred_username", "JDoe");

    assertThat(login().username()).isEqualTo("jdoe");
  }

  @Test
  void treatsMissingOrMalformedGroupsAsNoGroups() throws Exception {
    provider.claims = claims -> claims.claim("groups", null);
    assertThat(login().groups()).isEmpty();

    provider.claims = claims -> claims.claim("groups", "nexus-admins");
    assertThat(login().groups()).isEmpty();
  }

  @Test
  void rejectsDiscoveryForAnotherIssuer() {
    provider.metadata = json -> json.replaceFirst("\"issuer\":\"[^\"]+\"", "\"issuer\":\"https://other.example.com\"");

    assertRejected(Reason.PROVIDER_UNAVAILABLE, "issuer");
  }

  @Test
  void rejectsDiscoveryWithAnUnencryptedRemoteEndpoint() {
    provider.metadata = json -> json.replaceFirst("\"token_endpoint\":\"[^\"]+\"",
        "\"token_endpoint\":\"http://idp.example.com/token\"");

    assertRejected(Reason.PROVIDER_UNAVAILABLE, "token_endpoint");
  }

  @Test
  void rejectsAProviderThatDoesNotSupportS256() {
    provider.metadata = json -> json.replace("[\"S256\"]", "[\"plain\"]");

    assertRejected(Reason.PROVIDER_UNAVAILABLE, "S256");
  }

  @ParameterizedTest
  @ValueSource(strings = {"/.well-known/openid-configuration", "/jwks", "/token"})
  void neverFollowsRedirectsFromAValidatedEndpoint(final String path) {
    provider.redirectedPath = path;

    assertThatExceptionOfType(OidcLoginException.class).isThrownBy(this::login);
  }

  @Test
  void recoversWhenTheProviderComesBack() throws Exception {
    provider.metadata = json -> "not json";
    assertRejected(Reason.PROVIDER_UNAVAILABLE, "");

    provider.metadata = json -> json;
    assertThat(login().subject()).isEqualTo("subject-1");
  }

  private OidcClient newClient() {
    return new OidcClient(OidcConfiguration.load(provider.configuration()::get), new ApacheHttpSender(http));
  }

  private OidcIdentity login() throws OidcLoginException {
    return client.redeem(provider.signIn(client.authorizationUri(pending)), pending);
  }

  private void assertTokenRejected(final Consumer<JWTClaimsSet.Builder> tampering, final String message) {
    provider.claims = tampering;
    assertRejected(Reason.INVALID_TOKEN, message);
  }

  private void assertRejected(final Reason reason, final String message) {
    assertThatExceptionOfType(OidcLoginException.class)
        .isThrownBy(this::login)
        .satisfies(e -> assertThat(e.getReason()).isEqualTo(reason))
        .satisfies(e -> assertThat(e.getMessage()).containsIgnoringCase(message));
  }

  private void assertRejected(final Map<String, List<String>> callback, final Reason reason, final String message) {
    assertThatExceptionOfType(OidcLoginException.class)
        .isThrownBy(() -> client.redeem(callback, pending))
        .satisfies(e -> assertThat(e.getReason()).isEqualTo(reason))
        .satisfies(e -> assertThat(e.getMessage()).containsIgnoringCase(message));
  }

  private static JWTClaimsSet claimsOf(final String token) {
    try {
      return SignedJWT.parse(token).getJWTClaimsSet();
    }
    catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
