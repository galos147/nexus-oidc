# Architecture

## Overview

```
Browser --/oidc/login----> OidcServlet --redirect--> identity provider
Browser --/oidc/callback-> OidcServlet -> OidcClient (code, PKCE, ID token) -> OidcAccounts (who may enter)
                                       -> Shiro login with OidcRealm -> Nexus session
Browser --/oidc/logout---> OidcServlet --redirect--> provider, after the Nexus session has ended
Browser --REST-----------> SsoAdministrationResource -> OidcAdministration -> settings, accounts, roles, sessions
                           SsoTokenResource (own token only) -> OidcTokens
Maven, curl --Basic------> OidcRealm, for /repository only -> OidcTokens
```

## Module `nexus-oauth2-plugin`

| Part | Classes |
|---|---|
| Protocol | `OidcClient`, `OidcClientFactory`, `ApacheHttpSender`, `UnloggedConnections`, `PendingLogin`, `PendingLoginStore` |
| Settings | `OidcSettings` (current settings, saving), `OidcSettingsStore`, `OidcConfiguration` (validated, immutable) |
| Accounts | `OidcAccounts`, `OidcIdentity*`, `OidcUserManager` |
| Authorisation | `OidcRoles` (the only place where groups become roles), `OidcRealm`, `OidcDefaultRoleExemption` |
| Sessions | `OidcSessions`, `OidcSafeguards` (sweep every 30 seconds: lifetime, lost access) |
| Tokens | `OidcTokens`, `SsoTokenResource` |
| Administration | `OidcAdministration` (rules), `SsoAdministrationResource` (REST), `SsoApi` (messages) |
| Observation | `OidcDiagnostics`, `OidcAudit`, `OidcEventStore` |
| Web | `OidcServlet`, `OidcFilterChainConfiguration`, `OidcStateContributor` |
| Availability | `ConditionalOnOidcAvailable`, `OidcAvailability` |

## Who may do what

`OidcRoles.of(account)` answers every question about access: sign-in, permissions, tokens, sweep and UI. It gives the
roles mapped from the account's groups, provided that SSO is on, the account is enabled, it belongs to the current
issuer, and the roles exist. No roles means no access. Roles assigned to a user directly come on top through Nexus' own
role mapping, but never let anybody in by themselves.

## Changing settings at runtime

`OidcSettings` reads the stored row, or the properties while there is none. The servlet notices a changed configuration
by identity, builds a new client and voids pending sign-ins. After each change, sessions without access are ended.

## REST API for the UI

Internal, below `/service/rest/internal/ui/`. All of `sso/` requires `nexus:*`; changes need the anti-CSRF token.

| Path | Methods |
|---|---|
| `sso/settings`, `sso/settings/test` | GET, PUT; POST |
| `sso/diagnostics` | GET |
| `sso/mappings`, `sso/mappings/preview` | GET, PUT; POST |
| `sso/users`, `sso/users/{id}` | GET; GET, DELETE |
| `sso/users/{id}/status`, `roles`, `sessions`, `token` | PUT; PUT; DELETE; DELETE |
| `sso-token` | GET, POST, DELETE, always for the signed-in SSO user |

## User interface

`nexus-coreui-plugin`: `components/pages/admin/SingleSignOn` and `components/pages/user/DownloadToken`, built from the
components of the classic UI and registered in the routes of both user interfaces, so there is one implementation. The
state values `ssoAdministration` and `ssoDownloadToken` hide them where they do not apply; the server decides by itself.

## Nexus extension points used

Shiro realm, `UserManager`, `DefaultRoleExemption`, `StateContributor`, `FilterChain` bean, `HttpClientManager`,
`ManagedLifecycle`, `PeriodicJobService`, MyBatis `DataAccess`, `SecretsService`, `ApiKeyService` with an
`ApiKeyFactory`, `AuditRecorder`, REST `Resource`.

## Persistence

| Table | Content |
|---|---|
| `oidc_settings` | One row: settings, group mappings, and the ID under which `SecretsService` keeps the client secret |
| `oidc_identity` | Username (primary key), issuer and subject (unique together), name, email, groups, enabled, created, last login |
| `oidc_event` | The 50 latest events of each user |

Assigned roles stay in Nexus' role mappings under source `OAuth2`, tokens in its API keys under domain `OidcToken`.

## Upstream files changed

| File | Change |
|---|---|
| `security/pom.xml`, `components/pom.xml`, `nexus-repository-core/pom.xml` | Register the module |
| `nexus-jetty-log` `NexusRepositoryRequestLog` | Drops parameters of `/oidc/callback` |
| `nexus-logging` `MaskingMessageConverter` | Masks the same address in `nexus.log` |
| `nexus-rapture` `NX/controller/User.js`, `NX/app/PluginStrings.js` | Sign-out continues at the provider; message instead of a password prompt |
| `nexus-ui-plugin` `SsoLogin`, `LoginPageStrings`, `LoginAndUserMenu`, `settingsConfig` | Provider name on the button; menu entries |
| `nexus-coreui-plugin` routes, route names, `UIStrings`, `SettingsSidebar`, directory pages, `App` | Register the pages |
