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

import java.util.List;
import java.util.Map;

import static java.util.Objects.requireNonNullElseGet;

/**
 * Settings as an administrator enters them, not validated; {@link OidcConfiguration} is what login uses.
 */
public class OidcSettingsData
{
  private boolean enabled;

  private String providerName = "Single Sign-On";

  private String issuer;

  private String clientId;

  /** ID of the entry in the secrets store, never the secret itself. */
  private String clientSecret;

  private String redirectUri;

  private String scopes = "openid profile email";

  private String usernameClaim = "preferred_username";

  private String emailClaim = "email";

  private String groupsClaim = "groups";

  private String allowedAlgorithms = "RS256";

  private String sessionLifetimeMinutes = "480";

  private String tokenLifetimeDays = "30";

  private boolean providerLogout;

  /** Nexus role IDs by provider group. */
  private Map<String, List<String>> groupRoles = Map.of();

  OidcSettingsData copy() {
    OidcSettingsData copy = new OidcSettingsData();
    copy.enabled = enabled;
    copy.providerName = providerName;
    copy.issuer = issuer;
    copy.clientId = clientId;
    copy.clientSecret = clientSecret;
    copy.redirectUri = redirectUri;
    copy.scopes = scopes;
    copy.usernameClaim = usernameClaim;
    copy.emailClaim = emailClaim;
    copy.groupsClaim = groupsClaim;
    copy.allowedAlgorithms = allowedAlgorithms;
    copy.sessionLifetimeMinutes = sessionLifetimeMinutes;
    copy.tokenLifetimeDays = tokenLifetimeDays;
    copy.providerLogout = providerLogout;
    copy.groupRoles = groupRoles;
    return copy;
  }

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(final boolean enabled) {
    this.enabled = enabled;
  }

  public String getProviderName() {
    return providerName;
  }

  public void setProviderName(final String providerName) {
    this.providerName = providerName;
  }

  public String getIssuer() {
    return issuer;
  }

  public void setIssuer(final String issuer) {
    this.issuer = issuer;
  }

  public String getClientId() {
    return clientId;
  }

  public void setClientId(final String clientId) {
    this.clientId = clientId;
  }

  public String getClientSecret() {
    return clientSecret;
  }

  public void setClientSecret(final String clientSecret) {
    this.clientSecret = clientSecret;
  }

  public String getRedirectUri() {
    return redirectUri;
  }

  public void setRedirectUri(final String redirectUri) {
    this.redirectUri = redirectUri;
  }

  public String getScopes() {
    return scopes;
  }

  public void setScopes(final String scopes) {
    this.scopes = scopes;
  }

  public String getUsernameClaim() {
    return usernameClaim;
  }

  public void setUsernameClaim(final String usernameClaim) {
    this.usernameClaim = usernameClaim;
  }

  public String getEmailClaim() {
    return emailClaim;
  }

  public void setEmailClaim(final String emailClaim) {
    this.emailClaim = emailClaim;
  }

  public String getGroupsClaim() {
    return groupsClaim;
  }

  public void setGroupsClaim(final String groupsClaim) {
    this.groupsClaim = groupsClaim;
  }

  public String getAllowedAlgorithms() {
    return allowedAlgorithms;
  }

  public void setAllowedAlgorithms(final String allowedAlgorithms) {
    this.allowedAlgorithms = allowedAlgorithms;
  }

  public String getSessionLifetimeMinutes() {
    return sessionLifetimeMinutes;
  }

  public void setSessionLifetimeMinutes(final String sessionLifetimeMinutes) {
    this.sessionLifetimeMinutes = sessionLifetimeMinutes;
  }

  public String getTokenLifetimeDays() {
    return tokenLifetimeDays;
  }

  public void setTokenLifetimeDays(final String tokenLifetimeDays) {
    this.tokenLifetimeDays = tokenLifetimeDays;
  }

  public boolean isProviderLogout() {
    return providerLogout;
  }

  public void setProviderLogout(final boolean providerLogout) {
    this.providerLogout = providerLogout;
  }

  public Map<String, List<String>> getGroupRoles() {
    return groupRoles;
  }

  public void setGroupRoles(final Map<String, List<String>> groupRoles) {
    this.groupRoles = requireNonNullElseGet(groupRoles, Map::of);
  }

  @Override
  public String toString() {
    return "OidcSettingsData{enabled=" + enabled + ", issuer='" + issuer + "', clientId='" + clientId + "'}";
  }
}
