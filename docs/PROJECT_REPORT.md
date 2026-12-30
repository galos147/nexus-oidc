# Project report: native OpenID Connect login for Nexus Repository

This document stands on its own. It describes the whole project for a reader, or an AI assistant, who knows nothing of
it yet.

- Repository: <https://github.com/galos147/nexus-oidc>, branch `feature/native-oidc` (default)
- Based on: Sonatype Nexus Repository Core 3.98.1-01, the open source edition (Java 25, Spring Boot, Apache Shiro,
  React). Unofficial fork, licence EPL 1.0
- Version of the fork: 1.0.0-rc5, 2026-12-30, as source; the published Docker image is 1.0.0-rc4
- Status: ready for a controlled internal pilot, not yet for production

## 1. Goal

The open source edition of Nexus Repository has no single sign-on. The goal was login through an external OpenID
Connect (OIDC) provider such as Keycloak, built into Nexus itself: no proxy such as oauth2-proxy or NGINX in front, no
separate administration application, local login unchanged, and a way for SSO users to download with Maven or curl.

## 2. What it does now

**For users**

- The login page has a button "Continue with <provider>" beside the local username and password form.
- SSO users have no password in Nexus. They create an **access token** in the user menu, and use it with their username
  in Maven, curl and other tools.
- Clear messages when a login is cancelled, has expired or is refused, with a reference number for the administrator.
- Logging out ends the Nexus session and, if the administrator wants it, offers to log out at the provider too.

**For administrators**, under *Security > Single Sign-On*, in both the classic and the new "Nexus One" interface:

- *Configuration*: switch SSO on or off, provider name, issuer, client ID and secret, redirect URI, scopes, claims,
  session and token lifetime, in sections, and a connection test with one clear answer. Changes work without a restart.
- *Users*: search, filters, paging; for each user the tabs *Overview*, *Roles* and *Activity*. Disable or
  enable, assign roles, end sessions, revoke the token, delete.
- *Group Mappings*: which provider group gets which Nexus roles, with a review of who gains or loses what.
- *Diagnostics*: eight checks (provider, issuer, signing keys, local administrator and so on) and recent failures.

**Local users**: the code of local login was not changed. SSO is off until an administrator enables it.

## 3. How a login works

1. The browser opens `/oidc/login`. Nexus creates state, nonce and a PKCE verifier, binds them to the browser with a
   short-lived cookie, and redirects to the provider.
2. The provider signs the person in and sends the browser to `/oidc/callback` with a code.
3. Nexus exchanges the code for tokens from server to server, and checks the ID token: signature with fixed algorithms,
   issuer, audience, expiry, nonce.
4. Nexus looks the account up by issuer and subject. It is created at the first login.
5. The groups of the person are translated into Nexus roles by the administrator's mappings. No mapped group, no access.
6. Nexus opens a normal session of its own. Provider tokens are not stored.

## 4. Permission rules

- Roles = roles mapped from groups + roles assigned to the user in Nexus.
- A person without a mapped group is refused, even with assigned roles.
- A group grants nothing by its name. A group called `nx-admin` gives no rights unless it is mapped.
- The Nexus capability *Default Role* does not apply to SSO users.
- Roles that make somebody an administrator, or let them become one (for example by running scripts), need an explicit
  confirmation.
- Only administrators (`nexus:*`) can use the SSO administration. The server checks this on every request.
- A person is recognised by issuer and subject, never by email or username. An SSO user can never take the name of a
  local user, and accounts are never linked automatically.

## 5. Access tokens

- One per user, 48 random bytes, prefix `nxsso_`, shown once. Lifetime 30 days by default, 0 to 365.
- Opens `/repository/` and, for Docker, `/v2/` only, with the owner's permissions. Not the UI, not the REST API.
- Stops at once when the account is disabled, deleted or loses access in Nexus.

```shell
curl -u alice:nxsso_... -O https://nexus.example.com/repository/maven-releases/org/example/app/1.0/app-1.0.jar
```

## 6. What was built

About 13 000 added lines including tests and documents, without the generated `yarn.lock`, in small commits.

