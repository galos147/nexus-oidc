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

import java.io.Serializable;
import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.sonatype.nexus.common.scheduling.PeriodicJobService;
import org.sonatype.nexus.common.scheduling.PeriodicJobService.PeriodicJob;
import org.sonatype.nexus.security.realm.RealmManager;

import org.apache.shiro.nexus.NexusWebSessionManager;
import org.apache.shiro.session.InvalidSessionException;
import org.apache.shiro.session.Session;
import org.apache.shiro.session.mgt.DefaultSessionContext;
import org.apache.shiro.session.mgt.DefaultSessionKey;
import org.apache.shiro.session.mgt.SimpleSession;
import org.apache.shiro.session.mgt.eis.EnterpriseCacheSessionDAO;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.apache.shiro.subject.support.DefaultSubjectContext.PRINCIPALS_SESSION_KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Session handling against the real session manager.
 */
class OidcSessionsTest
{
  private static final String LOCAL = "NexusAuthenticatingRealm";

  private final NexusWebSessionManager sessionManager = new NexusWebSessionManager();

  private final OidcSessions sessions = new OidcSessions(sessionManager);

  private final OidcAccounts accounts = mock(OidcAccounts.class);

  OidcSessionsTest() {
    sessionManager.setSessionDAO(new EnterpriseCacheSessionDAO());
    sessionManager.setSessionValidationSchedulerEnabled(false);
  }

  @Test
  void endsEverySessionOfTheOidcUserAndNoOther() {
    Serializable first = open("jdoe", OidcRealm.NAME, 0);
    Serializable second = open("jdoe", OidcRealm.NAME, 0);
    Serializable other = open("other", OidcRealm.NAME, 0);
    Serializable localNamesake = open("jdoe", LOCAL, 0);
    Serializable notSignedIn = open(null, null, 0);

    assertThat(sessions.endAllOf("jdoe", "test")).isEqualTo(2);

    assertThat(isOpen(first)).isFalse();
    assertThat(isOpen(second)).isFalse();
    assertThat(isOpen(other)).isTrue();
    assertThat(isOpen(localNamesake)).isTrue();
    assertThat(isOpen(notSignedIn)).isTrue();
  }

  @Test
  void endsOldOidcSessionsHoweverRecentlyTheyWereUsed() {
    Serializable old = open("jdoe", OidcRealm.NAME, 61);
    Serializable recent = open("jdoe", OidcRealm.NAME, 59);
    Serializable oldLocal = open("admin", LOCAL, 6000);
    sessionManager.touch(new DefaultSessionKey(old));

    assertThat(sessions.endOlderThan(Duration.ofMinutes(60))).isEqualTo(1);

    assertThat(isOpen(old)).isFalse();
    assertThat(isOpen(recent)).isTrue();
    assertThat(isOpen(oldLocal)).isTrue();
  }

  @Test
  void endsSessionsOfThoseWhoLostAccess() {
    Serializable allowed = open("jdoe", OidcRealm.NAME, 0);
    Serializable refused = open("mallory", OidcRealm.NAME, 0);
    Serializable local = open("mallory", LOCAL, 0);

    assertThat(sessions.endWithoutAccess("jdoe"::equals)).isEqualTo(1);

    assertThat(isOpen(allowed)).isTrue();
    assertThat(isOpen(refused)).isFalse();
    assertThat(isOpen(local)).isTrue();
  }

  @Test
  void countsSessionsPerUser() {
    open("jdoe", OidcRealm.NAME, 0);
    open("jdoe", OidcRealm.NAME, 0);
    open("jdoe", LOCAL, 0);

    assertThat(sessions.countOf("jdoe")).isEqualTo(2);
    assertThat(sessions.countOf("other")).isZero();
  }

  @Test
  void aRequestInProgressCannotBringAnEndedSessionBack() {
    Serializable id = open("jdoe", OidcRealm.NAME, 0);
    // what a request that has already looked up its session holds on to
    Session inUse = sessionManager.getSessionDAO().readSession(id);

    sessions.endAllOf("jdoe", "test");
    sessionManager.getSessionDAO().getActiveSessions().forEach(session -> assertThat(session.getId()).isNotEqualTo(id));

    assertThatExceptionOfType(InvalidSessionException.class).isThrownBy(((SimpleSession) inUse)::validate);
  }

