# Test report for 1.0.0-rc1

2026-12-26, Windows 11, JDK 25, Node 26.12.1, Yarn 4.9.1, Keycloak 26.8.4 in Docker, H2 database.
Tested code: commit `d0bc13e21d`; later commits change documents only.

## Results

| What | Passed | Failed | Skipped |
|---|---|---|---|
| Clean build of a fresh clone from GitHub, `mvn -Ppublic -DskipTests clean install` | yes | | |
| End to end with Keycloak, against that build: sign-in (`KeycloakLoginIT`) | 17 | 0 | 0 |
| End to end with Keycloak, against that build: administration, tokens (`SsoAdministrationIT`) | 15 | 0 | 0 |
| `nexus-oauth2-plugin` | 282 | 0 | 0 |
| `nexus-security` | 829 | 0 | 0 |
| `nexus-default-role-plugin` | 33 | 0 | 0 |
| `nexus-rapture` | 81 | 0 | 0 |
| `nexus-jetty-log` | 20 | 0 | 0 |
| `nexus-logging` | 86 | 0 | 0 |
| Classic UI, `nexus-coreui-plugin` | 2142 | 0 | 3 |
| Shared UI, `nexus-ui-plugin` | 14 357 | **9** | 1 |

The build used a Maven repository that already held the libraries. The two UI suites ran on commit `5bc2aad265`. After it
the UI changed in the style of the SSO pages only, and the 26 tests of those pages were repeated. Suites of upstream
modules that this fork does not touch were not run.

## Failures and skipped tests

- The 9 failures are all in `DetailPanel.test.tsx`. Upstream's own source of 3.98.1-01 fails in the same 9 tests. This
  fork does not touch that page.
- The 4 skipped tests are skipped by upstream. This fork skips none.
- `ProgressTaskLoggerMDCTest` of upstream allows a thread 100 ms. It failed twice while a build was running, and passed
  in the final run above.

With the versions in `yarn.lock`, Jest cannot load some d3 files as upstream configures it. For the classic UI suite, and
for 9 files of the shared one, `.mjs` files were transformed as well, by a configuration that is not in the repository.
All 9 files pass that way.

## Checked by hand in Chrome

Sign-in with Keycloak; all tabs of *Single Sign-On* in both interfaces; user details; mapping dialog; token page; dark
theme; database and settings of an older build of this fork taken over by the new one.

With a provider that cannot be reached, on the final build and by script: starting an SSO sign-in answers 502, local
sign-in works in the UI (204) and over REST (200), and a wrong password is refused (403). No automated test covers this.

## Defects found by these tests, and fixed

| Defect | Found by |
|---|---|
| A user with a directly assigned role was refused at the next sign-in | `SsoAdministrationIT` |
| SSO could not be enabled on a fresh installation until the administrator had chosen a password | `SsoAdministrationIT` |
| Labels of the SSO pages were unreadable in the dark theme | by hand |

## Not tested

PostgreSQL, providers other than Keycloak, Linux and macOS, load, many users at once, upgrade of a production database.
