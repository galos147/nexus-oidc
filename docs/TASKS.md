# Tasks

Single source of truth for status. Details and acceptance criteria: [IMPLEMENTATION_PLAN.md](IMPLEMENTATION_PLAN.md).
Status: Pending, In Progress, Blocked, Completed. A task is completed only with passing tests as evidence.

| ID | Task | Status | Evidence or next step |
|---|---|---|---|
| SEC-001 | Keep credentials out of logs | Completed | `noLogReveals*` end to end at default and TRACE level; `OidcServletTest`, request log tests |
| SEC-002 | Exempt SSO users from `DefaultRole` | Completed | `OidcEffectivePermissionsTest`, `theDefaultRoleReachesLocalUsersOnly` end to end |
| SEC-003 | Identity rules | Completed | `OidcAccountsTest`, `changedNameAndEmailNeverReachAnotherAccount` end to end |
| SEC-004 | Session limit and revocation | Completed | `OidcSessionsTest`, three end-to-end cases; restart recovery checked by hand. Local disabling follows in USER-001 |
| SEC-005 | Protocol review | Completed | `OidcClientTest` (44), `OidcServletTest`, `PendingLoginStoreTest`; table in SECURITY.md |
| CONF-001 | Stored settings, changed at runtime | Completed | `OidcSettingsTest` (12), `OidcConfigurationTest` (39) |
| CONF-002 | Refuse unsupported deployment modes | Completed | `OidcAvailabilityTest` (3) |
| USER-001 | Account lifecycle | Completed | `OidcAccountsTest` (25), `OidcRealmTest`; `aDisabledUserIsOutAtOnceAndStaysOut` end to end |
| ROLE-001 | Group mappings and direct roles | Completed | `OidcAdministrationTest`, `OidcEffectivePermissionsTest` |
| SESSION-001 | Revoke on demand and on change | Completed | `OidcSessionsTest` (9), `OidcAdministrationTest` |
| API-001 | Administration REST API | Completed | `OidcAdministrationTest` (19), `SsoAdministrationResourceTest` (9); `onlyAdministratorsGetIn` end to end |
| DIAG-001 | Diagnostics and connection test | Completed | `OidcDiagnosticsTest` (6) |
| UI-001 | Single Sign-On section | Completed | `ssoRoutes.test.jsx`; both interfaces checked in Chrome |
| UI-002 | Settings page | Completed | `SingleSignOn.test.jsx`; `settingsAreSavedWithoutEverShowingTheSecret` end to end |
| UI-003 | User list | Completed | `SingleSignOn.test.jsx`; checked in Chrome |
| UI-004 | User page | Completed | `SingleSignOn.test.jsx`; `aDisabledUserIsOutAtOnceAndStaysOut`, `assignedRolesTakeEffectInAnOpenSession` end to end |
| UI-005 | Group mapping page | Completed | `SingleSignOn.test.jsx`; `aChangedMappingAppliesToThoseWhoAreSignedIn` end to end |
| UI-006 | Diagnostics page | Completed | `SingleSignOn.test.jsx`; checked in Chrome |
| AUTH-001 | Login page and error messages | Completed | `SsoLogin.test.jsx`, `OidcServletTest`; `aCancelledLoginIsExplainedAndShowsUpInDiagnostics` end to end |
| AUTH-002 | Logout | Completed | `OidcServletTest`; `logoutContinuesAtTheProviderWhenAskedTo` end to end |
| AUTH-003 | Actions that ask for the password | Completed | Explained to SSO users, nothing bypassed; the message itself has no automated test |
| TOKEN-001 | Download tokens | Completed | `OidcTokensTest`, `DownloadToken.test.jsx`; `aTokenDownloadsAndDoesNothingElse`, `aReplacedOrRevokedTokenStopsWorking` end to end |
| TEST-001 | Unit tests | Completed | 282 in the OIDC module |
| TEST-002 | Security tests | Completed | Every threat in SECURITY.md names a test, and each of them passes |
| TEST-003 | UI tests | Completed | 26 new tests, 2142 in the classic UI, 14 604 in the shared UI |
| TEST-004 | End to end with Keycloak | Completed | 32 of 32 pass on the final build; [TEST_REPORT.md](TEST_REPORT.md) |
| TEST-005 | Regression | Completed | No failure caused by this fork; 9 upstream UI tests fail as they do without it; [TEST_REPORT.md](TEST_REPORT.md) |
| DOC-001 | User and administrator guide | Completed | [Guide](../public/common/components/security/nexus-oauth2-plugin/README.md), [INSTALLATION.md](INSTALLATION.md) |
| DOC-002 | Architecture documentation | Completed | [ARCHITECTURE.md](ARCHITECTURE.md), [SECURITY.md](SECURITY.md) |
| REL-001 | Repository check | Completed | No real credential in any commit; licence headers complete; [THIRD_PARTY.md](THIRD_PARTY.md); `yarn.lock` added so that a clone builds |
| REL-002 | Release candidate | Completed | [RELEASE_NOTES.md](RELEASE_NOTES.md), [CHANGELOG.md](CHANGELOG.md) |
| DOCKER-001 | Docker repositories: hosted, proxy, group | Completed | [Guide](../public/common/components/formats/nexus-repository-docker/README.md); 63 unit tests, `aTokenWorksWithDockerToo` end to end, OCI conformance; [TEST_REPORT.md](TEST_REPORT.md) |
