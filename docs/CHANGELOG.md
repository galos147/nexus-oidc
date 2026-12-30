# Changelog

Versions of this fork. The Maven version stays that of upstream, 3.98.1-01.

## Unreleased

### Added

- The capability *Base URL* has the option *Always use this address*. Links and redirects then never contain a host name
  that a client made up (CVE-2026-136953). It is off for existing installations; turn it on if users reach Nexus under one
  address only.
- The property `nexus.base.url` sets that address at the start, for installations without any manual step.
- A [Helm chart](../charts/nexus-oidc/README.md) for Kubernetes.

### Fixed

- The redirect of the HTML browser and the login address of Docker ignored a forced base URL.
- Answers of the REST API may no longer be cached, because they can contain an address taken from the request.
- Tokens of a deleted or disabled local user stayed in the database (CVE-2026-154392). In this fork nothing used them yet:
  only SSO users have stored tokens, and those are bound to the account they were made for.
- A Docker login of a deleted user could be used for up to 5 minutes by a new user with the same name.

Tokens left behind by users deleted earlier are removed by the task *Admin - Delete orphaned API keys*.

## 1.0.0-rc5

### Added

- Docker repositories: hosted, proxy and group, by path or through ports of their own. SSO users log in with their access
  token. See the [guide](../public/common/components/formats/nexus-repository-docker/README.md).
- The task *Docker - Delete unused layers*.

### Changed

- Access tokens also work for `/v2`, the address of Docker clients, besides `/repository`.
- The forms for Docker repositories offer only what this edition supports. In the React version of the classic
  form, which `nexus.react.repositories` switches on, *Allow anonymous Docker pulls* did the opposite of what it says.
- The commands that the new UI shows for a Docker image contain the address of this registry.

## 1.0.0-rc4

### Changed

- What SSO users give to Maven, curl and other tools is called *access token* instead of *download token*: it can also
  upload, if its owner may. Existing tokens, their format and the address of the page stay the same.
- Shorter and clearer texts on all pages of single sign-on and in the messages after a failed login.
- *Configuration* is divided into sections, with scopes and signature algorithms under *Advanced*. Testing the connection
  gives one clear answer.
- *Users* shows the five most important columns; the page of a user has the tabs *Overview*, *Roles* and *Activity*.
- Removing a group mapping shows at once who loses access. Buttons that confirm something say what they do.
- Status and check results are coloured, and the address of the page contains the open tab.

## 1.0.0-rc3

### Fixed

- The client secret can be given in the environment variable `NEXUS_OIDC_CLIENT_SECRET`, as documented. It was refused,
  and single sign-on stayed off.

## 1.0.0-rc2

### Changed

- Apache Shiro 3.0.2 instead of 2.2.1, and MyBatis 3.5.20 with OGNL 3.4.18, which fix known vulnerabilities. The format
  of the stored data is the same.
- The Docker image contains the security updates of its operating system, no `pebble`, and no setuid programs.
- An image is published only if Trivy finds no critical or high vulnerability in it that has a fix.

## 1.0.0-rc1

Based on Nexus Repository 3.98.1-01 (tag `release-3.98.1-01`).

### Added

- Sign-in with an OpenID Connect provider: authorization code flow, PKCE, validated ID tokens.
- *Security > Single Sign-On* in both user interfaces: configuration with a connection test, users, group mappings
  with a review of their effect, and diagnostics.
- Accounts that can be disabled, signed out, given roles and deleted; a history of the latest events of each.
- Download tokens, with which SSO users work with Maven, curl and other tools.
- Optional sign-out at the provider.
- A Docker image, built from source and published for each version tag.
- Settings and mappings that change without a restart.

### Changed

- `axios` 1.22.0 and `dompurify` 3.5.1, which fix known vulnerabilities of the versions in upstream 3.98.1-01.
- `request.log` and `nexus.log` leave out the parameters of the sign-in callback.
- The sign-in button names the provider.
- Actions that ask for a password tell SSO users why they cannot use them.
