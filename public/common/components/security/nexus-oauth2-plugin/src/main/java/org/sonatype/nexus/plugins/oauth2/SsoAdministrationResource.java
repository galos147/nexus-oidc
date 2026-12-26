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
import java.util.Set;
import javax.annotation.Nullable;

import org.sonatype.nexus.plugins.oauth2.SsoApi.Check;
import org.sonatype.nexus.plugins.oauth2.SsoApi.Diagnostics;
import org.sonatype.nexus.plugins.oauth2.SsoApi.Failure;
import org.sonatype.nexus.plugins.oauth2.SsoApi.Mapping;
import org.sonatype.nexus.plugins.oauth2.SsoApi.MappingPreview;
import org.sonatype.nexus.plugins.oauth2.SsoApi.MappingUpdate;
import org.sonatype.nexus.plugins.oauth2.SsoApi.Settings;
import org.sonatype.nexus.plugins.oauth2.SsoApi.SettingsUpdate;
import org.sonatype.nexus.plugins.oauth2.SsoApi.UserDetails;
import org.sonatype.nexus.plugins.oauth2.SsoApi.UserPage;
import org.sonatype.nexus.plugins.oauth2.SsoApi.UserRolesUpdate;
import org.sonatype.nexus.plugins.oauth2.SsoApi.UserStatusUpdate;
import org.sonatype.nexus.rest.Resource;
import org.sonatype.nexus.rest.ValidationErrorsException;
import org.sonatype.nexus.rest.WebApplicationMessageException;
import org.sonatype.nexus.security.user.NoSuchUserManagerException;
import org.sonatype.nexus.security.user.UserNotFoundException;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Response.Status;
import org.apache.shiro.authz.annotation.RequiresAuthentication;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static jakarta.ws.rs.core.MediaType.APPLICATION_JSON;
import static java.util.Objects.requireNonNull;

/**
 * Serves the single sign-on pages. Every operation takes full administrator rights: whoever may choose the provider or
 * map a group can make themselves administrator, so anything less would be a way around permissions.
 */
