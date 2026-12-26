# Architecture

Parts marked *(planned)* do not exist yet; see [TASKS.md](TASKS.md).

## Overview

```
Browser --/oidc/login----> OidcServlet --redirect--> identity provider
Browser --/oidc/callback-> OidcServlet -> OidcClient (code, PKCE, ID token) -> OidcAccounts (who may enter)
                                       -> Shiro login with OidcRealm -> Nexus session
Browser --REST-----------> SSO administration resources (planned) -> settings, accounts, mappings, sessions
Maven, curl --Basic------> download token realm (planned) -> OidcRealm for permissions
```

## Module `nexus-oauth2-plugin`

| Part | Classes |
|---|---|
| Protocol | `OidcClient`, `ApacheHttpSender`, `UnloggedConnections`, `PendingLogin`, `PendingLoginStore` |
| Settings | `OidcSettings`, `OidcConfiguration`, `ConditionalOnOidcAvailable`; database store *(planned)* |
| Accounts | `OidcAccounts`, `OidcIdentity*`, `OidcUserManager` |
| Authorisation | `OidcRealm`, `OidcDefaultRoleExemption` |
| Sessions | `OidcSessions`, `OidcSafeguards` |
| Web | `OidcServlet`, `OidcFilterChainConfiguration`, `OidcStateContributor` |
| Administration API, diagnostics, tokens | *(planned)* |

## Nexus extension points used

Shiro realm, `UserManager`, `DefaultRoleExemption`, `StateContributor`, `FilterChain` bean, `HttpClientManager`,
`ManagedLifecycle`, `PeriodicJobService`, MyBatis `DataAccess`. *(planned)*: `SecretsService`, `ApiKeyService`,
`AuditRecorder`, Siesta REST resources.

## Persistence

`oidc_identity`: Nexus username (primary key), issuer and subject (unique together), name, email, mapped groups.
*(planned)*: status, creation and last login time; tables for settings and group mappings.
Roles assigned by an administrator stay in the Nexus table for user role mappings, under source `OAuth2`.

## Upstream files changed

| File | Change |
|---|---|
| `public/common/components/security/pom.xml`, `public/common/components/pom.xml`, `public/selfhosted/assemblies/nexus-repository-core/pom.xml` | Register the module |
| `nexus-jetty-log` `NexusRepositoryRequestLog` | Drops parameters of `/oidc/callback` |
| `nexus-logging` `MaskingMessageConverter` | Masks the same address in `nexus.log` |
