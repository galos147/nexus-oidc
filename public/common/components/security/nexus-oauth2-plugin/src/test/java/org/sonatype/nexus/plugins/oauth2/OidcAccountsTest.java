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

import java.sql.Connection;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.datastore.api.DataSession;
import org.sonatype.nexus.plugins.oauth2.OidcLoginException.Reason;
import org.sonatype.nexus.security.anonymous.AnonymousConfiguration;
import org.sonatype.nexus.security.anonymous.AnonymousManager;
import org.sonatype.nexus.security.authz.AuthorizationConfigurationChanged;
import org.sonatype.nexus.security.user.User;
import org.sonatype.nexus.security.user.UserManager;
import org.sonatype.nexus.security.user.UserSearchCriteria;
import org.sonatype.nexus.testdb.DataSessionRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Account rules against a real database.
 */
public class OidcAccountsTest
{
  private static final String ISSUER = "https://idp.example.com";

  @Rule
  public DataSessionRule sessionRule = new DataSessionRule().access(OidcIdentityDAO.class);

  private final EventManager eventManager = mock(EventManager.class);

  private final UserManager localUsers = mock(UserManager.class);

  private final OidcSessions sessions = mock(OidcSessions.class);

  private OidcIdentityStore store;

  private OidcAccounts accounts;

  private final AnonymousManager anonymousManager = mock(AnonymousManager.class);

  @Before
  public void setUp() {
    store = new OidcIdentityStore(sessionRule);
    store.setDependencies(eventManager);

    when(localUsers.getSource()).thenReturn("default");
    when(localUsers.searchUsers(any())).thenReturn(Set.of());

    AnonymousConfiguration anonymous = mock(AnonymousConfiguration.class);
    when(anonymous.getUserId()).thenReturn("guest");
    when(anonymousManager.getConfiguration()).thenReturn(anonymous);

    accounts = accountsAt(ISSUER);
  }

  @Test
  public void createsAnAccountOnFirstLogin() throws Exception {
    assertThat(accounts.admit(identity("sub-1", "jdoe", "devs"))).isEqualTo("jdoe");

    OidcIdentityData account = accounts.find("jdoe").orElseThrow();
    assertThat(account.getIssuer()).isEqualTo(ISSUER);
    assertThat(account.getSubject()).isEqualTo("sub-1");
    assertThat(account.getGroupNames()).containsExactly("devs");
    assertThat(account.getEmail()).isEqualTo("jdoe@example.com");
  }

  @Test
  public void refusesALoginWithoutAnyMappedGroup() {
    assertRefused(identity("sub-1", "jdoe"), Reason.NOT_AUTHORIZED);

    assertThat(accounts.find("jdoe")).isEmpty();
  }

  @Test
  public void losingAllGroupsAlsoRevokesWhatEarlierSessionsCouldDo() throws Exception {
    accounts.admit(identity("sub-1", "jdoe", "devs"));
    clearInvocations(eventManager);

    assertRefused(identity("sub-1", "jdoe"), Reason.NOT_AUTHORIZED);

    assertThat(accounts.find("jdoe").orElseThrow().getGroupNames()).isEmpty();
    verify(eventManager).post(any(AuthorizationConfigurationChanged.class));
    verify(sessions).endAllOf(eq("jdoe"), anyString());
  }

  @Test
  public void aGroupMappedToADeletedRoleLetsNobodyIn() {
    assertRefused(identity("sub-1", "jdoe", "stale"), Reason.NOT_AUTHORIZED);

    assertThat(accounts.find("jdoe")).isEmpty();
  }

  @Test
  public void groupsNamedLikeRolesLetNobodyIn() {
    assertRefused(identity("sub-1", "jdoe", "nx-admin", "dev"), Reason.NOT_AUTHORIZED);
  }

