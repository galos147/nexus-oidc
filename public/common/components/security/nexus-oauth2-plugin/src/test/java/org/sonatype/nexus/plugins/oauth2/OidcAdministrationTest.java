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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.sonatype.nexus.audit.AuditData;
import org.sonatype.nexus.audit.AuditRecorder;
import org.sonatype.nexus.audit.InitiatorProvider;
import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.crypto.secrets.Secret;
import org.sonatype.nexus.crypto.secrets.SecretsService;
import org.sonatype.nexus.plugins.oauth2.SsoApi.AffectedUser;
import org.sonatype.nexus.plugins.oauth2.SsoApi.MappingPreview;
import org.sonatype.nexus.plugins.oauth2.SsoApi.UserDetails;
import org.sonatype.nexus.plugins.oauth2.SsoApi.UserPage;
import org.sonatype.nexus.plugins.oauth2.SsoApi.UserSummary;
import org.sonatype.nexus.security.SecuritySystem;
import org.sonatype.nexus.security.anonymous.AnonymousManager;
import org.sonatype.nexus.security.config.CRole;
import org.sonatype.nexus.security.config.CUser;
import org.sonatype.nexus.security.config.CUserRoleMapping;
import org.sonatype.nexus.security.config.SecurityConfigurationManager;
import org.sonatype.nexus.security.realm.RealmManager;
import org.sonatype.nexus.security.role.RoleIdentifier;
import org.sonatype.nexus.security.user.UserNotFoundException;
import org.sonatype.nexus.testdb.DataSessionRule;

import org.apache.shiro.subject.SimplePrincipalCollection;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.util.ThreadContext;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The rules of administration, with real settings and accounts in a real database.
 */
public class OidcAdministrationTest
{
  private static final String ISSUER = "https://idp.example.com";

  @Rule
  public DataSessionRule sessionRule =
      new DataSessionRule().access(OidcIdentityDAO.class).access(OidcSettingsDAO.class).access(OidcEventDAO.class);

  private final EventManager eventManager = mock(EventManager.class);

  private final SecurityConfigurationManager security = mock(SecurityConfigurationManager.class);

  private final SecuritySystem securitySystem = mock(SecuritySystem.class);

  private final RealmManager realmManager = mock(RealmManager.class);

  private final OidcSessions sessions = mock(OidcSessions.class);

  private final OidcTokens tokens = mock(OidcTokens.class);

  private final AuditRecorder auditRecorder = mock(AuditRecorder.class);

  private final Map<String, String> secretsById = new HashMap<>();

  private final CUser localAdmin = mock(CUser.class);

  private OidcIdentityStore store;

  private OidcSettings settings;

  private OidcAdministration administration;

  private OidcAudit audit;

  @Before
  public void setUp() {
    signedInAs("admin", "NexusAuthenticatingRealm");
    when(security.readRoles(anyCollection())).thenAnswer(call -> Set.copyOf(call.getArgument(0)).stream()
        .map(String.class::cast)
        .filter(Set.of("nx-admin", "user-manager", "dev", "reader")::contains)
        .map(id -> {
          CRole role = mock(CRole.class);
          when(role.getId()).thenReturn(id);
          return role;
        })
        .toList());
    when(localAdmin.getId()).thenReturn("admin");
    status(CUser.STATUS_ACTIVE);
    when(security.listUsers()).thenReturn(List.of(localAdmin));
    CUserRoleMapping adminMapping = roleMapping("admin", "default", "nx-admin");
    CUserRoleMapping direct = roleMapping("alice", "OAuth2", "reader");
    when(security.listUserRoleMappings()).thenReturn(List.of(adminMapping, direct));
    when(auditRecorder.isEnabled()).thenReturn(true);

    store = new OidcIdentityStore(sessionRule);
    store.setDependencies(eventManager);
    OidcSettingsStore settingsStore = new OidcSettingsStore(sessionRule);
    settingsStore.setDependencies(eventManager);
    OidcEventStore eventStore = new OidcEventStore(sessionRule);
    eventStore.setDependencies(eventManager);
    settings = new OidcSettings(name -> null, settingsStore, secrets(), eventManager);
    OidcRoles roles = new OidcRoles(settings, security, TestSettings.ADMIN_ROLES);
    OidcAccounts accounts =
        new OidcAccounts(store, roles, List::of, mock(AnonymousManager.class), eventManager, sessions);
    InitiatorProvider initiator = () -> "admin/127.0.0.1";
    audit = new OidcAudit(eventStore, initiator);
    audit.setAuditRecorder(auditRecorder);
    administration =
        new OidcAdministration(settings, accounts, roles, sessions, tokens, audit, realmManager, securitySystem);

    administration.saveSettings(valid(), "s3cr3t");
    administration.mapGroup("admins", List.of("nx-admin"), true);
    administration.mapGroup("devs", List.of("dev"), false);
    account("alice", "devs");
    account("bob", "devs", "readers");
    account("carol", "other");
    clearInvocations(realmManager, sessions, auditRecorder);
  }

