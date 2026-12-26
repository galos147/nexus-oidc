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

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * What the single sign-on pages and the server tell each other. The client secret and the full subject identifier only
 * ever travel towards the server or not at all.
 */
public final class SsoApi
{
  private SsoApi() {
    // holds the types only
  }

  /** @param clientSecretSet whether there is a client secret; the secret itself is never sent */
  public record Settings(
      boolean enabled,
      String providerName,
      String issuer,
      String clientId,
      boolean clientSecretSet,
      String redirectUri,
      String scopes,
      String usernameClaim,
      String emailClaim,
      String groupsClaim,
      String allowedAlgorithms,
      String sessionLifetimeMinutes,
      String tokenLifetimeDays,
      boolean providerLogout,
      boolean stored,
      String problem)
  {
  }

  /** @param clientSecret empty to keep the current one */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record SettingsUpdate(
      boolean enabled,
      String providerName,
      String issuer,
      String clientId,
      String clientSecret,
      String redirectUri,
      String scopes,
      String usernameClaim,
      String emailClaim,
      String groupsClaim,
      String allowedAlgorithms,
      String sessionLifetimeMinutes,
      String tokenLifetimeDays,
      boolean providerLogout)
  {
    @Override
    public String toString() {
      return "SettingsUpdate{issuer='" + issuer + "'}";
    }
  }

  public record Check(String name, boolean ok, String message)
  {
  }

  public record Failure(OffsetDateTime time, String reference, String reason, String message, int count)
  {
  }

  /** @param failures since Nexus was started, the latest first */
  public record Diagnostics(
      List<Check> checks,
      OffsetDateTime lastSuccessTime,
      String lastSuccessUserId,
      List<Failure> failures)
  {
  }

  /** @param exists whether Nexus still has this role; if not, it grants nothing */
  public record MappedRole(String id, boolean exists, boolean privileged)
  {
  }

  /** @param users how many accounts had this group at their latest login */
  public record Mapping(String group, List<MappedRole> roles, int users)
  {
  }

  /**
   * @param roles empty to remove the mapping
   * @param confirmed that administrator rights may be given or taken away
   */
  public record MappingUpdate(String group, List<String> roles, boolean confirmed)
  {
  }

  public record AffectedUser(String userId, Set<String> gains, Set<String> loses, boolean losesAccess)
  {
  }

  /**
   * What a change of mapping would do.
   *
   * @param replaces the roles the group is mapped to at the moment
   * @param needsConfirmation whether administrator rights would be given or taken away
   * @param affectsYou whether the person asking would lose something
   */
  public record MappingPreview(
      Set<String> replaces,
      Set<String> privilegedRoles,
      boolean needsConfirmation,
      boolean affectsYou,
      List<AffectedUser> users)
  {
  }

  /** @param status {@code active}, {@code disabled}, or {@code no-access} for lack of a mapped group */
  public record UserSummary(
      String userId,
      String name,
      String email,
      String issuer,
      String subject,
      Set<String> roles,
      Set<String> groups,
      String status,
      OffsetDateTime created,
      OffsetDateTime lastLogin)
  {
  }

  /** @param issuers every issuer that has accounts, for the filter */
  public record UserPage(List<UserSummary> users, int total, int page, int pageSize, Set<String> issuers)
  {
  }

  public record Event(OffsetDateTime time, String type, String initiator, String detail)
  {
  }

  /** @param tokenExpires {@code null} without a working download token */
  public record UserDetails(
      UserSummary user,
      Set<String> groupRoles,
      Set<String> assignedRoles,
      Set<String> permissions,
      int sessions,
      OffsetDateTime tokenExpires,
      boolean isYou,
      List<Event> events)
  {
  }

  public record UserStatusUpdate(boolean enabled)
  {
  }

  /** @param confirmed that administrator rights may be given or taken away */
  public record UserRolesUpdate(Set<String> roles, boolean confirmed)
  {
  }
}
