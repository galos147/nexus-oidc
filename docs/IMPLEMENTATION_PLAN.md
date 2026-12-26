# Native OIDC for Nexus Repository: implementation plan

Fork release target: `1.0.0-rc1`. Upstream baseline: `3.98.1-01` (`d6bddd21d9`). Branch: `feature/native-oidc`.
Status of every task: [TASKS.md](TASKS.md), the single source of truth. Design: [ARCHITECTURE.md](ARCHITECTURE.md).
Threats and rules: [SECURITY.md](SECURITY.md). Release gate: [RELEASE_CHECKLIST.md](RELEASE_CHECKLIST.md).

Paths: `M` = `public/common/components/security/nexus-oauth2-plugin`, `UI` =
`public/common/components/nexus-coreui-plugin/src/frontend/src`, `NUI` = `public/common/components/nexus-ui-plugin/src/frontend/src`.

## Decisions

| # | Decision | Reason |
|---|---|---|
| D1 | One module, `nexus-oauth2-plugin`, holds all server code | Isolated from upstream, easy to rebase |
| D2 | Settings and group mappings move to the database; `nexus.properties` stays as the initial source until the first save in the UI | The UI must change them without a restart |
| D3 | Client secret goes to `SecretsService`; the API only says whether one is set | Existing encrypted storage, never returned |
| D4 | Server-side sessions only; the module stays off, with a logged reason, in JWT or clustered mode | Revocation relies on the session store |
| D5 | Effective roles = roles mapped from groups + roles assigned by an administrator. `DefaultRole` never applies | Every permission is explicit |
| D6 | A user without any mapped group is refused, even with directly assigned roles | Fail closed; the provider stays in control of who gets in |
| D7 | Accounts are never linked automatically. "Linking" is limited to an administrator deleting an SSO account so that it can be created anew | Avoids account takeover |
| D8 | SSO pages are new. The existing `OAuth 2.0` and `User Tokens` pages are gated to the Pro edition and licence and are left alone | Must not bypass licensing |
| D11 | All of SSO administration requires `nexus:*` | Whoever may choose the provider or a mapping can make themselves administrator |
| D12 | All groups of the latest login are stored, mapped or not | Shows an administrator who a new mapping would affect |
| D13 | Settings and mappings share one database row | They always change together |
| D9 | Download tokens reuse `ApiKeyService`, work for repository content only, and expire | Existing storage and clean-up; least privilege |
| D10 | The fork version lives in `docs/` and `CHANGELOG`; Maven versions stay `3.98.1-01` | Upstream version must not change |

## Phases and tasks

Complexity: S small, M medium, L large. "After" lists dependencies.

### Phase 1: security hardening

| ID | Task | Size | After | Files | Acceptance criteria and tests |
|---|---|---|---|---|---|
| SEC-001 | Keep credentials out of logs | M | - | `nexus-jetty-log`, `nexus-logging`, `M` (`UnloggedConnections`, `OidcServlet`) | No code, token or secret in any log, also at TRACE; callback requests still logged. Unit and end-to-end log searches |
| SEC-002 | Exempt SSO users from `DefaultRole` | S | - | `OidcDefaultRoleExemption` | Local users keep it, SSO users never get it. `OidcEffectivePermissionsTest`, end to end |
| SEC-003 | Identity rules | S | - | `OidcAccounts` | Negative tests for email, rename, collision, race, failing lookup |
| SEC-004 | Session limit and revocation | M | - | `OidcSessions`, `OidcSafeguards` | Refusal ends sessions; maximum lifetime enforced even in constant use |
| SEC-005 | Protocol review | S | SEC-001 | `OidcClient`, `PendingLoginStore` | Each item in SECURITY.md names its test; missing tests added |

### Phase 2 and 3: server side for administration

| ID | Task | Size | After | Files | Acceptance criteria and tests |
|---|---|---|---|---|---|
| CONF-001 | Stored settings, changed at runtime | L | SEC-005 | `OidcSettings`, new store and DAO | Invalid settings cannot be enabled; secret only in `SecretsService`; running logins see one consistent version; properties still work. Unit and database tests |
| CONF-002 | Refuse unsupported deployment modes | S | CONF-001 | `ConditionalOnOidcAvailable` | JWT or clustered mode: endpoints absent, reason logged. Context test |
| USER-001 | Account lifecycle: status, created, last login | M | CONF-001 | `OidcIdentity*`, `OidcAccounts`, `OidcUserManager` | Disabling refuses logins and ends sessions at once; existing tables upgraded in place. Database tests |
| ROLE-001 | Group mappings and direct roles | M | CONF-001 | new mapping store, `OidcRealm` | Only existing roles can be mapped; effective roles as in D5; no claim grants a role by name. Escalation tests |
| SESSION-001 | Revoke on demand and on change | S | USER-001 | `OidcSessions` | Administrator can end sessions; role and mapping changes apply to open sessions at once |
| API-001 | Administration REST API | L | USER-001, ROLE-001 | `M/.../rest` | Permission checked on every operation; no secret in any response; paging and filters server side; changes audited. Resource tests, 401/403 end to end |
| DIAG-001 | Diagnostics and connection test | M | CONF-001 | `OidcDiagnostics` | Discovery, issuer and JWKS checked; last success and redacted errors shown |