  @After
  public void tearDown() {
    ThreadContext.unbindSubject();
  }

  @Test
  public void enablingActivatesTheRealmsItNeeds() {
    administration.saveSettings(valid(), null);

    verify(realmManager).enableRealm(OidcRealm.NAME);
    verify(realmManager).enableRealm("NexusAuthenticatingRealm");
  }

  @Test
  public void cannotBeEnabledWithoutALocalAdministratorAsAWayBackIn() {
    status(CUser.STATUS_DISABLED);

    assertRefused("enabled", () -> administration.saveSettings(valid(), null));

    // switching off must always be possible
    OidcSettingsData off = valid();
    off.setEnabled(false);
    administration.saveSettings(off, null);
    assertThat(settings.isEnabled()).isFalse();
  }

  @Test
  public void anAdministratorYetToChooseAPasswordIsAWayBackInToo() {
    status(CUser.STATUS_CHANGE_PASSWORD);

    administration.saveSettings(valid(), null);

    assertThat(settings.isEnabled()).isTrue();
  }

  private void status(final String status) {
    when(localAdmin.getStatus()).thenReturn(status);
    when(localAdmin.isActive()).thenReturn(!CUser.STATUS_DISABLED.equals(status));
  }

  @Test
  public void everyChangeEndsSessionsOfThoseWhoLoseAccess() {
    OidcSettingsData off = valid();
    off.setEnabled(false);
    administration.saveSettings(off, null);
    verify(sessions).endWithoutAccess(any());

    clearInvocations(sessions);
    administration.mapGroup("devs", List.of(), false);
    verify(sessions).endWithoutAccess(any());
  }

  @Test
  public void settingsChangesAreAuditedWithoutTheSecret() {
    OidcSettingsData changed = valid();
    changed.setClientId("other-client");

    administration.saveSettings(changed, "n3w-s3cr3t");

    AuditData data = lastAudit();
    assertThat(data.getDomain()).isEqualTo("security.sso");
    assertThat(data.getAttributes()).containsEntry("clientId", "nexus -> other-client")
        .containsEntry("clientSecret", "replaced");
    assertThat(data.getAttributes().toString()).doesNotContain("s3cr3t");
  }

  @Test
  public void onlyExistingRolesCanBeMapped() {
    assertRefused("roles", () -> administration.mapGroup("devs", List.of("dev", "no-such-role"), true));
    assertRefused("group", () -> administration.mapGroup(" ", List.of("dev"), true));

    assertThat(settings.data().getGroupRoles().get("devs")).containsExactly("dev");
  }

  @Test
  public void givingOrTakingAdministratorRightsNeedsConfirmation() {
    assertRefused("confirmed", () -> administration.mapGroup("devs", List.of("nx-admin"), false));
    assertRefused("confirmed", () -> administration.mapGroup("devs", List.of("user-manager"), false));
    assertRefused("confirmed", () -> administration.mapGroup("admins", List.of(), false));
    assertRefused("confirmed", () -> administration.setAssignedRoles("alice", Set.of("nx-admin"), false));
    assertThat(settings.data().getGroupRoles()).containsOnlyKeys("admins", "devs");
    verifyNoInteractions(securitySystem);

    administration.mapGroup("devs", List.of("nx-admin"), true);
    assertThat(settings.data().getGroupRoles().get("devs")).containsExactly("nx-admin");
  }

  @Test
  public void aMappingOfADeletedRoleCanBeRemovedAndIsMarked() {
    settings.mapGroup("stale", List.of("deleted-role"));

    assertThat(administration.mappings()).filteredOn(mapping -> mapping.group().equals("stale"))
        .singleElement()
        .satisfies(mapping -> assertThat(mapping.roles().get(0).exists()).isFalse());
    administration.mapGroup("stale", List.of(), false);
    assertThat(settings.data().getGroupRoles()).doesNotContainKey("stale");
  }

