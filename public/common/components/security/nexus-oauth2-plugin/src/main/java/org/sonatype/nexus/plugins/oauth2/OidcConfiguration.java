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
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

import com.nimbusds.jose.JWSAlgorithm;

import static java.util.Collections.unmodifiableMap;
import static java.util.Collections.unmodifiableSet;

/**
 * Validated, immutable OIDC settings. Anything missing or unsafe is rejected with an {@link IllegalArgumentException}
 * naming the offending property; the message never contains the client secret.
 */
public final class OidcConfiguration
{
  static final String PREFIX = "nexus.oidc.";

  static final String ENABLED = PREFIX + "enabled";

  static final String CALLBACK_PATH = "/oidc/callback";

  /** Environment variable holding the client secret. */
  static final String CLIENT_SECRET_ENV = "NEXUS_OIDC_CLIENT_SECRET";

  static final String ISSUER = PREFIX + "issuer";

  static final String CLIENT_ID = PREFIX + "client-id";

  private static final String CLIENT_SECRET = PREFIX + "client-secret";

  static final String CLIENT_SECRET_FILE = PREFIX + "client-secret-file";

  static final String REDIRECT_URI = PREFIX + "redirect-uri";

  static final String SCOPES = PREFIX + "scopes";

  static final String USERNAME_CLAIM = PREFIX + "username-claim";

  static final String GROUPS_CLAIM = PREFIX + "groups-claim";

  static final String EMAIL_CLAIM = PREFIX + "email-claim";

  static final String PROVIDER_NAME = PREFIX + "provider-name";

  static final String PROVIDER_LOGOUT = PREFIX + "provider-logout";

  static final String TOKEN_LIFETIME = PREFIX + "token-lifetime-days";

  static final String ALGORITHMS = PREFIX + "allowed-algorithms";

  static final String GROUP_ROLES = PREFIX + "group-role-mapping";

  static final String SESSION_LIFETIME = PREFIX + "session-lifetime-minutes";

  private static final int MAXIMUM_SESSION_MINUTES = 7 * 24 * 60;

  private static final int MAXIMUM_TOKEN_DAYS = 365;

  private static final int MAXIMUM_NAME_LENGTH = 60;

