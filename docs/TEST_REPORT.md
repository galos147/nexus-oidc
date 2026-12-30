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

# Update of Shiro, MyBatis and the Docker image (for 1.0.0-rc2)

2026-12-28, in Linux containers on Docker 29, JDK 25, Keycloak 26.8.4, H2 database. Shiro 3.0.2, MyBatis 3.5.20, OGNL 3.4.18.

| What | Result |
|---|---|
| Java tests of all modules | 13 635 run, 3 not passed because of the test container |
| End to end with Keycloak (`KeycloakLoginIT`, `SsoAdministrationIT`) | 32 passed |
| Classic UI, `nexus-coreui-plugin` | 2142 passed, 3 skipped |
| Shared UI, `nexus-ui-plugin` | 775 of 776 test files passed; the 9 failures in `DetailPanel.test.tsx` are those of upstream |
| Trivy 0.77.0, image with its operating system | no critical or high, 50 medium and 5 low, none with a fix available |
| SonarQube Community 26.12, files this fork changes or adds | quality gate passed, 16 findings, none of them a defect |

- The 3 tests need something the test container lacks: a user other than root (`AdminPasswordFileManagerImplTest`),
  Docker (`FlywayPostgresqlPluginTest`), and a `.log` file that `.dockerignore` leaves out
  (`LastShutdownTimeServiceImplTest`).
- `ExtDirectJsonRequestProcessorThreadTest`, new here, lacked its setup in the run of all modules. It was corrected and
  passes in the run of its module.
- Both UI suites again needed the transformation of `.mjs` files described above.
- By script, with data created by 1.0.0-rc1: passwords, downloads, uploads, anonymous access, sign-in and sign-out in the
  UI, permissions in the UI, and the removal of a role, which takes effect at once.
- With the options for fewer rights in [DOCKER.md](DOCKER.md) the image starts, and sign-in, upload and download work.

# Client secret from the environment, and further security tools (for 1.0.0-rc3)

2026-12-28, in Linux containers on Docker 29. Only the reading of the client secret changed since 1.0.0-rc2.

| What | Result |
|---|---|
| `nexus-oauth2-plugin` | 284 passed |
| End to end with Keycloak (`KeycloakLoginIT`, `SsoAdministrationIT`) | 32 passed |
| Image with the secret in `NEXUS_OIDC_CLIENT_SECRET`, by script | a local user and an SSO user are signed in at the same time, each with their own session; signing one out leaves the other |

These tools examined 1.0.0-rc2:

| Tool | Result |
|---|---|
| Gitleaks, all files and the commits of this fork | no secret in the files of this fork; the matches in upstream's files are mostly examples and test data |
| Grype, image | no critical or high, 64 medium, 6 low; the two said to have a fix are fixed in the installed `gnu-coreutils` |
| Dockle, image | two notes: no signature, no `HEALTHCHECK` |
| OWASP ZAP, active scan of the sign-in endpoints and the UI without signing in | nothing high; medium: the content security policy of the UI, which is upstream's |
| OWASP ZAP, active scan of the REST API as an administrator, stopped after 12 minutes | reports of SQL injection and path traversal, judged to be false: the answers do not depend on the attack |

ZAP did not examine the UI as a signed-in user. It was while preparing it that the defect with the client secret was found.

# Pages of single sign-on (for 1.0.0-rc4)

2026-12-28, in Linux containers on Docker 29.

| What | Result |
|---|---|
| UI tests of `nexus-coreui-plugin` | 2149 passed, 3 skipped |
| UI tests of the user menu and the settings pages in `nexus-ui-plugin` | 113 passed |
| `nexus-oauth2-plugin` | 284 passed |
| End to end with Keycloak (`KeycloakLoginIT`, `SsoAdministrationIT`) | 32 passed |
| In Chrome, both user interfaces | sign-in, all tabs, the connection test, the token page and the warning about unsaved changes work |

The alignment of some buttons was changed after the UI tests, and checked in Chrome only.

# Docker repositories (for 1.0.0-rc5)

2026-12-30, in Linux containers on Docker 29, JDK 25, H2 database. The programs that talk to Nexus here are Docker's own
client, the conformance suite of the Open Container Initiative, and scripts that are not part of the repository.

