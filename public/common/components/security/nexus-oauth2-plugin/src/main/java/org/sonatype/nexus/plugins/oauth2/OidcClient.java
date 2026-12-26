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
import java.net.URI;
import java.net.URL;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

import org.sonatype.nexus.plugins.oauth2.OidcDiagnostics.Check;
import org.sonatype.nexus.plugins.oauth2.OidcLoginException.Reason;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.KeySourceException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyType;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.BadJOSEException;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.Resource;
import com.nimbusds.jwt.JWT;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.oauth2.sdk.AuthorizationCode;
import com.nimbusds.oauth2.sdk.AuthorizationCodeGrant;
import com.nimbusds.oauth2.sdk.ErrorObject;
import com.nimbusds.oauth2.sdk.ParseException;
import com.nimbusds.oauth2.sdk.ResponseType;
import com.nimbusds.oauth2.sdk.Scope;
import com.nimbusds.oauth2.sdk.TokenRequest;
import com.nimbusds.oauth2.sdk.TokenResponse;
import com.nimbusds.oauth2.sdk.auth.ClientSecretBasic;
import com.nimbusds.oauth2.sdk.auth.Secret;
import com.nimbusds.oauth2.sdk.http.HTTPRequest;
import com.nimbusds.oauth2.sdk.http.HTTPRequestSender;
import com.nimbusds.oauth2.sdk.http.HTTPResponse;
import com.nimbusds.oauth2.sdk.id.ClientID;
import com.nimbusds.oauth2.sdk.id.Issuer;
import com.nimbusds.oauth2.sdk.pkce.CodeChallengeMethod;
import com.nimbusds.openid.connect.sdk.AuthenticationRequest;
import com.nimbusds.openid.connect.sdk.LogoutRequest;
import com.nimbusds.openid.connect.sdk.OIDCTokenResponse;
import com.nimbusds.openid.connect.sdk.OIDCTokenResponseParser;
import com.nimbusds.openid.connect.sdk.claims.IDTokenClaimsSet;
import com.nimbusds.openid.connect.sdk.op.OIDCProviderConfigurationRequest;
import com.nimbusds.openid.connect.sdk.op.OIDCProviderMetadata;
import com.nimbusds.openid.connect.sdk.validators.IDTokenValidator;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Objects.requireNonNull;

/**
 * OpenID Connect relying party: authorization code flow with PKCE, up to a verified {@link OidcIdentity}.
 */
class OidcClient
{
  private static final int CLOCK_SKEW_SECONDS = 60;

  private static final String OTHER_ISSUER = "Discovery document names a different issuer";

  private static final Duration METADATA_LIFETIME = Duration.ofHours(1);

  private static final int MAXIMUM_ATTRIBUTE_LENGTH = 200;

  private static final int MAXIMUM_SUBJECT_LENGTH = 255;

  private static final int MAXIMUM_GROUPS = 500;

  private static final int MAXIMUM_GROUP_LENGTH = 255;

  /** Error codes defined by the specifications; anything else a browser sends us is not worth logging. */
  private static final Pattern ERROR_CODE = Pattern.compile("[a-z_]{1,64}");