  @Test
  void checksRegularlyAndSurvivesAFailedCheck() throws Exception {
    OidcSessions failing = mock(OidcSessions.class);
    doThrow(new IllegalStateException()).when(failing).endOlderThan(any());
    PeriodicJobService jobs = mock(PeriodicJobService.class);
    PeriodicJob job = mock(PeriodicJob.class);
    when(jobs.schedule(any(), eq(OidcSafeguards.CHECK_INTERVAL))).thenReturn(job);
    OidcSafeguards safeguards = new OidcSafeguards(settings(), localLogin(true), failing, accounts, jobs);

    safeguards.start();
    ArgumentCaptor<Runnable> check = ArgumentCaptor.forClass(Runnable.class);
    verify(jobs).schedule(check.capture(), eq(OidcSafeguards.CHECK_INTERVAL));
    check.getValue().run();
    // the failure has not kept the other check from running
    verify(failing).endWithoutAccess(any());
    verify(failing).endOlderThan(Duration.ofMinutes(15));

    safeguards.stop();
    verify(job).cancel();
    verify(jobs).stopUsing();
  }

  @Test
  void aRestartBringsLocalLoginBack() throws Exception {
    RealmManager realmManager = localLogin(false);
    new OidcSafeguards(settings(), realmManager, sessions, accounts, mock(PeriodicJobService.class)).start();
    verify(realmManager).enableRealm(LOCAL);

    // and also when the OIDC settings are broken
    RealmManager another = localLogin(false);
    OidcSessions untouched = mock(OidcSessions.class);
    new OidcSafeguards(TestSettings.of(name -> null), another, untouched, accounts, mock(PeriodicJobService.class)).start();
    verify(another).enableRealm(LOCAL);
    verifyNoInteractions(untouched);
  }

  @Test
  void localLoginIsNotTouchedWhileOidcIsSwitchedOff() throws Exception {
    OidcSettings switchedOff = mock(OidcSettings.class);
    when(switchedOff.get()).thenReturn(Optional.empty());
    RealmManager realmManager = localLogin(false);

    new OidcSafeguards(switchedOff, realmManager, sessions, accounts, mock(PeriodicJobService.class)).start();

    verify(realmManager, never()).enableRealm(any());
  }

  @Test
  void anActiveLocalRealmIsLeftAlone() throws Exception {
    RealmManager realmManager = localLogin(true);

    new OidcSafeguards(settings(), realmManager, sessions, accounts, mock(PeriodicJobService.class)).start();

    verify(realmManager, never()).enableRealm(any());
  }

  private static RealmManager localLogin(final boolean enabled) {
    RealmManager realmManager = mock(RealmManager.class);
    when(realmManager.isRealmEnabled(LOCAL)).thenReturn(enabled);
    return realmManager;
  }

  private static OidcSettings settings() {
    return TestSettings.of(Map.of(
        "nexus.oidc.issuer", "https://idp.example.com",
        "nexus.oidc.client-id", "nexus",
        "NEXUS_OIDC_CLIENT_SECRET", "secret",
        "nexus.oidc.redirect-uri", "https://nexus.example.com/oidc/callback",
        "nexus.oidc.group-role-mapping", "devs=dev",
        "nexus.oidc.session-lifetime-minutes", "15")::get);
  }

  private Serializable open(final String userId, final String realm, final int ageMinutes) {
    Serializable id = sessionManager.start(new DefaultSessionContext()).getId();
    SimpleSession session = (SimpleSession) sessionManager.getSessionDAO().readSession(id);
    session.setStartTimestamp(new Date(System.currentTimeMillis() - Duration.ofMinutes(ageMinutes).toMillis()));
    Optional.ofNullable(userId)
        .ifPresent(name -> session.setAttribute(PRINCIPALS_SESSION_KEY, new SimplePrincipalCollection(name, realm)));
    sessionManager.getSessionDAO().update(session);
    return id;
  }

  private boolean isOpen(final Serializable id) {
    return List.copyOf(sessionManager.getSessionDAO().getActiveSessions()).stream()
        .anyMatch(session -> id.equals(session.getId()));
  }
}