  @Test
  public void remembersAllGroupsAndWhenTheAccountWasCreatedAndUsed() throws Exception {
    accounts.admit(identity("sub-1", "jdoe", "devs", "unmapped"));
    OidcIdentityData first = accounts.find("jdoe").orElseThrow();
    assertThat(first.getGroupNames()).containsExactlyInAnyOrder("devs", "unmapped");
    assertThat(first.getCreated()).isCloseTo(OffsetDateTime.now(), within(1, ChronoUnit.MINUTES));
    assertThat(first.getLastLogin()).isEqualTo(first.getCreated());

    accounts.admit(identity("sub-1", "jdoe", "devs"));

    OidcIdentityData second = accounts.find("jdoe").orElseThrow();
    assertThat(second.getCreated()).isEqualTo(first.getCreated());
    assertThat(second.getLastLogin()).isAfterOrEqualTo(first.getLastLogin());
  }

  @Test
  public void aDisabledAccountIsRefusedUntilItIsEnabledAgain() throws Exception {
    accounts.admit(identity("sub-1", "jdoe", "admins"));

    accounts.setEnabled("jdoe", false);
    verify(sessions).endAllOf(eq("jdoe"), anyString());
    assertRefused(identity("sub-1", "jdoe", "admins"), Reason.ACCOUNT_DISABLED);
    // the refused login has not enabled it again
    assertThat(accounts.find("jdoe").orElseThrow().isEnabled()).isFalse();

    accounts.setEnabled("jdoe", true);
    assertThat(accounts.admit(identity("sub-1", "jdoe", "admins"))).isEqualTo("jdoe");
  }

  @Test
  public void aLoginInProgressCannotUndoDisabling() throws Exception {
    accounts.admit(identity("sub-1", "jdoe", "devs"));
    OidcIdentityData readBefore = store.read("jdoe").orElseThrow();

    accounts.setEnabled("jdoe", false);
    store.update(readBefore);

    assertThat(accounts.find("jdoe").orElseThrow().isEnabled()).isFalse();
  }

  @Test
  public void anUnknownAccountCannotBeDisabled() {
    assertThat(accounts.setEnabled("nobody", false)).isFalse();
  }

  @Test
  public void tablesOfEarlierVersionsGainTheNewColumns() throws Exception {
    try (Connection connection = sessionRule.openConnection("nexus"); Statement sql = connection.createStatement()) {
      for (String column : List.of("enabled", "created", "last_login")) {
        sql.execute("ALTER TABLE oidc_identity DROP COLUMN " + column);
      }
      sql.execute("INSERT INTO oidc_identity (user_id, issuer, subject, group_names) VALUES ('old', 'i', 's', "
            + "'[]' FORMAT JSON)");
      connection.commit();
    }
    try (DataSession<?> session = sessionRule.openSession("nexus")) {
      session.access(OidcIdentityDAO.class).createSchema();
      session.getTransaction().commit();
    }

    OidcIdentityData old = store.read("old").orElseThrow();
    assertThat(old.isEnabled()).isTrue();
    assertThat(old.getCreated()).isNull();
    assertThat(old.getLastLogin()).isNull();
  }

  @Test
  public void refusesTheNameOfALocalUserWhateverItsCase() {
    User admin = new User();
    admin.setUserId("Admin");
    when(localUsers.searchUsers(any(UserSearchCriteria.class))).thenReturn(Set.of(admin));

    assertRefused(identity("sub-1", "admin", "admins"), Reason.USERNAME_COLLISION);

    assertThat(accounts.find("admin")).isEmpty();
  }

  @Test
  public void aLocalUserWhoseNameMerelyStartsTheSameIsNoCollision() throws Exception {
    User other = new User();
    other.setUserId("jdoe-admin");
    when(localUsers.searchUsers(any(UserSearchCriteria.class))).thenReturn(Set.of(other));

    assertThat(accounts.admit(identity("sub-1", "jdoe", "devs"))).isEqualTo("jdoe");
  }