### Phase 2: user interface

| ID | Task | Size | After | Files | Acceptance criteria and tests |
|---|---|---|---|---|---|
| UI-001 | `Security > Single Sign-On` section | M | API-001 | `UI/routerConfig`, `SettingsSidebar`, `NUI` settings menu | Visible to administrators only, in both Nexus UIs |
| UI-002 | Settings page | M | UI-001 | `UI/components/pages/admin/SingleSignOn` | Secret can be replaced, never shown; test button; server errors shown at the field |
| UI-003 | User list | M | UI-001 | same | Search, paging, filters by status, role, issuer; subject shortened |
| UI-004 | User page | L | UI-003 | same | Enable, disable, roles, effective permissions, sessions, audit events |
| UI-005 | Group mapping page | M | UI-001 | same | Add, edit, remove, test, affected users; warning and confirmation for administrator roles |
| UI-006 | Diagnostics page | S | DIAG-001, UI-001 | same | Shows DIAG-001 results, nothing sensitive |

### Phase 4: login lifecycle and tokens

| ID | Task | Size | After | Files | Acceptance criteria and tests |
|---|---|---|---|---|---|
| AUTH-001 | Login page and error messages | M | CONF-001 | `OidcServlet`, `NUI` `SsoLogin` | Provider name on the button; clear messages for cancelled, expired and refused logins without internal detail |
| AUTH-002 | Logout | M | CONF-001 | `OidcServlet` | Local logout unchanged; optional provider logout with a fixed return address |
| AUTH-003 | Actions that ask for the password | S | - | review, login pages | Each action listed; SSO users get an explanation instead of a failing form; nothing bypassed |
| TOKEN-001 | Download tokens for Maven, curl and similar clients | L | USER-001 | `M/.../token`, user page in `UI` | A signed-in SSO user creates and revokes their own token; it has the owner's permissions, on `/repository/**` only; expires; dies with the account; shown once. Unit and end-to-end tests with a real download |

### Phase 5: tests

| ID | Task | Size | After | Acceptance criteria |
|---|---|---|---|---|
| TEST-001 | Unit tests | M | with each task | Every server class above covered |
| TEST-002 | Security tests | M | API-001, TOKEN-001 | Each threat in SECURITY.md names a passing test |
| TEST-003 | UI tests | M | UI-006 | Jest tests for every page, including denied access |
| TEST-004 | End to end with Keycloak | L | all features | All flows of the brief pass on the real distribution |
| TEST-005 | Regression | M | TEST-004 | Clean build, security, UI and OIDC suites; exact results recorded in `docs/TEST_REPORT.md` |

### Phase 6: documentation and release

| ID | Task | Size | After | Acceptance criteria |
|---|---|---|---|---|
| DOC-001 | User and administrator guide | M | features | Every topic of the brief; steps tried out |
| DOC-002 | Architecture documentation | S | features | ARCHITECTURE.md describes what was built, not what was planned |
| REL-001 | Repository check | M | DOC-001 | Secret scan clean; licences and trademarks reviewed; only intended changes |
| REL-002 | Release candidate `1.0.0-rc1` | S | TEST-005, REL-001 | Changelog, notes, installation guide, test report, limitations. Nothing pushed or published |

## Risks

| Risk | Mitigation |
|---|---|
| Keycloak does not report disabled users | Maximum session lifetime, token expiry, local disable. No claim of immediate revocation |
| A wrong setting locks everyone out | Local login stays; restored at startup; settings validated before enabling |
| An SSO administrator disables the last local administrator | Guard in the SSO pages cannot cover the stock user page; reviewed in UI-004 and documented |
| Rebasing on a later Nexus | Few upstream files touched; each one listed in ARCHITECTURE.md |
| The release ships no `yarn.lock`, so UI builds are not reproducible | Decide in REL-001 whether to commit one |
| Two Nexus UIs exist side by side | Pages written once and registered in both |