  private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]");

  private final String issuer;

  private final String clientId;

  private final String clientSecret;

  private final URI redirectUri;

  private final Set<String> scopes;

  private final String usernameClaim;

  private final String groupsClaim;

  private final Set<JWSAlgorithm> allowedAlgorithms;

  private final Map<String, Set<String>> groupRoles;

  private final Duration sessionLifetime;

  private final Duration tokenLifetime;

  private final String providerName;

  private final String emailClaim;

  private final boolean providerLogout;

  private OidcConfiguration(final UnaryOperator<String> properties, final Map<String, Set<String>> groupRoles) {
    this.issuer = secureUri(ISSUER, required(properties, ISSUER)).toString();
    this.clientId = required(properties, CLIENT_ID);
    this.clientSecret = readSecret(properties);
    this.redirectUri = secureUri(REDIRECT_URI, required(properties, REDIRECT_URI));
    if (!redirectUri.getPath().endsWith(CALLBACK_PATH)) {
      throw invalid(REDIRECT_URI, "must end with " + CALLBACK_PATH);
    }
    this.scopes = split(SCOPES, optional(properties, SCOPES, "openid profile email"), " +");
    if (!scopes.contains("openid")) {
      throw invalid(SCOPES, "must contain 'openid'");
    }
    this.usernameClaim = optional(properties, USERNAME_CLAIM, "preferred_username");
    this.groupsClaim = optional(properties, GROUPS_CLAIM, "groups");
    this.allowedAlgorithms = parseAlgorithms(optional(properties, ALGORITHMS, "RS256"));
    this.groupRoles = groupRoles;
    this.sessionLifetime =
        Duration.ofMinutes(number(SESSION_LIFETIME, optional(properties, SESSION_LIFETIME, "480"), 1,
            MAXIMUM_SESSION_MINUTES));
    this.tokenLifetime =
        Duration.ofDays(number(TOKEN_LIFETIME, optional(properties, TOKEN_LIFETIME, "30"), 0, MAXIMUM_TOKEN_DAYS));
    this.emailClaim = optional(properties, EMAIL_CLAIM, "email");
    this.providerName = optional(properties, PROVIDER_NAME, "Single Sign-On");
    if (providerName.length() > MAXIMUM_NAME_LENGTH) {
      throw invalid(PROVIDER_NAME, "must not be longer than " + MAXIMUM_NAME_LENGTH + " characters");
    }
    this.providerLogout = Boolean.parseBoolean(optional(properties, PROVIDER_LOGOUT, "false"));
  }

  static OidcConfiguration load(final UnaryOperator<String> properties) {
    return load(properties, parseGroupRoles(optional(properties, GROUP_ROLES, "")));
  }

  static OidcConfiguration load(
      final UnaryOperator<String> properties,
      final Map<String, Set<String>> groupRoles)
  {
    return new OidcConfiguration(properties, groupRoles);
  }

  /**
   * Requires https, except on a loopback host where plain http is tolerated for local development.
   */
  static URI secureUri(final String name, final String value) {
    URI uri;
    try {
      uri = new URI(value);
    }
    catch (URISyntaxException e) {
      throw invalid(name, "is not a valid URI");
    }
    if (uri.getHost() == null || uri.getRawQuery() != null || uri.getRawFragment() != null
        || uri.getRawUserInfo() != null) {
      throw invalid(name, "must be an absolute URI without credentials, query or fragment");
    }
    boolean loopbackHttp = "http".equals(uri.getScheme()) && LOOPBACK_HOSTS.contains(uri.getHost());
    if (!"https".equals(uri.getScheme()) && !loopbackHttp) {
      throw invalid(name, "must use https (http is accepted only for localhost)");
    }
    return uri;
  }

  static String readSecret(final UnaryOperator<String> properties) {
    String property = properties.apply(CLIENT_SECRET);
    // Spring offers the environment variable under the name of the property too
    if (!isBlank(property) && !property.equals(properties.apply(CLIENT_SECRET_ENV))) {
      throw invalid(CLIENT_SECRET, "is not supported; use " + CLIENT_SECRET_FILE + " or " + CLIENT_SECRET_ENV);
    }
    String file = properties.apply(CLIENT_SECRET_FILE);
    if (isBlank(file)) {
      return required(properties, CLIENT_SECRET_ENV);
    }
    try {
      String secret = Files.readString(Path.of(file.trim())).trim();
      if (secret.isEmpty()) {
        throw invalid(CLIENT_SECRET_FILE, "is empty");
      }
      return secret;
    }
    catch (IOException | InvalidPathException e) { // NOSONAR the cause could quote file content
      throw invalid(CLIENT_SECRET_FILE, "could not be read");
    }
  }

  private static int number(final String name, final String value, final int minimum, final int maximum) {
    try {
      int number = Integer.parseInt(value);
      if (number >= minimum && number <= maximum) {
        return number;
      }
    }
    catch (NumberFormatException e) { // NOSONAR reported below
    }
    throw invalid(name, "must be a number from " + minimum + " to " + maximum);
  }

  private static Set<JWSAlgorithm> parseAlgorithms(final String value) {
    Set<JWSAlgorithm> result = new LinkedHashSet<>();
    for (String name : split(ALGORITHMS, value, ",")) {
      JWSAlgorithm algorithm = JWSAlgorithm.parse(name);
      if (!JWSAlgorithm.Family.RSA.contains(algorithm) && !JWSAlgorithm.Family.EC.contains(algorithm)) {
        throw invalid(ALGORITHMS, "may only list RSA or EC signature algorithms");
      }
      result.add(algorithm);
    }
    return unmodifiableSet(result);
  }

  /**
   * Format: {@code group=role[,role...][;group=role...]}. The last '=' separates, so group names may contain '='.
   */
  static Map<String, Set<String>> parseGroupRoles(final String value) {
    Map<String, Set<String>> result = new LinkedHashMap<>();
    if (value.isEmpty()) {
      return result;
    }
    for (String entry : value.split(";", -1)) {
      int separator = entry.lastIndexOf('=');
      String group = separator < 0 ? "" : entry.substring(0, separator).trim();
      if (group.isEmpty()) {
        throw invalid(GROUP_ROLES, "must look like 'group=role,role;group=role'");
      }
      if (result.put(group, split(GROUP_ROLES, entry.substring(separator + 1), ",")) != null) {
        throw invalid(GROUP_ROLES, "maps a group more than once");
      }
    }
    return unmodifiableMap(result);
  }

  private static Set<String> split(final String name, final String value, final String separator) {
    Set<String> result = new LinkedHashSet<>();
    for (String part : value.split(separator, -1)) {
      if (part.isBlank()) {
        throw invalid(name, "contains an empty entry");
      }
      result.add(part.trim());
    }
    return unmodifiableSet(result);
  }

  private static String required(final UnaryOperator<String> properties, final String name) {
    String value = properties.apply(name);
    if (isBlank(value)) {
      throw new InvalidSettingException(name, "is required", true);
    }
    return value.trim();
  }

  private static String optional(final UnaryOperator<String> properties, final String name, final String fallback) {
    String value = properties.apply(name);
    return isBlank(value) ? fallback : value.trim();
  }

  private static boolean isBlank(final String value) {
    return value == null || value.isBlank();
  }

  private static InvalidSettingException invalid(final String name, final String problem) {
    return new InvalidSettingException(name, problem, false);
  }

  String issuer() {
    return issuer;
  }

  String clientId() {
    return clientId;
  }

  String clientSecret() {
    return clientSecret;
  }

  URI redirectUri() {
    return redirectUri;
  }

  /**
   * Address of the Nexus UI, derived from the configured redirect URI and never from request headers.
   */
  String uiBaseUrl() {
    String uri = redirectUri.toString();
    return uri.substring(0, uri.length() - CALLBACK_PATH.length()) + "/";
  }

  /** How long a session may last, however active it is. */
  Duration sessionLifetime() {
    return sessionLifetime;
  }

  /** How long a download token works; zero when users may not have any. */
  Duration tokenLifetime() {
    return tokenLifetime;
  }

  /** What the login page calls the provider. */
  String providerName() {
    return providerName;
  }

  String emailClaim() {
    return emailClaim;
  }

  /** Whether signing out of Nexus also signs out at the provider. */
  boolean providerLogout() {
    return providerLogout;
  }

  boolean usesHttps() {
    return "https".equals(redirectUri.getScheme());
  }

  Set<String> scopes() {
    return scopes;
  }

  String usernameClaim() {
    return usernameClaim;
  }

  String groupsClaim() {
    return groupsClaim;
  }

  Set<JWSAlgorithm> allowedAlgorithms() {
    return allowedAlgorithms;
  }

  Map<String, Set<String>> groupRoles() {
    return groupRoles;
  }

  @Override
  public String toString() {
    return "OidcConfiguration{issuer='" + issuer + "', clientId='" + clientId + "', redirectUri=" + redirectUri + '}';
  }
}