**Server**, new module `public/common/components/security/nexus-oauth2-plugin`:

| Part | Main classes |
|---|---|
| OIDC protocol, with the library Nimbus oauth2-oidc-sdk | `OidcClient`, `PendingLoginStore`, `UnloggedConnections` |
| Login, callback and logout addresses | `OidcServlet` |
| Settings in the database, secret encrypted by Nexus | `OidcSettings`, `OidcConfiguration` |
| Accounts and permissions | `OidcAccounts`, `OidcRoles`, `OidcRealm`, `OidcUserManager` |
| Session limit and revocation | `OidcSessions`, `OidcSafeguards` |
| Access tokens | `OidcTokens`, `SsoTokenResource` |
| Administration, REST API, audit | `OidcAdministration`, `SsoAdministrationResource`, `OidcDiagnostics`, `OidcAudit` |

New database tables: `oidc_settings`, `oidc_identity`, `oidc_event`.

**User interface**, in `nexus-coreui-plugin`: `pages/admin/SingleSignOn` and `pages/user/DownloadToken`.

**Existing files changed**: 28, mostly by a few lines. They register the module, the pages and the menu entries, name
the provider on the login button, keep the callback address out of `request.log` and `nexus.log`, and make the logout
and password dialogs of the UI aware of SSO users. The list is in [ARCHITECTURE.md](ARCHITECTURE.md).

**Pages of the paid edition** (OAuth 2.0, SAML, User Tokens) were not touched or unlocked.

## 7. Security problems found on the way, and fixed

| Problem | Fix |
|---|---|
| The access log recorded the authorization code of each login | Parameters of the callback are removed from both logs |
| With debug logging on, the HTTP library wrote client secret, codes and tokens to the log | Connections that never log their content |
| A redirect by the provider could have sent the secret and code to another host | Redirects are not followed |
| *Default Role* gave SSO users more than their mapping | SSO users are exempt |
| Sessions lived on after access was withdrawn | Maximum lifetime, and sessions end on refusal, disabling and mapping changes |
| Local login could be switched off, which would lock everybody out | Reactivated at startup while SSO is on |
| A stored client secret could have been sent to a newly entered issuer | A new issuer needs a new secret |
| Roles able to run scripts were not recognised as leading to administrator rights | List corrected, 39 test cases |
| A user with a directly assigned role could not log in again | Fixed, unit and end-to-end test |
| SSO could not be enabled on a fresh installation | Fixed, unit and end-to-end test |
| SSO pages unreadable in the dark theme | Fixed, checked in the browser |

## 8. Tests

| Suite | Result |
|---|---|
| Clean build of a fresh clone from GitHub | passes |
| End to end: real Keycloak and the real, built Nexus | 32 of 32 |
| Unit tests of the new module | 284 of 284 |
| Security, default role, logging and UI shell modules of Nexus | 1049 of 1049 |
| Classic UI | 2149 passed, 0 failed, 3 skipped by upstream |
| Shared UI, for 1.0.0-rc1 | 14 604 passed, 9 failed, 2 skipped by upstream |

The 9 failures are in one upstream page this project does not touch, and occur in the original source too. Local login
with an unreachable provider was checked by script, not by an automated test. Details: [TEST_REPORT.md](TEST_REPORT.md).

## 9. Limitations and remaining risks

- **Somebody disabled at the provider only** keeps an open session for up to 8 hours and an access token for up to
  30 days. Both limits can be shortened. To shut somebody out at once, disable the account in Nexus as well.
- One Nexus node with server-side sessions. With JWT sessions the feature stays off.
- Tested with Keycloak 26.8.4 and the H2 database, on Windows and in Linux containers.
- SSO users cannot use actions that ask for the password again, such as showing the NuGet API key.
- Usernames are ASCII and stay as they were at the first login.
- After several wrong passwords Nexus blocks a username for a while, also for tokens.
- The stock *Users* page can still disable the last local administrator; diagnostics report it.
- The open source edition supports the formats Maven, raw and APT only. This project adds [Docker](../public/common/components/formats/nexus-repository-docker/README.md),
  written from public specifications, without the parts listed in its guide.