  /** Nexus' lookup of "all configured users" returns SSO users as soon as they are assigned a role. */
  @Test
  public void anAccountDoesNotCollideWithItselfOnceItHasAnAssignedRole() throws Exception {
    accounts.admit(identity("sub-1", "jdoe", "devs"));
    User self = new User();
    self.setUserId("jdoe");
    self.setSource(OidcUserManager.SOURCE);
    when(localUsers.searchUsers(any(UserSearchCriteria.class))).thenReturn(Set.of(self));

    assertThat(accounts.admit(identity("sub-1", "jdoe", "devs"))).isEqualTo("jdoe");
    // it still belongs to one person only
    assertRefused(identity("sub-2", "jdoe", "devs"), Reason.USERNAME_COLLISION);
  }

  @Test
  public void refusesAnExistingAccountOnceALocalUserTakesItsName() throws Exception {
    accounts.admit(identity("sub-1", "jdoe", "devs"));
    User local = new User();
    local.setUserId("jdoe");
    when(localUsers.searchUsers(any(UserSearchCriteria.class))).thenReturn(Set.of(local));

    assertRefused(identity("sub-1", "jdoe", "devs"), Reason.USERNAME_COLLISION);
    verify(sessions).endAllOf(eq("jdoe"), anyString());
  }

  @Test
  public void aStrangerCannotEndSomeoneElsesSessions() throws Exception {
    accounts.admit(identity("sub-1", "jdoe", "devs"));

    assertRefused(identity("sub-2", "jdoe", "devs"), Reason.USERNAME_COLLISION);
    assertRefused(identity("sub-2", "jdoe"), Reason.NOT_AUTHORIZED);

    verifyNoInteractions(sessions);
    assertThat(accounts.find("jdoe").orElseThrow().getGroupNames()).containsExactly("devs");
  }

  @Test
  public void takingOverSomeoneElsesEmailChangesNothingButTheEmail() throws Exception {
    accounts.admit(identity("sub-1", "jdoe", "admins"));

    OidcIdentity sameEmail =
        new OidcIdentity(ISSUER, "sub-2", "mallory", "Jo", "Doe", "jdoe@example.com", Set.of("devs"));
    assertThat(accounts.admit(sameEmail)).isEqualTo("mallory");

    assertThat(accounts.find("mallory").orElseThrow().getGroupNames()).containsExactly("devs");
    assertThat(accounts.find("jdoe").orElseThrow().getSubject()).isEqualTo("sub-1");
    assertThat(accounts.find("jdoe").orElseThrow().getGroupNames()).containsExactly("admins");
  }

  @Test
  public void renamingToAnExistingUserDoesNotReachThatUser() throws Exception {
    accounts.admit(identity("sub-1", "jdoe", "devs"));
    accounts.admit(identity("sub-2", "boss", "admins"));

    assertThat(accounts.admit(identity("sub-1", "boss", "devs"))).isEqualTo("jdoe");
    // "admin" exists locally, but this person's Nexus name stays "jdoe"
    assertThat(accounts.admit(identity("sub-1", "admin", "devs"))).isEqualTo("jdoe");

    assertThat(accounts.find("boss").orElseThrow().getSubject()).isEqualTo("sub-2");
    assertThat(accounts.find("boss").orElseThrow().getGroupNames()).containsExactly("admins");
  }

  @Test
  public void subjectsAreComparedExactly() throws Exception {
    accounts.admit(identity("sub-a", "jdoe", "admins"));

    assertRefused(identity("SUB-A", "jdoe", "devs"), Reason.USERNAME_COLLISION);
    assertRefused(identity("sub-a ", "jdoe", "devs"), Reason.USERNAME_COLLISION);
  }

  @Test
  public void aFailingUserLookupRefusesInsteadOfAssumingTheNameIsFree() {
    when(localUsers.searchUsers(any(UserSearchCriteria.class))).thenThrow(new IllegalStateException("unavailable"));

    assertThatExceptionOfType(IllegalStateException.class)
        .isThrownBy(() -> accounts.admit(identity("sub-1", "jdoe", "devs")));

    assertThat(accounts.find("jdoe")).isEmpty();
  }

