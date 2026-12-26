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

import java.time.Duration;

import org.sonatype.nexus.common.app.ManagedLifecycle;
import org.sonatype.nexus.common.scheduling.PeriodicJobService;
import org.sonatype.nexus.common.scheduling.PeriodicJobService.PeriodicJob;
import org.sonatype.nexus.common.stateguard.StateGuardLifecycleSupport;
import org.sonatype.nexus.security.realm.RealmManager;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.common.app.ManagedLifecycle.Phase.TASKS;

/**
 * Keeps two promises while OIDC is enabled: restarting Nexus always brings back local login, and no OIDC session
 * outlives the configured lifetime or its user's access. The second one matters because the provider does not tell Nexus about disabled
 * users, and an open browser tab alone keeps a session from timing out.
 */
@Component
@ManagedLifecycle(phase = TASKS)
@ConditionalOnOidcAvailable
class OidcSafeguards
    extends StateGuardLifecycleSupport
{
  static final String LOCAL_REALM = "NexusAuthenticatingRealm";

  static final Duration CHECK_INTERVAL = Duration.ofSeconds(30);

  private final OidcSettings settings;

  private final RealmManager realmManager;

  private final OidcSessions sessions;

  private final OidcAccounts accounts;

  private final PeriodicJobService periodicJobService;

  private PeriodicJob job;

  @Autowired
  OidcSafeguards(
      final OidcSettings settings,
      final RealmManager realmManager,
      final OidcSessions sessions,
      final OidcAccounts accounts,
      final PeriodicJobService periodicJobService)
  {
    this.settings = requireNonNull(settings);
    this.realmManager = requireNonNull(realmManager);
    this.sessions = requireNonNull(sessions);
    this.accounts = requireNonNull(accounts);
    this.periodicJobService = requireNonNull(periodicJobService);
  }

  @Override
  protected void doStart() {
    // also with invalid OIDC settings: that is when local login is needed most
    if (settings.isEnabled() && !realmManager.isRealmEnabled(LOCAL_REALM)) {
      log.warn("Activating realm {}: local login must remain available as a way back in", LOCAL_REALM);
      realmManager.enableRealm(LOCAL_REALM);
    }
    periodicJobService.startUsing();
    job = periodicJobService.schedule(this::checkSessions, CHECK_INTERVAL);
  }

  @Override
  protected void doStop() {
    if (job != null) {
      job.cancel();
      job = null;
    }
    periodicJobService.stopUsing();
  }

  private void checkSessions() {
    attempt(() -> settings.get().map(OidcConfiguration::sessionLifetime).ifPresent(sessions::endOlderThan));
    // changes made here already act at once; this catches a login that was in progress, and deleted roles
    attempt(() -> sessions.endWithoutAccess(accounts::hasAccess));
  }

  private void attempt(final Runnable check) {
    try {
      check.run();
    }
    catch (RuntimeException e) { // NOSONAR a failed run must not cancel the following ones
      log.error("Could not check OIDC sessions", e);
    }
  }
}
