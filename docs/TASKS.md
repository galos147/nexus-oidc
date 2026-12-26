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
| USER-001 | Account lifecycle | Completed | `OidcAccountsTest` (24), `OidcRealmTest`; end-to-end cases follow with API-001 |
| ROLE-001 | Group mappings and direct roles | Completed | `OidcAdministrationTest`, `OidcEffectivePermissionsTest` |
| SESSION-001 | Revoke on demand and on change | Completed | `OidcSessionsTest` (9), `OidcAdministrationTest` |
| API-001 | Administration REST API | Completed | `OidcAdministrationTest` (18), `SsoAdministrationResourceTest` (9); 401/403 end to end in TEST-004 |
| DIAG-001 | Diagnostics and connection test | Completed | `OidcDiagnosticsTest` (6) |
| UI-001 | Single Sign-On section | Pending | |
| UI-002 | Settings page | Pending | |
| UI-003 | User list | Pending | |
| UI-004 | User page | Pending | |
| UI-005 | Group mapping page | Pending | |
| UI-006 | Diagnostics page | Pending | |
| AUTH-001 | Login page and error messages | Pending | |
| AUTH-002 | Logout | Pending | |
| AUTH-003 | Actions that ask for the password | Pending | |
| TOKEN-001 | Download tokens | In Progress | |
| TEST-001 | Unit tests | In Progress | 147 in the OIDC module |
| TEST-002 | Security tests | In Progress | |
| TEST-003 | UI tests | Pending | |
| TEST-004 | End to end with Keycloak | In Progress | 17 of 17 pass on the clean build |
| TEST-005 | Regression | In Progress | 2026-12-26, after phase 1: clean build passes; 862 security, 81 UI shell, 147 OIDC, 17 end to end, 0 failures |
| DOC-001 | User and administrator guide | Pending | |
| DOC-002 | Architecture documentation | In Progress | |
| REL-001 | Repository check | Pending | |
| REL-002 | Release candidate | Pending | |