  @Test
  public void aPreviewTellsWhoGainsAndWhoLoses() {
    MappingPreview preview = administration.previewMapping("devs", List.of("reader", "nx-admin"));
    assertThat(preview.replaces()).containsExactly("dev");
    assertThat(preview.needsConfirmation()).isTrue();
    assertThat(preview.users()).containsExactlyInAnyOrder(
        new AffectedUser("alice", Set.of("reader", "nx-admin"), Set.of("dev"), false),
        new AffectedUser("bob", Set.of("reader", "nx-admin"), Set.of("dev"), false));

    assertThat(administration.previewMapping("devs", List.of()).users()).extracting(AffectedUser::losesAccess)
        .containsExactly(true, true);
    assertThat(administration.previewMapping("devs", List.of("dev")).users()).isEmpty();
    // carol has had this group all along
    assertThat(administration.previewMapping("other", List.of("dev")).users()).extracting(AffectedUser::userId)
        .containsExactly("carol");
    // nothing has changed
    assertThat(settings.data().getGroupRoles()).containsOnlyKeys("admins", "devs");
  }

  @Test
  public void aPreviewWarnsAnAdministratorWhoWouldLoseTheirOwnAccess() {
    account("root", "admins");
    signedInAs("root", OidcRealm.NAME);
    assertThat(administration.previewMapping("admins", List.of()).affectsYou()).isTrue();

    signedInAs("root", "NexusAuthenticatingRealm");
    assertThat(administration.previewMapping("admins", List.of()).affectsYou()).isFalse();
  }

  @Test
  public void listsAccountsWithRolesFromGroupsAndAssignment() {
    UserPage page = administration.users(null, null, null, null, 1, 25);

    assertThat(page.total()).isEqualTo(3);
    assertThat(page.issuers()).containsExactly(ISSUER);
    assertThat(page.users()).extracting(UserSummary::userId).containsExactly("alice", "bob", "carol");
    assertThat(page.users()).extracting(UserSummary::status).containsExactly("active", "active", "no-access");
    assertThat(page.users().get(0).roles()).containsExactly("dev", "reader");
    assertThat(page.users().get(1).groups()).containsExactly("devs", "readers");
    // recognisable, but not the identifier itself
    assertThat(page.users().get(0).subject()).isEqualTo("subj\u2026lice");
  }

  @Test
  public void searchesFiltersAndPages() throws Exception {
    administration.setEnabled("bob", false);

    assertThat(find("BOB@", null, null, null)).containsExactly("bob");
    assertThat(find("test", null, null, null)).containsExactly("alice", "bob", "carol");
    assertThat(find(null, "disabled", null, null)).containsExactly("bob");
    assertThat(find(null, "active", null, null)).containsExactly("alice");
    assertThat(find(null, null, "reader", null)).containsExactly("alice");
    assertThat(find(null, null, null, "https://other.example.com")).isEmpty();

    UserPage second = administration.users(null, null, null, null, 2, 2);
    assertThat(second.users()).extracting(UserSummary::userId).containsExactly("carol");
    assertThat(second.total()).isEqualTo(3);
    assertThat(administration.users(null, null, null, null, Integer.MAX_VALUE, 100).users()).isEmpty();
  }

  @Test
  public void showsWhatAUserMayDoAndWhy() {
    when(sessions.countOf("alice")).thenReturn(2);

    UserDetails alice = administration.user("alice").orElseThrow();

    assertThat(alice.groupRoles()).containsExactly("dev");
    assertThat(alice.assignedRoles()).containsExactly("reader");
    assertThat(alice.permissions()).hasSize(2);
    assertThat(alice.sessions()).isEqualTo(2);
    assertThat(administration.user("nobody")).isEmpty();
  }

  @Test
  public void disablingEndsSessionsAndIsRecorded() throws Exception {
    administration.setEnabled("alice", false);

    verify(sessions).endAllOf(eq("alice"), anyString());
    UserDetails alice = administration.user("alice").orElseThrow();
    assertThat(alice.user().status()).isEqualTo("disabled");
    assertThat(alice.groupRoles()).isEmpty();
    assertThat(alice.events()).singleElement().satisfies(event -> {
      assertThat(event.type()).isEqualTo("disabled");
      assertThat(event.initiator()).isEqualTo("admin/127.0.0.1");
    });
    assertThatExceptionOfType(UserNotFoundException.class)
        .isThrownBy(() -> administration.setEnabled("nobody", false));
  }

  @Test
  public void nobodyDisablesOrDeletesTheirOwnAccount() throws Exception {
    signedInAs("alice", OidcRealm.NAME);
    assertRefused("enabled", () -> administration.setEnabled("alice", false));
    assertRefused("userId", () -> administration.delete("alice"));
    verify(securitySystem, never()).deleteUser(any(), any());

    // a local user of the same name is somebody else
    signedInAs("alice", "NexusAuthenticatingRealm");
    administration.setEnabled("alice", false);
  }