  /** Deliberately ASCII only, so that look-alike characters cannot imitate another user. */
  private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._@+-]{0,199}");

  private final OidcConfiguration config;

  private final HTTPRequestSender sender;

  private Provider provider;

  /** Provider metadata with the key source and validator derived from it. */
  private record Provider(OIDCProviderMetadata metadata, IDTokenValidator validator, long loadedAt)
  {
    boolean isFresh() {
      return System.nanoTime() - loadedAt < METADATA_LIFETIME.toNanos();
    }
  }

  OidcClient(final OidcConfiguration config, final HTTPRequestSender sender) {
    this.config = requireNonNull(config);
    this.sender = requireNonNull(sender);
  }

  URI authorizationUri(final PendingLogin login) throws OidcLoginException {
    return new AuthenticationRequest.Builder(ResponseType.CODE, new Scope(config.scopes().toArray(String[]::new)),
        new ClientID(config.clientId()), config.redirectUri())
            .endpointURI(provider().metadata().getAuthorizationEndpointURI())
            .state(login.state())
            .nonce(login.nonce())
            .codeChallenge(login.verifier(), CodeChallengeMethod.S256)
            .build()
            .toURI();
  }

  /**
   * Where the user ends their session at the provider; empty if it offers no safe way to. Does without the ID token as
   * a hint, which Nexus would have to keep for this alone; the provider asks the user to confirm instead.
   */
  Optional<URI> logoutUri() throws OidcLoginException {
    URI endpoint = provider().metadata().getEndSessionEndpointURI();
    try {
      requireSecure("end_session_endpoint", endpoint);
    }
    catch (IllegalArgumentException e) { // NOSONAR optional for providers
      return Optional.empty();
    }
    return Optional.of(new LogoutRequest(endpoint, null, null, new ClientID(config.clientId()),
        URI.create(config.uiBaseUrl()), null, null).toURI());
  }

  /**
   * Completes a login. Nothing from the callback is trusted until the state has been matched, and nothing about the
   * user is trusted until the ID token has been validated.
   */
  OidcIdentity redeem(final Map<String, List<String>> callback, final PendingLogin login) throws OidcLoginException {
    verifyOrigin(callback, login);

    String code = single(callback, "code");
    if (code == null) {
      String error = single(callback, "error");
      boolean known = error != null && ERROR_CODE.matcher(error).matches();
      throw new OidcLoginException("access_denied".equals(error) ? Reason.CANCELLED : Reason.PROVIDER_ERROR,
          "No usable authorization code in callback" + (known ? "; provider reported " + error : ""));
    }

    Provider current = provider();
    return toIdentity(validate(current, exchange(current, code, login), login));
  }

  private void verifyOrigin(final Map<String, List<String>> callback, final PendingLogin login)
      throws OidcLoginException
  {
    String state = single(callback, "state");
    if (state == null || !MessageDigest.isEqual(state.getBytes(UTF_8), login.state().getValue().getBytes(UTF_8))) {
      throw new OidcLoginException(Reason.INVALID_STATE, "Callback state does not match this browser's login");
    }
    // RFC 9207: optional, but when present it must name our provider
    if (callback.containsKey("iss") && !config.issuer().equals(single(callback, "iss"))) {
      throw new OidcLoginException(Reason.INVALID_STATE, "Callback names a different issuer");
    }
  }

  private JWT exchange(final Provider current, final String code, final PendingLogin login) throws OidcLoginException {
    TokenRequest request = new TokenRequest.Builder(
        current.metadata().getTokenEndpointURI(),
        new ClientSecretBasic(new ClientID(config.clientId()), new Secret(config.clientSecret())),
        new AuthorizationCodeGrant(new AuthorizationCode(code), config.redirectUri(), login.verifier()))
            .build();
    TokenResponse response;
    try {
      response = OIDCTokenResponseParser.parse(request.toHTTPRequest().send(sender));
    }
    catch (IOException e) {
      throw unavailable("Token request failed", e);
    }
    catch (ParseException e) {
      throw new OidcLoginException(Reason.PROVIDER_ERROR, "Unusable token response");
    }
    if (!response.indicatesSuccess()) {
      ErrorObject error = response.toErrorResponse().getErrorObject();
      String errorCode = error == null ? null : error.getCode();
      throw new OidcLoginException(Reason.PROVIDER_ERROR, "Token request refused: "
          + (errorCode != null && ERROR_CODE.matcher(errorCode).matches() ? errorCode : "unknown error"));
    }
    JWT idToken = ((OIDCTokenResponse) response.toSuccessResponse()).getOIDCTokens().getIDToken();
    if (idToken == null) {
      throw new OidcLoginException(Reason.INVALID_TOKEN, "Token response contains no ID token");
    }
    return idToken;
  }

  private IDTokenClaimsSet validate(final Provider current, final JWT idToken, final PendingLogin login)
      throws OidcLoginException
  {
    if (!(idToken instanceof SignedJWT)) {
      throw new OidcLoginException(Reason.INVALID_TOKEN, "ID token is not signed");
    }
    if (!config.allowedAlgorithms().contains(((SignedJWT) idToken).getHeader().getAlgorithm())) {
      throw new OidcLoginException(Reason.INVALID_TOKEN, "ID token uses a signature algorithm that is not allowed");
    }
    IDTokenClaimsSet claims;
    try {
      claims = current.validator().validate(idToken, login.nonce());
    }
    catch (KeySourceException e) {
      throw unavailable("Could not obtain the provider's signing keys", e);
    }
    catch (BadJOSEException | JOSEException e) {
      // names the failed check; the nonce check alone would quote a secret of the login
      String problem = String.valueOf(e.getMessage()).replaceFirst("(?i)(nonce[^:]*):.*", "$1");
      throw new OidcLoginException(Reason.INVALID_TOKEN, "ID token rejected: " + problem);
    }

    String authorizedParty = claims.getAuthorizedParty() == null ? null : claims.getAuthorizedParty().getValue();
    boolean required = claims.getAudience().size() > 1;
    if (authorizedParty == null ? required : !config.clientId().equals(authorizedParty)) {
      throw new OidcLoginException(Reason.INVALID_TOKEN, "ID token rejected: azp does not name this client");
    }
    return claims;
  }

  private OidcIdentity toIdentity(final IDTokenClaimsSet claims) throws OidcLoginException {
    String subject = claims.getSubject().getValue();
    if (subject.length() > MAXIMUM_SUBJECT_LENGTH) {
      throw new OidcLoginException(Reason.INVALID_TOKEN, "ID token rejected: sub is too long");
    }
    if (!(claims.getClaim(config.usernameClaim()) instanceof String username)
        || !USERNAME.matcher(username).matches()) {
      throw new OidcLoginException(Reason.INVALID_USERNAME,
          "Claim " + config.usernameClaim() + " is missing or is not an acceptable username");
    }
    return new OidcIdentity(config.issuer(), subject, username.toLowerCase(Locale.ROOT),
        attribute(claims, "given_name"), attribute(claims, "family_name"), attribute(claims, config.emailClaim()),
        groups(claims));
  }

  private Set<String> groups(final IDTokenClaimsSet claims) {
    Set<String> result = new LinkedHashSet<>();
    if (claims.getClaim(config.groupsClaim()) instanceof Collection<?> groups) {
      for (Object group : groups) {
        // mapped groups always count, so that a very long list cannot push them out
        if (group instanceof String name && (config.groupRoles().containsKey(name)
            || (result.size() < MAXIMUM_GROUPS && !name.isBlank() && name.length() <= MAXIMUM_GROUP_LENGTH))) {
          result.add(name);
        }
      }
    }
    return result;
  }

  @Nullable
  private static String attribute(final IDTokenClaimsSet claims, final String name) {
    return claims.getClaim(name) instanceof String value && value.length() <= MAXIMUM_ATTRIBUTE_LENGTH ? value : null;
  }

  /** Repeated parameters are treated as absent: there is no telling which one is meant. */
  @Nullable
  private static String single(final Map<String, List<String>> parameters, final String name) {
    List<String> values = parameters.get(name);
    return values == null || values.size() != 1 || values.get(0).isEmpty() ? null : values.get(0);
  }

  private synchronized Provider provider() throws OidcLoginException {
    if (provider == null || !provider.isFresh()) {
      provider = discover();
    }
    return provider;
  }

  private Provider discover() throws OidcLoginException {
    Issuer issuer = new Issuer(config.issuer());
    OIDCProviderMetadata metadata;
    URL keys;
    try {
      HTTPResponse response = new OIDCProviderConfigurationRequest(issuer).toHTTPRequest().send(sender);
      response.ensureStatusCode(HTTPResponse.SC_OK);
      metadata = OIDCProviderMetadata.parse(response.getBodyAsJSONObject());
      if (!issuer.equals(metadata.getIssuer())) {
        throw new OidcLoginException(Reason.PROVIDER_UNAVAILABLE, OTHER_ISSUER);
      }
      requireSecure("authorization_endpoint", metadata.getAuthorizationEndpointURI());
      requireSecure("token_endpoint", metadata.getTokenEndpointURI());
      requireSecure("jwks_uri", metadata.getJWKSetURI());
      keys = metadata.getJWKSetURI().toURL();
    }
    catch (IOException | ParseException | IllegalArgumentException e) {
      throw unavailable("Discovery failed", e);
    }
    if (metadata.getCodeChallengeMethods() != null
        && !metadata.getCodeChallengeMethods().contains(CodeChallengeMethod.S256)) {
      throw new OidcLoginException(Reason.PROVIDER_UNAVAILABLE, "Provider does not support PKCE with S256");
    }

    // caches keys, refetches on an unknown key ID, and limits how often a stream of bad tokens can trigger that
    JWKSource<SecurityContext> keySource = JWKSourceBuilder.create(keys, this::fetch)
        .refreshAheadCache(false)
        .build();
    IDTokenValidator validator = new IDTokenValidator(issuer, new ClientID(config.clientId()),
        new JWSVerificationKeySelector<>(config.allowedAlgorithms(), keySource), null);
    validator.setMaxClockSkew(CLOCK_SKEW_SECONDS);
    return new Provider(metadata, validator, System.nanoTime());
  }

  /** Tries out everything that does not take a user, in the order of a login. Sends no secret. */
  List<Check> check() {
    List<Check> checks = new ArrayList<>();
    Provider current;
    try {
      current = discover();
    }
    catch (OidcLoginException e) {
      boolean otherIssuer = OTHER_ISSUER.equals(e.getMessage());
      checks.add(new Check("discovery", otherIssuer, otherIssuer ? "Discovery document found" : e.getMessage()));
      if (otherIssuer) {
        checks.add(new Check("issuer", false, OTHER_ISSUER + "; copy the issuer exactly as the provider writes it"));
      }
      return checks;
    }
    checks.add(new Check("discovery", true, "Discovery document found"));
    checks.add(new Check("issuer", true, "The provider confirms the issuer"));
    try {
      long usable = JWKSet.parse(fetch(current.metadata().getJWKSetURI().toURL()).getContent())
          .getKeys()
          .stream()
          .filter(key -> !KeyUse.ENCRYPTION.equals(key.getKeyUse()))
          .filter(key -> config.allowedAlgorithms().stream().map(KeyType::forAlgorithm).anyMatch(
              key.getKeyType()::equals))
          .count();
      checks.add(new Check("keys", usable > 0, usable > 0 ? "Usable signing keys: " + usable
          : "The provider publishes no signing key for the allowed algorithms"));
    }
    catch (IOException | java.text.ParseException e) {
      checks.add(new Check("keys", false, "Could not read the provider's signing keys: " + e.getMessage()));
    }
    return checks;
  }

  private Resource fetch(final URL url) throws IOException {
    HTTPResponse response = new HTTPRequest(HTTPRequest.Method.GET, url).send(sender);
    if (response.getStatusCode() != HTTPResponse.SC_OK) {
      throw new IOException("HTTP status " + response.getStatusCode());
    }
    return new Resource(response.getBody(), response.getHeaderValue("Content-Type"));
  }

  private static void requireSecure(final String name, @Nullable final URI endpoint) {
    if (endpoint == null) {
      throw new IllegalArgumentException(name + " is missing");
    }
    OidcConfiguration.secureUri(name, endpoint.toString());
  }

  private static OidcLoginException unavailable(final String message, final Exception cause) {
    OidcLoginException e = new OidcLoginException(Reason.PROVIDER_UNAVAILABLE, message + ": " + cause.getMessage());
    e.initCause(cause);
    return e;
  }
}
