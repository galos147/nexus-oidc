# Release notes: 1.0.0-rc6

A release candidate for trying out and for a controlled internal pilot. Based on Nexus Repository 3.98.1-01; the Maven
version stays the same. Install it as described in [INSTALLATION.md](INSTALLATION.md).

## New since 1.0.0-rc5

- The capability *Base URL* has the option *Always use this address*, which keeps forged host names out of all links. It is
  off for existing installations: turn it on if users reach Nexus under one address only.
- Tokens of deleted users are deleted, and their Docker login ends at once.
- A [Helm chart](../charts/nexus-oidc/README.md) for Kubernetes. `helm install`, `upgrade` and `uninstall` themselves, and an
  ingress, are not tested yet; see the [test report](TEST_REPORT.md).

The data of 1.0.0-rc5 can be used as it is. Back up the data directory before the upgrade.

## New since 1.0.0-rc4

Docker repositories: hosted, proxy and group, by path or through ports of their own. SSO users log in with their access
token. See the [guide](../public/common/components/formats/nexus-repository-docker/README.md) for what is not supported.

Taking over the data of a version before 1.0.0-rc5 was not tested.

## New since 1.0.0-rc1

The pages of single sign-on have shorter texts and a clearer layout, and the *download token* is now called *access
token*. Existing tokens keep working.

The client secret can be given in the environment variable `NEXUS_OIDC_CLIENT_SECRET`, which 1.0.0-rc2 refused.

Known vulnerabilities in Shiro, OGNL and the operating system of the Docker image are fixed; see the
[changelog](CHANGELOG.md). The data of 1.0.0-rc1 can be used as it is. Its image is no
longer offered.

## What it does

People log in to Nexus with an OpenID Connect provider such as Keycloak. Administrators choose under
*Security > Single Sign-On* which provider groups get which Nexus roles, and look after the accounts there. SSO users
create a token for Maven, curl, Docker and other tools. Local users log in as before.

SSO is off until an administrator enables it.

## Before you use it

- Use https for Nexus and for the provider. Plain http works on localhost only.
- Keep a local administrator, with a password that is stored safely.
- Somebody who leaves must be disabled in Nexus too, not only at the provider. Otherwise their session lasts up to
  8 hours and their token up to 30 days. Both limits can be shortened.
- Back up the data directory before an upgrade.

## Known limitations

- One node with server-side sessions only. With JWT sessions the feature stays off, with a message in the log.
- The provider cannot end Nexus sessions (no back-channel logout).
- Tested with Keycloak 26.8.4 and the H2 database. Other providers and PostgreSQL are untested.
- SSO users cannot use actions that ask for the password again, such as showing the NuGet API key.
- Usernames consist of ASCII letters, digits and `. _ @ + -`, and stay as they were at the first login.
- After several wrong passwords Nexus blocks a username for a while, for tokens too.
- The stock *Users* page can still disable the last local administrator. Diagnostics report it.
- Holders of `nexus:users:update` can assign roles to SSO users through the stock users API, as to all users.
- In the dark theme, the content of the SSO pages stays light.
- No independent security review or penetration test has taken place.
