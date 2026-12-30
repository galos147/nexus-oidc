# Architecture

## Overview

```
Browser --/oidc/login----> OidcServlet --redirect--> identity provider
Browser --/oidc/callback-> OidcServlet -> OidcClient (code, PKCE, ID token) -> OidcAccounts (who may enter)
                                       -> Shiro login with OidcRealm -> Nexus session
Browser --/oidc/logout---> OidcServlet --redirect--> provider, after the Nexus session has ended
Browser --REST-----------> SsoAdministrationResource -> OidcAdministration -> settings, accounts, roles, sessions
                           SsoTokenResource (own token only) -> OidcTokens
Maven, curl, docker -----> OidcRealm, for /repository and /v2 only -> OidcTokens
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

## Module `nexus-repository-docker`

| Part | Classes |
|---|---|
| Web | `DockerServlet` (`/v2/*`; finds the repository by port or path), `DockerPortFilter`, `DockerConnectorFacet`, `ConnectorRegistrarImpl` in `nexus-spring` |
| Login | `DockerTokenFilter`, `DockerTokens`, `DockerChallenge`, `DockerSecurityFacet` |
| Protocol | `DockerPath`, `DockerDigest`, `DockerManifest`, `DockerException`, `DockerHandler`, `DockerProxyHandler`, `DockerGroupHandler` |
| Content | `DockerContentFacet` (all rules about what is stored and who refers to it), `DockerUploads`, `DockerMaintenanceFacet` |
| Other registries | `DockerProxyFacet`, `DockerUpstream` (login, redirects), `DockerHttpClientStrategy` |
| Management | `rest/*`, `DockerDeleteUnusedTask`, `DockerSearchMappings`, `DockerCleanupPolicyConfiguration`, `DockerRestoreBlobStrategy` |

A tag is a component with a copy of the manifest as its asset. The manifest is stored once more under its digest. A layer is
stored once per repository, under `/v2/-/blobs/<digest>`, which no image can be called. The table `docker_reference` says
which image refers to which content, and through what: the digest of a manifest, `upload`, or `upstream` in a proxy.

Pushes share a lock for each repository; whatever takes content out of use needs it alone, for one item at a time.

## Who may do what

`OidcRoles.of(account)` answers every question about access: login, permissions, tokens, sweep and UI. It gives the
roles mapped from the account's groups, provided that SSO is on, the account is enabled, it belongs to the current
issuer, and the roles exist. No roles means no access. Roles assigned to a user directly come on top through Nexus' own
role mapping, but never let anybody in by themselves.

## Changing settings at runtime

`OidcSettings` reads the stored row, or the properties while there is none. The servlet notices a changed configuration
by identity, builds a new client and voids pending logins. After each change, sessions without access are ended.

## REST API for the UI

Internal, below `/service/rest/internal/ui/`. All of `sso/` requires `nexus:*`; changes need the anti-CSRF token.

| Path | Methods |
|---|---|
| `sso/settings`, `sso/settings/test` | GET, PUT; POST |
| `sso/diagnostics` | GET |
| `sso/mappings`, `sso/mappings/preview` | GET, PUT; POST |
| `sso/users`, `sso/users/{id}` | GET; GET, DELETE |
| `sso/users/{id}/status`, `roles`, `sessions`, `token` | PUT; PUT; DELETE; DELETE |
| `sso-token` | GET, POST, DELETE, always for the logged-in SSO user |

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
| `nexus-rapture` `NX/controller/User.js`, `NX/app/PluginStrings.js` | Logout continues at the provider; message instead of a password prompt |
| `nexus-ui-plugin` `SsoLogin`, `LoginPageStrings`, `LoginAndUserMenu`, `settingsConfig` | Provider name on the button; menu entries |
| `formats/pom.xml` | Registers the Docker module |
| `nexus-spring` `bootstrap/jetty/ConnectorRegistrarImpl` | New: the missing implementation of an interface of upstream |
| `nexus-repository-httpbridge` `HttpResponseSenderSelector` | Public, for the Docker servlet |
| `nexus-coreui-plugin` Docker forms and search, `nexus-ui-plugin` `DockerFacet`, `searchFilters`, `taskFieldMetadata`, `GAOverviewTab` | Only what is supported. The classic UI has two versions of its forms: ExtJS, and React with `nexus.react.repositories` |
| `nexus-coreui-plugin` routes, route names, `UIStrings`, `SettingsSidebar`, directory pages, `App` | Register the pages |