  @Test
  public void assignsRolesOnTopOfThoseFromGroups() throws Exception {
    administration.setAssignedRoles("alice", Set.of("dev"), false);

    verify(securitySystem).setUsersRoles("alice", "OAuth2", Set.of(new RoleIdentifier("default", "dev")));
    assertRefused("roles", () -> administration.setAssignedRoles("alice", Set.of("no-such-role"), true));
    assertThatExceptionOfType(UserNotFoundException.class)
        .isThrownBy(() -> administration.setAssignedRoles("nobody", Set.of("dev"), true));
  }

  @Test
  public void assignedRolesAloneDoNotLetAnyoneIn() {
    CUserRoleMapping direct = roleMapping("carol", "OAuth2", "nx-admin");
    when(security.listUserRoleMappings()).thenReturn(List.of(direct));

    assertThat(find(null, "no-access", null, null)).containsExactly("carol");
  }

  @Test
  public void anAdministratorCanRevokeATokenButNeverSeesIt() throws Exception {
    when(tokens.revoke("alice")).thenReturn(true);

    administration.revokeToken("alice");

    verify(tokens).revoke("alice");
    assertThat(administration.user("alice").orElseThrow().events()).extracting(SsoApi.Event::type)
        .containsExactly("token revoked");
  }

  @Test
  public void onlyTheLatestEventsAreKept() {
    for (int i = 1; i <= OidcEventStore.KEPT_PER_USER + 10; i++) {
      audit.user("login", "alice", Map.of("number", i));
    }
    audit.user("login", "bob", Map.of());

    assertThat(audit.of("alice")).hasSizeBetween(OidcEventStore.KEPT_PER_USER, OidcEventStore.KEPT_PER_USER)
        .first()
        .satisfies(event -> assertThat(event.getDetail()).isEqualTo("number: 60"));
    assertThat(audit.of("bob")).hasSize(1);
  }

  private List<String> find(final String search, final String status, final String role, final String issuer) {
    return administration.users(search, status, role, issuer, 1, 25).users().stream().map(UserSummary::userId).toList();
  }

  private AuditData lastAudit() {
    ArgumentCaptor<AuditData> data = ArgumentCaptor.forClass(AuditData.class);
    verify(auditRecorder, atLeastOnce()).record(data.capture());
    return data.getValue();
  }

  private interface Action
  {
    void run() throws Exception;
  }

  private static void assertRefused(final String field, final Action action) {
    assertThatExceptionOfType(InvalidSettingException.class).isThrownBy(action::run)
        .satisfies(e -> assertThat(e.field()).isEqualTo(field));
  }

  private static void signedInAs(final String userId, final String realm) {
    Subject subject = mock(Subject.class);
    when(subject.getPrincipal()).thenReturn(userId);
    when(subject.getPrincipals()).thenReturn(new SimplePrincipalCollection(userId, realm));
    ThreadContext.bind(subject);
  }

  private void account(final String userId, final String... groups) {
    OidcIdentityData account = new OidcIdentityData();
    account.setUserId(userId);
    account.setIssuer(ISSUER);
    account.setSubject("subject-of-" + userId);
    account.setFirstName("Test");
    account.setEmail(userId + "@example.com");
    account.setGroupNames(Set.of(groups));
    account.setCreated(OffsetDateTime.now());
    store.create(account);
  }

  private static CUserRoleMapping roleMapping(final String userId, final String source, final String... roles) {
    CUserRoleMapping mapping = mock(CUserRoleMapping.class);
    when(mapping.getUserId()).thenReturn(userId);
    when(mapping.getSource()).thenReturn(source);
    when(mapping.getRoles()).thenReturn(Set.of(roles));
    return mapping;
  }

  private SecretsService secrets() {
    SecretsService secrets = mock(SecretsService.class);
    when(secrets.encrypt(any(), any(), any())).thenAnswer(call -> {
      String id = "_" + (secretsById.size() + 1);
      secretsById.put(id, new String(call.<char[]>getArgument(1)));
      Secret secret = mock(Secret.class);
      when(secret.getId()).thenReturn(id);
      return secret;
    });
    return secrets;
  }

  private static OidcSettingsData valid() {
    OidcSettingsData data = new OidcSettingsData();
    data.setEnabled(true);
    data.setIssuer(ISSUER);
    data.setClientId("nexus");
    data.setRedirectUri("https://nexus.example.com/oidc/callback");
    return data;
  }
}