  @Test
  public void twoPeopleClaimingOneNameAtTheSameMomentGetOneAccount() throws Exception {
    int people = 8;
    CyclicBarrier start = new CyclicBarrier(people);
    AtomicInteger admitted = new AtomicInteger();
    AtomicInteger refused = new AtomicInteger();
    ExecutorService executor = Executors.newFixedThreadPool(people);
    try {
      List<Future<?>> logins = new ArrayList<>();
      for (int i = 0; i < people; i++) {
        OidcIdentity person = identity("sub-" + i, "jdoe", "devs");
        logins.add(executor.submit(() -> {
          start.await();
          try {
            accounts.admit(person);
            admitted.incrementAndGet();
          }
          catch (OidcLoginException e) {
            assertThat(e.getReason()).isEqualTo(Reason.USERNAME_COLLISION);
            refused.incrementAndGet();
          }
          return null;
        }));
      }
      for (Future<?> login : logins) {
        login.get(30, TimeUnit.SECONDS);
      }
    }
    finally {
      executor.shutdownNow();
    }

    assertThat(admitted).hasValue(1);
    assertThat(refused).hasValue(people - 1);
  }

  @Test
  public void refusesAnonymousNames() {
    assertRefused(identity("sub-1", "anonymous", "devs"), Reason.USERNAME_COLLISION);
    assertRefused(identity("sub-1", "guest", "devs"), Reason.USERNAME_COLLISION);
  }

  @Test
  public void aReusedUsernameDoesNotTakeOverTheAccount() throws Exception {
    accounts.admit(identity("sub-1", "jdoe", "admins"));

    assertRefused(identity("sub-2", "jdoe", "devs"), Reason.USERNAME_COLLISION);

    assertThat(accounts.find("jdoe").orElseThrow().getSubject()).isEqualTo("sub-1");
  }

  @Test
  public void theSameSubjectAtAnotherIssuerIsAnotherPerson() throws Exception {
    accounts.admit(identity("sub-1", "jdoe", "admins"));
    OidcIdentity other = new OidcIdentity("https://other.example.com", "sub-1", "jdoe", null, null, null, Set.of("devs"));

    assertRefused(other, Reason.NOT_AUTHORIZED);
    // also once Nexus has been switched to that provider
    accounts = accountsAt("https://other.example.com");
    assertRefused(other, Reason.USERNAME_COLLISION);
    assertThat(accounts.hasAccess("jdoe")).isFalse();
  }

  @Test
  public void aRenameAtTheProviderKeepsTheNexusAccount() throws Exception {
    accounts.admit(identity("sub-1", "jdoe", "devs"));

    assertThat(accounts.admit(identity("sub-1", "jsmith", "devs"))).isEqualTo("jdoe");
    assertThat(accounts.find("jsmith")).isEmpty();
  }

  @Test
  public void refreshesPermissionsOnlyWhenGroupsChange() throws Exception {
    accounts.admit(identity("sub-1", "jdoe", "devs"));
    clearInvocations(eventManager);

    accounts.admit(identity("sub-1", "jdoe", "devs"));
    verify(eventManager, never()).post(any(AuthorizationConfigurationChanged.class));

    accounts.admit(identity("sub-1", "jdoe", "admins"));
    verify(eventManager).post(any(AuthorizationConfigurationChanged.class));
    assertThat(accounts.find("jdoe").orElseThrow().getGroupNames()).containsExactly("admins");
  }

  private OidcAccounts accountsAt(final String issuer) {
    OidcSettings settings = TestSettings.mapping(issuer, "devs=dev;admins=nx-admin;stale=deleted-role");
    return new OidcAccounts(store, TestSettings.roles(settings), () -> List.of(localUsers), anonymousManager,
        eventManager, sessions);
  }

  private void assertRefused(final OidcIdentity identity, final Reason reason) {
    assertThatExceptionOfType(OidcLoginException.class)
        .isThrownBy(() -> accounts.admit(identity))
        .satisfies(e -> assertThat(e.getReason()).isEqualTo(reason));
  }

  private static OidcIdentity identity(final String subject, final String username, final String... groups) {
    return new OidcIdentity(ISSUER, subject, username, "Jo", "Doe", username + "@example.com", Set.of(groups));
  }
}
