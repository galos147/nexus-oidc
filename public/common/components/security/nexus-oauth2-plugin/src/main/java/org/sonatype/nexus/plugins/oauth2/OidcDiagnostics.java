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
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;

import org.sonatype.nexus.plugins.oauth2.OidcLoginException.Reason;
import org.sonatype.nexus.security.realm.RealmManager;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Tells an administrator whether single sign-on works, and why not. Knows nothing worth hiding: messages describe
 * problems, they never quote tokens, codes or secrets.
 */
@Component
@ConditionalOnOidcAvailable
class OidcDiagnostics
{
  private static final int MAXIMUM_FAILURES = 20;

  private final OidcSettings settings;

  private final OidcRoles roles;

  private final RealmManager realmManager;

  private final OidcClientFactory clientFactory;

  /** The latest failure first. Repeated ones are counted, so that nobody can flush out the others. */
  private final LinkedList<Failure> failures = new LinkedList<>();

  private Success lastSuccess;

  record Check(String name, boolean ok, String message)
  {
  }

  record Success(OffsetDateTime time, String userId)
  {
  }

  record Failure(OffsetDateTime time, String reference, String reason, String message, int count)
  {
  }

  @Autowired
  OidcDiagnostics(
      final OidcSettings settings,
      final OidcRoles roles,
      final RealmManager realmManager,
      final OidcClientFactory clientFactory)
  {
    this.settings = requireNonNull(settings);
    this.roles = requireNonNull(roles);
    this.realmManager = requireNonNull(realmManager);
    this.clientFactory = requireNonNull(clientFactory);
  }

  synchronized void succeeded(final String userId) {
    lastSuccess = new Success(now(), userId);
  }

  synchronized void failed(final String reference, final Reason reason, final String message) {
    int count = 1;
    for (Iterator<Failure> all = failures.iterator(); all.hasNext();) {
      Failure earlier = all.next();
      if (earlier.reason().equals(reason.name()) && earlier.message().equals(message)) {
        count += earlier.count();
        all.remove();
      }
    }
    failures.addFirst(new Failure(now(), reference, reason.name(), message, count));
    if (failures.size() > MAXIMUM_FAILURES) {
      failures.removeLast();
    }
  }

  /** Since Nexus was started. */
  @Nullable
  synchronized Success lastSuccess() {
    return lastSuccess;
  }

  /** Since Nexus was started. */
  synchronized List<Failure> failures() {
    return List.copyOf(failures);
  }

  /** Contacts the provider, so this may take some seconds. */
  List<Check> run() {
    List<Check> checks = new ArrayList<>();
    checks.add(check("localLogin", realmManager.isRealmEnabled(OidcSafeguards.LOCAL_REALM),
        "Local login is active", "Local login is switched off, so there is no way back in if the provider fails"));
    checks.add(check("localAdministrator", roles.hasLocalAdministrator(),
        "There is an active local administrator",
        "No active local user has administrator rights, so there is no way back in if the provider fails"));

    Optional<OidcConfiguration> configuration = settings.get();
    if (configuration.isEmpty()) {
      checks.add(new Check("settings", false,
          settings.isEnabled() ? "Not usable: " + settings.problem() : "Single sign-on is switched off"));
      return checks;
    }
    checks.add(new Check("settings", true, "Settings are complete"));
    checks.add(check("realm", realmManager.isRealmEnabled(OidcRealm.NAME),
        "The OpenID Connect realm is active", "The OpenID Connect realm is not active, so nobody can sign in"));
    checks.add(check("mappings",
        configuration.get().groupRoles().values().stream().anyMatch(mapped -> !roles.existing(mapped).isEmpty()),
        "At least one group is mapped to a role", "No group is mapped to an existing role, so nobody can sign in"));
    checks.addAll(clientFactory.create(configuration.get()).check());
    return checks;
  }

  /** Checks a provider that need not be the current one. Sends no secret. */
  List<Check> test(final OidcConfiguration candidate) {
    return clientFactory.create(candidate).check();
  }

  private static Check check(final String name, final boolean ok, final String good, final String bad) {
    return new Check(name, ok, ok ? good : bad);
  }

  private static OffsetDateTime now() {
    return OffsetDateTime.now(ZoneOffset.UTC);
  }
}
