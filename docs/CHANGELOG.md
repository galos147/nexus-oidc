# Changelog

Versions of this fork. The Maven version stays that of upstream, 3.98.1-01.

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
