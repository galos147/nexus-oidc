# nexus-oauth2-plugin

Native OpenID Connect login for Nexus Repository Core: authorization code flow with PKCE (S256), as a Shiro realm next
to local login. Phase 1, tested with Keycloak 26.8.4.

## Try it with the bundled Keycloak

```shell
docker compose -f src/test/keycloak/docker-compose.yml up -d
curl http://localhost:8180/realms/nexus/.well-known/openid-configuration
```

| Keycloak user | Password | Group | Result in Nexus |
|---|---|---|---|
| `alice` | `alice-password` | `nexus-admins` | administrator |
| `bob` | `bob-password` | `nexus-developers` | role `oidc-developer` |
| `carol` | `carol-password` | `unrelated` | refused, group not mapped |
| `admin` | `admin-password` | `nexus-admins` | refused, name belongs to the local administrator |

These credentials are for local development only. The Keycloak console is at <http://localhost:8180> (`admin`/`admin`).

## Configure Nexus

In `<data directory>/etc/nexus.properties`:

```properties
nexus.oidc.enabled=true
nexus.oidc.issuer=http://localhost:8180/realms/nexus
nexus.oidc.client-id=nexus
nexus.oidc.client-secret-file=/path/outside/the/data/directory/client-secret
nexus.oidc.redirect-uri=http://localhost:8081/oidc/callback
nexus.oidc.group-role-mapping=nexus-admins=nx-admin;nexus-developers=oidc-developer
```

| Property | Default | Notes |
|---|---|---|
| `nexus.oidc.enabled` | `false` | Without it the module registers nothing but its database table |
| `nexus.oidc.issuer` | required | Exactly as in the provider's discovery document |
| `nexus.oidc.client-id` | required | |
| `nexus.oidc.client-secret-file` | | Or environment variable `NEXUS_OIDC_CLIENT_SECRET`. A plain property is refused |
| `nexus.oidc.redirect-uri` | required | Public address of Nexus plus `/oidc/callback` |
| `nexus.oidc.group-role-mapping` | required | `group=roleId,roleId;group=roleId`. Unmapped groups grant nothing |
| `nexus.oidc.scopes` | `openid profile email` | |
| `nexus.oidc.username-claim` | `preferred_username` | Used at first login only |
| `nexus.oidc.groups-claim` | `groups` | Must be in the ID token |
| `nexus.oidc.allowed-algorithms` | `RS256` | RSA and EC algorithms only, comma separated |

Everything must use https, except on localhost. Settings are read at startup. Invalid settings are logged and disable
OIDC login; Nexus still starts and local login still works.

Then activate the realm, once, under *Security > Realms* ("OpenID Connect Realm") or with:

```shell
curl -u admin -X PUT -H 'Content-Type: application/json' \
  -d '["NexusAuthenticatingRealm","OAuth2Realm"]' http://localhost:8081/service/rest/v1/security/realms/active
```

This call replaces the whole list, so include every realm in use. Keep `NexusAuthenticatingRealm` active: it is the way
back in if the provider is unavailable.

## Configure another Keycloak realm

1. Create a client: type *OpenID Connect*, *Client authentication* on, only *Standard flow* enabled.
2. *Valid redirect URIs*: exactly the value of `nexus.oidc.redirect-uri`, without wildcards.
3. *Advanced > Proof Key for Code Exchange*: `S256`.
4. *Client scopes > nexus-dedicated > Add mapper > Group Membership*: claim name `groups`, *Full group path* off,
   *Add to ID token* on.
5. Copy the secret from the *Credentials* tab into the secret file.

## How accounts work

- A person is recognised by issuer and subject (`iss` + `sub`), never by email or username.
- The username is fixed at first login. A name held by a local user, or by another OIDC user, is refused.
- Roles follow the groups in the latest login. A user with no mapped group is refused.
- Deleting an OIDC user also removes roles assigned to that name.

A refused login shows only a reference number; search for it in `nexus.log` to find the reason.

## Tests

Unit tests run with the module. The end-to-end test needs Keycloak running and a built distribution:

```shell
mvn -pl :nexus-oauth2-plugin test -Ppublic -Dtest=KeycloakLoginIT \
  -Dnexus.oidc.it.jar=<absolute path>/nexus-repository-core-3.98.1-01.jar
```

## Limitations

- Browser login only. Maven, APT and other clients need a local account.
- Server-side sessions only: with `nexus.jwt.enabled=true` or a clustered datastore the module stays off.
- Logging out ends the Nexus session, not the one at the provider.
- Group changes and disabled users take effect at the next login; an open session lasts until it times out.
- OIDC users cannot confirm actions that ask for a password again.
- `request.log` records callback addresses including the authorization code. The code is single-use and bound to the
  browser's login by PKCE, but treat that log as sensitive.
