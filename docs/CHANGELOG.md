# Changelog

Versions of this fork. The Maven version stays that of upstream, 3.98.1-01.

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