@Component
@ConditionalOnOidcAvailable
@Path(SsoAdministrationResource.PATH)
@Produces(APPLICATION_JSON)
@Consumes(APPLICATION_JSON)
public class SsoAdministrationResource
    implements Resource
{
  static final String PATH = "internal/ui/sso";

  static final String ADMINISTRATOR = "nexus:*";

  private static final int MAXIMUM_PAGE_SIZE = 100;

  private final OidcSettings settings;

  private final OidcAdministration administration;

  private final OidcDiagnostics diagnostics;

  @Autowired
  SsoAdministrationResource(
      final OidcSettings settings,
      final OidcAdministration administration,
      final OidcDiagnostics diagnostics)
  {
    this.settings = requireNonNull(settings);
    this.administration = requireNonNull(administration);
    this.diagnostics = requireNonNull(diagnostics);
  }

  /** An operation that may be refused for a reason the administrator should read. */
  private interface Operation<T>
  {
    T run() throws UserNotFoundException, NoSuchUserManagerException;
  }

  @GET
  @Path("settings")
  @RequiresAuthentication
  @RequiresPermissions(ADMINISTRATOR)
  public Settings getSettings() {
    OidcSettingsData data = settings.data();
    return new Settings(data.isEnabled(), data.getProviderName(), data.getIssuer(), data.getClientId(),
        settings.hasClientSecret(), data.getRedirectUri(), data.getScopes(), data.getUsernameClaim(),
        data.getEmailClaim(), data.getGroupsClaim(), data.getAllowedAlgorithms(), data.getSessionLifetimeMinutes(),
        data.getTokenLifetimeDays(), data.isProviderLogout(), settings.isStored(), settings.problem());
  }

  @PUT
  @Path("settings")
  @RequiresAuthentication
  @RequiresPermissions(ADMINISTRATOR)
  public Settings setSettings(final SettingsUpdate update) {
    return attempt(() -> {
      String secret = blankToNull(required(update).clientSecret());
      administration.saveSettings(toData(update), secret);
      return getSettings();
    });
  }

  @POST
  @Path("settings/test")
  @RequiresAuthentication
  @RequiresPermissions(ADMINISTRATOR)
  public List<Check> testSettings(final SettingsUpdate update) {
    return attempt(() -> toChecks(diagnostics.test(OidcSettings.candidate(toData(required(update))))));
  }

  @GET
  @Path("diagnostics")
  @RequiresAuthentication
  @RequiresPermissions(ADMINISTRATOR)
  public Diagnostics getDiagnostics() {
    OidcDiagnostics.Success success = diagnostics.lastSuccess();
    return new Diagnostics(toChecks(diagnostics.run()), success == null ? null : success.time(),
        success == null ? null : success.userId(),
        diagnostics.failures()
            .stream()
            .map(failure -> new Failure(failure.time(), failure.reference(), failure.reason(), failure.message(),
                failure.count()))
            .toList());
  }

  @GET
  @Path("mappings")
  @RequiresAuthentication
  @RequiresPermissions(ADMINISTRATOR)
  public List<Mapping> getMappings() {
    return administration.mappings();
  }

  @PUT
  @Path("mappings")
  @RequiresAuthentication
  @RequiresPermissions(ADMINISTRATOR)
  public List<Mapping> setMapping(final MappingUpdate update) {
    return attempt(() -> {
      administration.mapGroup(required(update).group(), rolesOf(update), update.confirmed());
      return administration.mappings();
    });
  }

  @POST
  @Path("mappings/preview")
  @RequiresAuthentication
  @RequiresPermissions(ADMINISTRATOR)
  public MappingPreview previewMapping(final MappingUpdate update) {
    return attempt(() -> administration.previewMapping(required(update).group(), rolesOf(update)));
  }

  @GET
  @Path("users")
  @RequiresAuthentication
  @RequiresPermissions(ADMINISTRATOR)
  public UserPage getUsers(
      @QueryParam("search") final String search,
      @QueryParam("status") final String status,
      @QueryParam("role") final String role,
      @QueryParam("issuer") final String issuer,
      @QueryParam("page") @DefaultValue("1") final int page,
      @QueryParam("pageSize") @DefaultValue("25") final int pageSize)
  {
    return administration.users(search, status, role, issuer, Math.max(page, 1),
        Math.min(Math.max(pageSize, 1), MAXIMUM_PAGE_SIZE));
  }

  @GET
  @Path("users/{userId}")
  @RequiresAuthentication
  @RequiresPermissions(ADMINISTRATOR)
  public UserDetails getUser(@PathParam("userId") final String userId) {
    return administration.user(userId).orElseThrow(SsoAdministrationResource::notFound);
  }

  @PUT
  @Path("users/{userId}/status")
  @RequiresAuthentication
  @RequiresPermissions(ADMINISTRATOR)
  public UserDetails setStatus(@PathParam("userId") final String userId, final UserStatusUpdate update) {
    return attempt(() -> {
      administration.setEnabled(userId, required(update).enabled());
      return getUser(userId);
    });
  }

  @PUT
  @Path("users/{userId}/roles")
  @RequiresAuthentication
  @RequiresPermissions(ADMINISTRATOR)
  public UserDetails setRoles(@PathParam("userId") final String userId, final UserRolesUpdate update) {
    return attempt(() -> {
      Set<String> roles = required(update).roles() == null ? Set.of() : update.roles();
      administration.setAssignedRoles(userId, roles, update.confirmed());
      return getUser(userId);
    });
  }

  @DELETE
  @Path("users/{userId}/sessions")
  @RequiresAuthentication
  @RequiresPermissions(ADMINISTRATOR)
  public UserDetails endSessions(@PathParam("userId") final String userId) {
    return attempt(() -> {
      administration.endSessions(userId);
      return getUser(userId);
    });
  }

  @DELETE
  @Path("users/{userId}/token")
  @RequiresAuthentication
  @RequiresPermissions(ADMINISTRATOR)
  public UserDetails revokeToken(@PathParam("userId") final String userId) {
    return attempt(() -> {
      administration.revokeToken(userId);
      return getUser(userId);
    });
  }

  @DELETE
  @Path("users/{userId}")
  @RequiresAuthentication
  @RequiresPermissions(ADMINISTRATOR)
  public void deleteUser(@PathParam("userId") final String userId) {
    attempt(() -> {
      administration.delete(userId);
      return null;
    });
  }

  private static <T> T attempt(final Operation<T> operation) {
    try {
      return operation.run();
    }
    catch (InvalidSettingException e) {
      throw new ValidationErrorsException(e.field(), e.getMessage().startsWith("nexus.") ? sentence(e.problem())
          : sentence(e.field() + ' ' + e.problem()));
    }
    catch (UserNotFoundException | NoSuchUserManagerException e) {
      throw notFound();
    }
  }

  private static String sentence(final String text) {
    return Character.toUpperCase(text.charAt(0)) + text.substring(1);
  }

  private static <T> T required(@Nullable final T body) {
    if (body == null) {
      throw new ValidationErrorsException("A request body is required");
    }
    return body;
  }

  private static WebApplicationMessageException notFound() {
    return new WebApplicationMessageException(Status.NOT_FOUND, "\"No such SSO user\"", APPLICATION_JSON);
  }

  private static List<String> rolesOf(final MappingUpdate update) {
    return update.roles() == null ? List.of() : update.roles();
  }

  private static List<Check> toChecks(final List<OidcDiagnostics.Check> checks) {
    return checks.stream().map(check -> new Check(check.name(), check.ok(), check.message())).toList();
  }

  private static OidcSettingsData toData(final SettingsUpdate update) {
    OidcSettingsData data = new OidcSettingsData();
    data.setEnabled(update.enabled());
    data.setProviderName(blankToNull(update.providerName()));
    data.setIssuer(blankToNull(update.issuer()));
    data.setClientId(blankToNull(update.clientId()));
    data.setRedirectUri(blankToNull(update.redirectUri()));
    data.setScopes(blankToNull(update.scopes()));
    data.setUsernameClaim(blankToNull(update.usernameClaim()));
    data.setEmailClaim(blankToNull(update.emailClaim()));
    data.setGroupsClaim(blankToNull(update.groupsClaim()));
    data.setAllowedAlgorithms(blankToNull(update.allowedAlgorithms()));
    data.setSessionLifetimeMinutes(blankToNull(update.sessionLifetimeMinutes()));
    data.setTokenLifetimeDays(blankToNull(update.tokenLifetimeDays()));
    data.setProviderLogout(update.providerLogout());
    return data;
  }

  @Nullable
  private static String blankToNull(@Nullable final String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}
