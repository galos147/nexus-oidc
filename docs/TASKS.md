# Tasks

Single source of truth for status. Details and acceptance criteria: [IMPLEMENTATION_PLAN.md](IMPLEMENTATION_PLAN.md).
Status: Pending, In Progress, Blocked, Completed. A task is completed only with passing tests as evidence.

| ID | Task | Status | Evidence or next step |
|---|---|---|---|
| SEC-001 | Keep credentials out of logs | In Progress | Committed, unit tests pass; end-to-end run on the clean build open |
| SEC-002 | Exempt SSO users from `DefaultRole` | In Progress | as above |
| SEC-003 | Identity rules | In Progress | as above |
| SEC-004 | Session limit and revocation | In Progress | as above; local disabling follows in USER-001 |
| SEC-005 | Protocol review | Pending | |
| CONF-001 | Stored settings, changed at runtime | Pending | |
| CONF-002 | Refuse unsupported deployment modes | Pending | |
| USER-001 | Account lifecycle | Pending | |
| ROLE-001 | Group mappings and direct roles | Pending | |
| SESSION-001 | Revoke on demand and on change | Pending | |
| API-001 | Administration REST API | Pending | |
| DIAG-001 | Diagnostics and connection test | Pending | |
| UI-001 | Single Sign-On section | Pending | |
| UI-002 | Settings page | Pending | |
| UI-003 | User list | Pending | |
| UI-004 | User page | Pending | |
| UI-005 | Group mapping page | Pending | |
| UI-006 | Diagnostics page | Pending | |
| AUTH-001 | Login page and error messages | Pending | |
| AUTH-002 | Logout | Pending | |
| AUTH-003 | Actions that ask for the password | Pending | |
| TOKEN-001 | Download tokens | Pending | |
| TEST-001 | Unit tests | In Progress | 147 in the OIDC module |
| TEST-002 | Security tests | In Progress | |
| TEST-003 | UI tests | Pending | |
| TEST-004 | End to end with Keycloak | In Progress | 17 cases written |
| TEST-005 | Regression | In Progress | Clean build running |
| DOC-001 | User and administrator guide | Pending | |
| DOC-002 | Architecture documentation | In Progress | |
| REL-001 | Repository check | Pending | |
| REL-002 | Release candidate | Pending | |
