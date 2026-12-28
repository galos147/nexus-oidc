# nexus-oauth2-plugin

Native OpenID Connect (OIDC) login for Nexus Repository: authorization code flow with PKCE, next to local login,
administered under *Security > Single Sign-On*. Tested with Keycloak 26.8.4.

Contents: [Build and install](#build-and-install) · [Set up Keycloak](#set-up-keycloak) ·
[Set up Nexus](#set-up-nexus) · [Users and roles](#users-and-roles) · [Access tokens](#access-tokens) ·
[Sessions and logging out](#sessions-and-logging-out) · [Troubleshooting](#troubleshooting) ·
[Upgrade and rollback](#upgrade-and-rollback) · [Supported deployments](#supported-deployments) ·
[Limitations](#limitations) · [Development](#development)

How it is built: [ARCHITECTURE.md](../../../../../docs/ARCHITECTURE.md). What it protects against:
[SECURITY.md](../../../../../docs/SECURITY.md).

## Build and install

Needs JDK 25 and Node with Corepack. In a copy of the repository:

```shell
mvn -Ppublic -DskipTests clean install
```

The distribution is `public/selfhosted/assemblies/nexus-repository-core/target/assembly`. Install it like any other
Nexus Repository Core. SSO is part of it and stays off until an administrator enables it.

## Set up Keycloak

1. Create a client: type *OpenID Connect*, *Client authentication* on, only *Standard flow* enabled.
2. *Valid redirect URIs*: the public address of Nexus plus `/oidc/callback`, exactly, without wildcards.
3. *Valid post logout redirect URIs*: the public address of Nexus plus `/`. Only needed to log out at Keycloak too.
4. *Advanced > Proof Key for Code Exchange*: `S256`.
5. *Client scopes > nexus-dedicated > Add mapper > Group Membership*: claim name `groups`, *Full group path* off,
   *Add to ID token* on.
6. Copy the secret from the *Credentials* tab.

### Other providers

Nothing here is specific to Keycloak, but only Keycloak has been tested. A provider needs OpenID Connect with a client
secret, PKCE with S256, https, and the groups **in the ID token**. One provider can be set up at a time.

- Microsoft Entra ID normally sends the IDs of groups, not their names; map the IDs. It leaves the groups out for users
  who are in very many, and they are refused.
- Google sends no groups, and GitHub offers no OpenID Connect for users. Put Keycloak in between, as for SAML or LDAP.

## Set up Nexus

Log in as a local administrator and open *Security > Single Sign-On*. Only administrators (`nexus:*`) see it.

1. *Group Mappings*: map at least one provider group to roles. Without a mapping nobody can log in with SSO.
2. *Configuration*: enter issuer, client ID, client secret and redirect URI, then *Test Configuration*. Scopes and
   signature algorithms are under *Advanced*. The test checks discovery, issuer and signing keys. It does not send the secret, so only a real login proves that right.
3. Tick *Enable single sign-on* and save. This also activates the two realms that are needed, and takes effect at once.

Enabling is refused while there is no active local administrator: that account is the way back in when the provider
fails. The login page then offers SSO beside the local form.

Everything must use https, except on localhost. The secret is stored encrypted and never shown again; leave its field
empty to keep it. A new issuer needs a new secret, so that a stored one cannot be sent elsewhere.

### Properties instead of the UI

For automated installations, `<data directory>/etc/nexus.properties` can hold the first settings. They apply until
somebody saves in the UI; from then on only the stored settings count.

| Property | Default | Notes |
|---|---|---|
| `nexus.oidc.enabled` | not set | `true` enables SSO; not set leaves it to the UI; `false` removes the feature, UI included |
| `nexus.oidc.issuer` | required | Exactly as in the provider's discovery document |
| `nexus.oidc.client-id` | required | |
| `nexus.oidc.client-secret-file` | | Or environment variable `NEXUS_OIDC_CLIENT_SECRET`. A plain property is refused |
| `nexus.oidc.redirect-uri` | required | Public address of Nexus plus `/oidc/callback` |
| `nexus.oidc.group-role-mapping` | | `group=roleId,roleId;group=roleId` |
| `nexus.oidc.provider-name` | `Single Sign-On` | Shown on the login button |
| `nexus.oidc.scopes` | `openid profile email` | |
| `nexus.oidc.username-claim` | `preferred_username` | Used at the first login only |
| `nexus.oidc.email-claim` | `email` | For display, never to recognise anybody |
| `nexus.oidc.groups-claim` | `groups` | Must be in the ID token |
| `nexus.oidc.allowed-algorithms` | `RS256` | RSA and EC algorithms only, comma separated |
| `nexus.oidc.session-lifetime-minutes` | `480` | See [Sessions](#sessions-and-logging-out) |
| `nexus.oidc.token-lifetime-days` | `30` | `0` allows no access tokens |
| `nexus.oidc.provider-logout` | `false` | Also offer to log out at the provider |

With properties alone, activate the realm "OpenID Connect Realm" once under *Security > Realms*, and keep the local
realm active. Invalid settings are logged and disable SSO; Nexus still starts.

## Users and roles

An account appears at a person's first SSO login. *Single Sign-On > Users* lists, searches and filters accounts;
select one for its details (*Overview*), its roles and permissions (*Roles*) and recent events (*Activity*).

- A person is recognised by issuer and subject (`iss` + `sub`), never by email or username.
- The username is fixed at the first login. A name held by a local user, or by another SSO user, is refused.
- Roles = those mapped from the groups of the latest login + those assigned to the user in Nexus.
- Somebody without a mapped group is refused, even with assigned roles.
- A group grants nothing unless it is mapped, whatever it is called. The capability *Default Role* does not apply.
- Before a mapping is saved or removed, the page shows which users gain or lose what. Roles that make somebody an administrator,
  or let them become one, need a confirmation.

| Action | Effect |
|---|---|
| Disable account | Sessions and access token stop at once; the person cannot log in |
| End sessions | Logged out everywhere, may log in again |
| Delete account | Removes roles, token and history. Whoever still has a mapped group gets a new account at the next login |

If a username must move to another person at the provider, delete the old account in Nexus first. Nothing is ever linked
automatically.

### Only logged-in users may download

1. *Security > Anonymous Access*: untick *Allow anonymous users to access the server*. While it is ticked, anybody who
   reaches the server can download, with or without SSO.
2. *Security > Roles*: create a role with `nx-repository-view-*-*-read` to download and `nx-repository-view-*-*-browse`
   to see the content in the UI. For one repository, use its own privileges, such as
   `nx-repository-view-maven2-maven-releases-read`.
3. Map the provider groups to this role, and assign it to local users under *Security > Users*.

## Access tokens

SSO users have no password in Nexus. For Maven, curl, NuGet and other tools they create a token under
*user menu > Access Token*, and use it with their username:

```shell
curl -u bob -O https://nexus.example.com/repository/maven-releases/org/example/app/1.0/app-1.0.jar
```

```xml
<server>
  <id>nexus</id>
  <username>bob</username>
  <password>nxsso_...</password>
</server>
```

A token is shown once and there is one per user. It opens `/repository/` with the permissions of its owner, including
uploads if they have that permission, and nothing else: no UI and no REST API. It expires after 30 days by default, and
stops as soon as its owner is disabled, deleted or loses access in Nexus. Administrators can revoke it but not see it.

Nexus blocks a username for a while after more than three wrong passwords in a row and then answers 429, also to a
valid token. A build that still uses a replaced token can cause this, so update it first.

Because Nexus does not hear of changes at the provider, a token of somebody disabled there works until it expires.
Disable the account in Nexus as well, or choose a short lifetime.

## Sessions and logging out

- A session ends when idle like any other, and at the latest after the session lifetime (8 hours by default).
- Disabling or deleting an account, changing a mapping, or switching SSO off in Nexus acts on open sessions at once.
- Being disabled or losing a group **at the provider** takes effect at the next login or at the end of the session
  lifetime. To shut somebody out immediately, disable the account in Nexus too.
- Logging out ends the Nexus session. With *Also log out of the provider*, the browser then goes to the
  provider, which asks whether to end its session as well. Without it, the next SSO login may need no password.

Actions that ask for a password again, such as showing the NuGet API key, are not available to SSO users: Nexus has no
password to check. A message says so; access tokens serve the same purpose.

## Troubleshooting

A failed login shows a reference number. *Single Sign-On > Diagnostics* lists recent failures with it, and
`nexus.log` has the same line. Neither contains codes, tokens or secrets.

| Symptom | Likely cause |
|---|---|
| "You do not have access to this Nexus Repository" | No mapped group, account disabled, or the username belongs to somebody else; the reason is in the diagnostics |
| No groups arrive | The mapper is missing, does not add to the ID token, or uses another claim name |
| "The login expired…" | More than five minutes at the provider, the back button, or Nexus was restarted meanwhile |
| Test says "names a different issuer" | Issuer differs, often by a trailing slash or by http/https |
| Provider refuses the redirect URI | It must match in both places exactly |
| No SSO button | SSO is off, its settings are invalid, or the realm "OpenID Connect Realm" is not active |
| Nobody can log in with SSO | Log in locally. Should the local realm be off while SSO is on, a restart activates it again |

## Upgrade and rollback

The database tables are created and extended at startup. Back up the data directory before an upgrade, as always.
Settings in `nexus.properties` keep working after an upgrade until somebody saves in the UI.

To go back to a version of Nexus without this module, first remove "OpenID Connect Realm" from the active realms. The
tables `oidc_*` stay behind unused. Local users and roles are not touched.

## Supported deployments

One node with server-side sessions, on H2 or PostgreSQL as far as Nexus supports them; tested on H2. With
`nexus.jwt.enabled=true` the module stays off and says so in the log. This edition refuses to start clustered.

## Limitations

- No back-channel logout; see [Sessions](#sessions-and-logging-out).
- Usernames must consist of ASCII letters, digits and `. _ @ + -`.
- Pending logins are kept in memory; a restart in the middle of one means starting again.
- If one person logs in for the first time twice at the same moment, one of the two may be refused. Trying again works.
- Holders of `nexus:users:update` can assign roles to SSO users through the stock users API, as they can to all users.
- The stock *Users* page can still disable the last local administrator. Diagnostics then report it.

## Development

```shell
docker compose -f src/test/keycloak/docker-compose.yml up -d
```

| Keycloak user | Password | Group | Result in Nexus |
|---|---|---|---|
| `alice` | `alice-password` | `nexus-admins` | administrator, if mapped to `nx-admin` |
| `bob` | `bob-password` | `nexus-developers` | the role mapped to that group |
| `carol` | `carol-password` | `unrelated` | refused, group not mapped |
| `admin` | `admin-password` | `nexus-admins` | refused, name belongs to the local administrator |

Issuer `http://localhost:8180/realms/nexus`, client `nexus`, secret `nexus-development-secret`, console
<http://localhost:8180> (`admin`/`admin`). These credentials are for local development only.

Unit tests run with the module. The end-to-end tests need this Keycloak and a built distribution:

```shell
mvn -pl :nexus-oauth2-plugin test -Ppublic -Dtest=KeycloakLoginIT,SsoAdministrationIT \
  -Dnexus.oidc.it.jar=<absolute path>/nexus-repository-core-3.98.1-01.jar
```
