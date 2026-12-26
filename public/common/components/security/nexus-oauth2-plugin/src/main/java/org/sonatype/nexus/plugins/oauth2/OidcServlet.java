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
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.annotation.Nullable;

import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.plugins.oauth2.OidcLoginException.Reason;
import org.sonatype.nexus.security.authc.LoginEvent;
import org.sonatype.nexus.security.realm.RealmManager;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authc.AuthenticationException;
import org.apache.shiro.subject.Subject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Browser endpoints of the OIDC login: {@code /oidc/login} sends the user to the provider, {@code /oidc/callback}
 * receives them back and opens a Nexus session, {@code /oidc/logout} ends the session at the provider.
 */
@WebServlet("/oidc/*")
@Component
@ConditionalOnOidcAvailable
class OidcServlet
    extends HttpServlet
{
  private static final Logger log = LoggerFactory.getLogger(OidcServlet.class);

  private static final String COOKIE_NAME = "NXOIDC";

  /** A fragment of the UI made of plain URL characters; anything else could lead somewhere else. */
  private static final Pattern UI_FRAGMENT = Pattern.compile("#[A-Za-z0-9/:;,.?=&%_~!@+*()$-]{0,2000}");

  private static final String ERROR_PAGE = """
      <!DOCTYPE html>
      <html lang="en"><head><title>Sign-in failed</title></head>
      <body><h1>Sign-in failed</h1>
      <p>%s</p>
      <p>Reference: %s</p>
      <p><a href="login">Try again</a></p>
      <p><a href="../">Back to Nexus Repository</a></p></body></html>
      """;

  private final transient OidcSettings settings;

  private final transient OidcClientFactory clientFactory;

  private final transient OidcAccounts accounts;

  private final transient RealmManager realmManager;

  private final transient EventManager eventManager;

  private final transient OidcDiagnostics diagnostics;

  private final transient OidcAudit audit;

  private final transient PendingLoginStore pendingLogins = new PendingLoginStore(System::nanoTime);

  private transient OidcClient client;

  /** What {@link #client} was made from. */
  private transient OidcConfiguration clientConfiguration;

  @Autowired
  OidcServlet(
      final OidcSettings settings,
      final OidcClientFactory clientFactory,
      final OidcAccounts accounts,
      final RealmManager realmManager,
      final EventManager eventManager,
      final OidcDiagnostics diagnostics,
      final OidcAudit audit)
  {
    this.settings = requireNonNull(settings);
    this.clientFactory = requireNonNull(clientFactory);
    this.accounts = requireNonNull(accounts);
    this.realmManager = requireNonNull(realmManager);
    this.eventManager = requireNonNull(eventManager);
    this.diagnostics = requireNonNull(diagnostics);
    this.audit = requireNonNull(audit);
  }

  @Override
  protected void doGet(final HttpServletRequest request, final HttpServletResponse response) throws IOException {
    response.setHeader("Cache-Control", "no-store");
    response.setHeader("Referrer-Policy", "no-referrer");
    response.setHeader("X-Frame-Options", "DENY");
    response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");

    String path = request.getPathInfo();
    try {
      if (!settings.isEnabled()) {
        response.setStatus(HttpServletResponse.SC_NOT_FOUND);
      }
      else if ("/login".equals(path)) {
        login(request, response);
      }
      else if ("/callback".equals(path)) {
        callback(request, response);
      }
      else if ("/logout".equals(path)) {
        logout(response);
      }
      else {
        response.setStatus(HttpServletResponse.SC_NOT_FOUND);
      }
    }
    catch (OidcLoginException e) {
      refuse(response, e);
    }
    catch (RuntimeException e) { // NOSONAR left alone it would be logged elsewhere, with whatever its message quotes
      log.error("Unexpected {} during OIDC login at {}", e.getClass().getName(),
          Arrays.stream(e.getStackTrace()).limit(5).toList());
      refuse(response, new OidcLoginException(Reason.INTERNAL_ERROR, "Unexpected error"));
    }
  }

  private void login(final HttpServletRequest request, final HttpServletResponse response)
      throws IOException, OidcLoginException
  {
    OidcConfiguration config = requireUsable();
    PendingLogin login = PendingLogin.create(config, uiFragment(request.getParameterMap().get("hash")));
    String location = client(config).authorizationUri(login).toString();
    response.addCookie(cookie(config, pendingLogins.add(login), (int) PendingLoginStore.LIFETIME.toSeconds()));
    response.sendRedirect(location);
  }

  private void callback(final HttpServletRequest request, final HttpServletResponse response)
      throws IOException, OidcLoginException
  {
    OidcConfiguration config = requireUsable();
    String handle = handle(config, request);
    response.addCookie(cookie(config, "", 0));
    PendingLogin login = pendingLogins.consume(handle)
        // a code issued by one provider is not to be shown to another
        .filter(pending -> pending.configuration() == config)
        .orElseThrow(() -> new OidcLoginException(Reason.INVALID_STATE,
            "This browser has no pending login, or it expired, was already used or the settings have changed"));

    Map<String, List<String>> parameters = request.getParameterMap()
        .entrySet()
        .stream()
        .collect(Collectors.toMap(Map.Entry::getKey, entry -> Arrays.asList(entry.getValue())));
    OidcIdentity identity = client(config).redeem(parameters, login);
    String userId;
    try {
      userId = accounts.admit(identity);
      openSession(new OidcAuthenticationToken(identity.issuer(), identity.subject(), userId));
    }
    catch (OidcLoginException e) {
      accounts.find(identity.issuer(), identity.subject())
          .ifPresent(account -> audit.user("login refused", account.getUserId(), Map.of("reason", e.getReason())));
      throw e;
    }
    diagnostics.succeeded(userId);
    audit.user("login", userId, Map.of());

    log.info("Created session for OIDC user: {}", userId);
    eventManager.post(new LoginEvent(userId, OidcRealm.NAME));
    response.sendRedirect(config.uiBaseUrl() + login.returnTo());
  }

  /**
   * Comes after the logout from Nexus, which is a request of its own that other sites cannot forge. This one can only
   * lead to the provider, which asks the user before it ends their session there, or to the UI.
   */
  private void logout(final HttpServletResponse response) throws IOException, OidcLoginException {
    OidcConfiguration config = requireUsable();
    String location = config.uiBaseUrl();
    if (config.providerLogout()) {
      try {
        location = client(config).logoutUri().map(URI::toString).orElse(location);
      }
      catch (OidcLoginException e) {
        log.warn("Could not log out at the OIDC provider: {}", e.getMessage());
      }
    }
    response.sendRedirect(location);
  }

  private static void openSession(final OidcAuthenticationToken token) throws OidcLoginException {
    Subject subject = SecurityUtils.getSubject();
    // Shiro would keep the session ID across a login; never promote one that existed before (session fixation)
    if (subject.getPrincipal() != null || subject.getSession(false) != null) {
      subject.logout();
    }
    try {
      subject.login(token);
    }
    catch (AuthenticationException e) { // NOSONAR the realm's reason is not carried by the exception
      throw new OidcLoginException(Reason.NOT_AUTHORIZED, "The OIDC realm refused user " + token.getPrincipal());
    }
  }

  private OidcConfiguration requireUsable() throws OidcLoginException {
    OidcConfiguration config = settings.get()
        .orElseThrow(() -> new OidcLoginException(Reason.NOT_CONFIGURED, "The OIDC configuration is invalid"));
    if (!realmManager.isRealmEnabled(OidcRealm.NAME)) {
      throw new OidcLoginException(Reason.NOT_CONFIGURED, "Realm " + OidcRealm.NAME + " is not active");
    }
    return config;
  }

  private synchronized OidcClient client(final OidcConfiguration config) {
    if (client == null || clientConfiguration != config) {
      clientConfiguration = config;
      client = clientFactory.create(config);
    }
    return client;
  }

  /**
   * SameSite must be Lax, not Strict: the callback is a top-level navigation coming from the provider's site.
   */
  private static Cookie cookie(final OidcConfiguration config, final String value, final int maxAge) {
    Cookie cookie = new Cookie(cookieName(config), value);
    cookie.setHttpOnly(true);
    // from the configured address, since TLS may end at a proxy in front of Nexus
    cookie.setSecure(config.usesHttps());
    cookie.setPath("/");
    cookie.setMaxAge(maxAge);
    cookie.setAttribute("SameSite", "Lax");
    return cookie;
  }

  private static String cookieName(final OidcConfiguration config) {
    return config.usesHttps() ? "__Host-" + COOKIE_NAME : COOKIE_NAME;
  }

  @Nullable
  private static String handle(final OidcConfiguration config, final HttpServletRequest request) {
    Cookie[] cookies = request.getCookies();
    return cookies == null ? null : Arrays.stream(cookies)
        .filter(cookie -> cookieName(config).equals(cookie.getName()))
        .map(Cookie::getValue)
        .findFirst()
        .orElse(null);
  }

  /** The login page passes the place to return to as a Base64-encoded fragment. */
  private static String uiFragment(@Nullable final String[] encoded) {
    if (encoded == null || encoded.length != 1) {
      return "";
    }
    try {
      String fragment = new String(Base64.getDecoder().decode(encoded[0]), StandardCharsets.UTF_8);
      return UI_FRAGMENT.matcher(fragment).matches() ? fragment : "";
    }
    catch (IllegalArgumentException e) { // NOSONAR a bad link only costs the user the return location
      return "";
    }
  }

  private void refuse(final HttpServletResponse response, final OidcLoginException e) throws IOException {
    String reference = UUID.randomUUID().toString();
    String message = String.valueOf(e.getMessage()).replaceAll("\\p{Cntrl}", " ");
    log.warn("OIDC login refused, reference {}, {}: {}", reference, e.getReason(), message);
    diagnostics.failed(reference, e.getReason(), message);
    log.debug("OIDC login refused, reference {}", reference, e);
    response.setStatus(e.getReason().status());
    response.setContentType("text/html;charset=UTF-8");
    response.getWriter().write(ERROR_PAGE.formatted(e.getReason().advice(), reference));
  }
}