| What | Result |
|---|---|
| `nexus-repository-docker` | 63 passed |
| `nexus-oauth2-plugin` with Keycloak (`KeycloakLoginIT`, `SsoAdministrationIT`) | all passed, with a new test for access tokens and Docker |
| `nexus-oauth2-plugin` 318, `nexus-repository-maven` 2132, `-apt` 267, `-raw` 152, `nexus-repository-httpbridge` 86, `nexus-spring` 29 | no failures |
| OCI distribution conformance 1.1.1 | 69 passed, 5 failed, 5 skipped. All 5 failures concern the referrers API, which is not supported |
| Classic UI, `nexus-coreui-plugin` | 2144 passed, 3 skipped |
| Shared UI, `nexus-ui-plugin` | 14 561 passed, 2 skipped; 9 failures in `DetailPanel.test.tsx`, those of upstream; one outdated Docker test, corrected afterwards. After the last change only the 2745 tests of the search pages were repeated, and passed |

With Docker's client: login; push, pull and run by path and through a port; an image for amd64 and arm64 built with
`buildx`; a layer of 1.1 GB with a verified checksum; images of Docker Hub and Quay through proxies; a local image and one of
Docker Hub through a group, which refuses a push.

By script: wrong passwords, a user who may only read, a user limited to one image, anonymous access on and off; a proxy whose
registry cannot be reached; a restart; the task for unused layers and cleanup policies, with content made three days older
in the database; the REST API with what the forms of the UI send; a list of 15,000 tags, given out by a registry 100 at a
time, and lists without an end.

In Chrome: the classic pages of a proxy, a group and a new hosted repository, with saving a proxy; the page of a proxy in the
new UI and its pull command; browsing in the classic UI.

The features were compared with Sonatype's public documentation. Sonatype's own programs were not examined.

With the image built from the `Dockerfile`, a read-only file system and no Linux capabilities: login, push, pull by path and
through a port, Docker Hub through a proxy, and the same data in a new container.

Found by these tests, and fixed: the password for another registry could reach the target of a redirect; a layer in the
cache of a proxy could be read through a manifest that the other registry had not confirmed; the classic page of a
Docker proxy did not open; of an image with very many tags, a proxy could leave some out; the pull
command of the new UI named no registry, so that Docker would have asked Docker Hub.

Not tested: PostgreSQL, taking over the data of an older version, registries other than Docker Hub and Quay, HTTPS ports with a
real certificate, load, the restore of blobs, which nothing in this edition starts.

# Forged host names, tokens of deleted users, Kubernetes (for 1.0.0-rc6)

2026-12-30, in Linux containers on Docker 29, JDK 25, H2 database.

| What | Result |
|---|---|
| `nexus-repository-docker` 66, `nexus-base` 225, `nexus-core` 544, `nexus-repository-services` 1182, `nexus-spring` 29, `nexus-oauth2-plugin` 285, `nexus-self-hosted` 97 | no failures |
| `nexus-security` | 828, 1 failed: `AdminPasswordFileManagerImplTest.testWriteFile_failure` fails when run as root, as in this container, and passes as another user |
| OCI distribution conformance 1.1.1 | as for 1.0.0-rc5: 69 passed, 5 failed (referrers API), 5 skipped |

`nexus-security` was not run for 1.0.0-rc5: 19 of its tests could not start because of the code for Docker ports. The program
itself was not affected. Fixed.

With the image: started on the data of 1.0.0-rc5, with the same password, repositories and images; login, push and pull by
path and through a port; Docker Hub through a proxy; a forged host name with a fixed address; a new installation, and the
same data in a new container.

The Helm chart, in a minikube cluster with the Pod Security level *restricted*: `helm lint`; seven invalid settings are
refused; installation, a changed setting, removal, and installation again with the same data; push and pull through a port;
a forged host name. For this, Helm rendered the files and kubectl applied them.

Not tested: `helm install`, `upgrade` and `uninstall` themselves; an ingress in a cluster; the effect of the network policy,
which that cluster does not enforce; the UI tests were not repeated, as only one field of a capability is new.
