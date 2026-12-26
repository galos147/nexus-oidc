# Test report for 1.0.0-rc1

2026-12-26, Windows 11, JDK 25, Node 26.12.1, Yarn 4.9.1, Keycloak 26.8.4 in Docker, H2 database.
Tested code: `d0bc13e21d` with the updated `axios`, `dompurify` and `nimbus-jose-jwt`, as in the commit that adds this line.

## Results

| What | Passed | Failed | Skipped |
|---|---|---|---|
| Clean build of a clone from GitHub, `mvn -Ppublic -DskipTests clean install` | yes | | |
| End to end with Keycloak, against that build: sign-in (`KeycloakLoginIT`) | 17 | 0 | 0 |
| End to end with Keycloak, against that build: administration, tokens (`SsoAdministrationIT`) | 15 | 0 | 0 |
| `nexus-oauth2-plugin` | 282 | 0 | 0 |
| `nexus-security` | 829 | 0 | 0 |
| `nexus-default-role-plugin` | 33 | 0 | 0 |
| `nexus-rapture` | 81 | 0 | 0 |
| `nexus-jetty-log` | 20 | 0 | 0 |
| `nexus-logging` | 86 | 0 | 0 |
| Classic UI, `nexus-coreui-plugin` | 2142 | 0 | 3 |
| Shared UI, `nexus-ui-plugin` | 14 604 | **9** | 2 |

The build used a Maven repository that already held the libraries. Suites of upstream modules that this
fork does not touch were not run.

## Failures and skipped tests

- The 9 failures are all in `DetailPanel.test.tsx`. Upstream's own source of 3.98.1-01 fails in the same 9 tests. This
  fork does not touch that page.
- The 5 skipped tests are skipped by upstream. This fork skips none.
- `ProgressTaskLoggerMDCTest` of upstream allows a thread 100 ms. It failed twice while a build was running, and passed
  in the final run above.

With the versions in `yarn.lock`, Jest cannot load some d3 files as upstream configures it. For both UI suites
`.mjs` files were transformed as well, by a configuration that is not in the repository.

## Known vulnerabilities

The libraries were compared with the OSV database on 2026-12-26. In the distribution two remain: Shiro 2.2.1,
CVE-2026-56130, rated low, about "remember me", which Nexus switches off; and `d3-color` 1.4.1, GHSA-36jr-mh4h-2g58, slow
parsing of a hostile colour text in the browser. Other findings concern libraries that are used for the build only. The
operating system of the Docker image was not scanned.

## Checked by hand in Chrome

With the final libraries, in the Docker image: sign-in with Keycloak, and the configuration page in both interfaces, without
errors in the console. 29 checks by script as four users pass there too. The rest of this list was checked before the
update of the libraries.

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

PostgreSQL, providers other than Keycloak, macOS, Linux other than in
the Docker image (see [DOCKER.md](DOCKER.md)), load, many users at once, upgrade of a production database.