- Not done: independent security review, load test, trial upgrade of real data.
- The repository is public. "Sonatype" and "Nexus" are trademarks of Sonatype; get legal advice before offering it to
  others.

## 10. Build and try it

Needs JDK 25, Maven 3.9 and, for the test provider, Docker.

```shell
git clone https://github.com/galos147/nexus-oidc.git
cd nexus-oidc
mvn -Ppublic -DskipTests clean install
docker compose -f public/common/components/security/nexus-oauth2-plugin/src/test/keycloak/docker-compose.yml up -d
cd public/selfhosted/assemblies/nexus-repository-core/target/assembly
java -Dkaraf.data=/path/to/data -jar bin/nexus-repository-core-3.98.1-01.jar
```

Then follow [INSTALLATION.md](INSTALLATION.md). Setting up a real Keycloak is described in the
[guide](../public/common/components/security/nexus-oauth2-plugin/README.md).

## 11. Sensible next steps

1. A pilot with a real provider over https, and a small group of users.
2. An independent security review.
3. A trial upgrade on a copy of the production data.
4. Back-channel logout, so that disabling somebody at the provider takes effect at once.
5. Automated tests on GitHub. The Docker image is already built, started, scanned and published there for version tags.

## 12. All commits

- `6d826b4d7c` Add nexus-oauth2-plugin module with validated OIDC settings
- `5edc77b098` Add OIDC relying party with full ID token validation
- `f4cb8488b1` Add Keycloak environment for OIDC development and testing
- `b3b98ce52c` Never follow redirects from OIDC endpoints
- `1ce9a04e03` Add OIDC accounts, realm and user manager
- `37248a68e8` Add OIDC login and callback endpoints
- `708c02cbe6` Add end-to-end OIDC login test against Keycloak
- `ce966d57b3` Document the OIDC module, its setup and its limitations
- `db75957aaf` Keep OIDC callback parameters out of the request and server logs
- `787c5ccdca` Never log OIDC credentials, tokens or claims
- `1219b5cfd9` Exempt OIDC users from the default role
- `461f0b26d6` Limit and revoke OIDC sessions, and safeguard local login
- `36d6a60744` Cover logs, permissions and revocation end to end
- `129e9a48ca` Plan the complete SSO feature
- `f08588e80e` Test token clock limits and record phase 1 results
- `5ff4308833` Store OIDC settings in the database and apply them without a restart
- `a5adb7699c` Let accounts be disabled and tie access to one rule
- `50a23feeb2` Add a REST API to administer single sign-on
- `fc8cf63b79` Give SSO users download tokens for Maven, curl and the like
- `746d1149e0` Ask for confirmation for every role that leads to administrator rights
- `50f7099e2f` Explain failed sign-ins, and end the session at the provider on request
- `5bc2aad265` Manage single sign-on in the Nexus UI
- `8f9f5b0e4e` Count an administrator who must still choose a password as the way back in
- `2b62706d1c` Test the administration, tokens and logout end to end with Keycloak
- `e1e88d9f7c` Let users with a directly assigned role sign in again
- `746558b270` Document the project, and ship the lockfile a clone needs to build
- `d0bc13e21d` Keep the SSO pages readable in the dark theme
- `3b5b62a9e3` Add test report, release notes and project report for 1.0.0-rc1
- `2e4c57167c` Document other providers and downloads for signed-in users only
- `2ff466c4a2` Build a Docker image from source
- `3fad5ffb63` Update axios, dompurify and nimbus-jose-jwt
- `a6be2f146d` Publish the Docker image for version tags
- `f41d2582cf` Fix known vulnerabilities in the Docker image
- `6b5d9174f2` Update Apache Shiro to 3.0.2
- `0a301d1efa` Set the version of the Docker image to 1.0.0-rc2
- `0bbd4b683e` Describe 1.0.0-rc2 in the README and the release notes
- `4eab610e70` Accept the client secret from the environment variable
- `c04aeae8ab` Make the single sign-on pages shorter and clearer
