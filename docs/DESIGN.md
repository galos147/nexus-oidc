# Design: security, Kubernetes, new look, new formats

Written on 2026-12-30, on top of 1.0.0-rc5. This file says what will be built, how, and in which order. Status of each task
is in the table at the end.

## Goals

- Run on Kubernetes with one command, with CPU and memory that can be tuned.
- An interface that is easier to manage and configure, and nicer to look at.
- Repositories for programming languages, Helm, OCI and Terraform.
- Close the known security gaps first, because the image is public.

Not goals: several Nexus pods on the same data, a rewrite of the backend, Firewall and malware reports, copying anything
from Sonatype's commercial editions.

## Rules for every part

- Formats are written from public specifications only. No Sonatype binary is decompiled.
- One module for each format; upstream files are changed as little as possible, so that Sonatype's updates can still be merged.
- A task is completed only when its tests pass. One commit per task. Pushing and releasing are decided separately.
- Data of an older version of this fork must keep working.

## Part 1: security

| Finding | Design |
|---|---|
| **Forged host name in links** (CVE-2026-136953). The setting that forces the configured address exists (`org.sonatype.nexus.internal.app.BaseUrlManagerImpl.force`), but it is off, not documented, and two places ignore it: the redirect of the HTML browser and the login address of Docker | Both places use the configured address. The property `nexus.base.url` gives the address at the start. The base URL page gets the switch "Always use this address"; it is off for existing installations and the chart turns it on. Answers that contain an address taken from the request may not be cached |
| **Tokens of deleted users** (CVE-2026-154392). The code deletes the tokens of a deleted user, in both token tables | Prove it with tests that delete a user, create one with the same name and try the old token. Result: tokens were looked up under the name of the user source, but are stored under the name of the login realm, so none was deleted. Docker logins lived on for up to 5 minutes. Access tokens of SSO users were safe. Fixed |

A Docker repository with a port of its own keeps the address the client used, because the configured address does not
contain that port.

## Part 2: Helm chart

Location: `charts/nexus-oidc`.

```
charts/nexus-oidc/
  Chart.yaml  values.yaml  values.schema.json  README.md
  templates/  statefulset  service  ingress  pvc  secret  serviceaccount  networkpolicy  NOTES.txt  tests/
```

| Topic | Decision | Reason |
|---|---|---|
| Kind | StatefulSet with one replica, fixed in the template | Two pods on the same data can destroy it. Kubernetes never starts the second pod before the first has ended |
| Resources | Default request 500m CPU, 4 GiB memory as request and limit, no CPU limit | Java takes 50 % of the memory limit as heap; the rest is needed outside the heap. A CPU limit mostly slows down the start |
| Growing | More memory, CPU and disk for the one pod, with example values for small, medium and large | See above |
| Data | One volume at `/nexus-data`, kept on uninstall; an existing claim can be named | Deleting a release must not delete artifacts |
| Health | Startup and liveness: `/service/rest/v1/status`. Readiness: `/service/rest/v1/status/writable`. Stop time 120 s | A slow first start or migration must not be killed |
| Security | User 200, no root, read-only file system, no capabilities, `/tmp` in memory, no service account token | The image is built for it |
| Access | Service 8081; Ingress with TLS and no upload limit; optional ports for Docker repositories | Docker calls `/v2/` at the root of a host, so Nexus gets a host name of its own |
| SSO | Client secret from a Secret, passed as `NEXUS_OIDC_CLIENT_SECRET`; own certificates mounted at `/certificates` | Both exist in the image |
| Database | H2 on the volume. PostgreSQL once DB-001 is done | The public code reads no PostgreSQL settings yet |

**PostgreSQL (DB-001).** The public code contains the driver and the SQL, but only one source of settings, for H2. A new
`DataStoreConfigurationSource` reads `NEXUS_DATASTORE_NEXUS_JDBCURL`, `_USERNAME` and `_PASSWORD`. The database tests of the
formats then run against PostgreSQL as well. Moving existing data from H2 to PostgreSQL is not included.

## Part 3: new look

The new interface stays; the classic one stays available until nothing is missing. No page is rewritten without a reason.

**Today:** 9 entries in the side menu, 4 settings groups with more than 35 pages. Several of them belong to commercial
editions. Colours come from `theme-variables.css` and `design-tokens.css`, plus about 1,700 fixed colours in single pages.

**Side menu, proposed:**

```
 Home            your repositories, their addresses, what needs attention
 Browse          one page: search on top, repositories below
 Upload
 ─────────────
 Repositories    create, change, storage, cleanup, routing
 People          users, roles, single sign-on, tokens
 System          tasks, logs, email, address, support
```

**Home, proposed:**

```
┌──────────────────────────────────────────────────────────────┐
│ Good morning, Dana                      [ + New repository ] │
├──────────────────────────────────────────────────────────────┤
│ Connect a tool:  [Docker] [npm] [Maven] [Helm] ...           │
│   docker login nexus.example.com                      (copy) │
├───────────────────────────────┬──────────────────────────────┤
│ Repositories                  │ Needs attention              │
│  docker-hub  proxy    online  │  Disk is 85 % full           │
│  my-images   hosted   online  │  Task "Cleanup" failed       │
└───────────────────────────────┴──────────────────────────────┘
```

**Create a repository, proposed:** three steps on one page. 1. Choose the format; only those that work are shown. 2. Choose
"Store my own", "Copy of another registry" or "Combine several". 3. Name, and for a copy the address, already filled in with
the public registry. Everything else is under "Advanced" with safe defaults. The last page shows the commands to use it.

**Look:** own name and logo, one accent colour, light and dark, more space, fewer borders, readable at 200 % zoom, usable by
keyboard, text contrast of at least 4.5:1.

Order: tokens and fixed colours; menu; home; create a repository; settings pages; hide the switch to the classic interface.
UI-101 delivers clickable mockups in two or three styles. **You choose one before any page is changed.**

## Part 4: formats

Each format is a module like `nexus-repository-raw` and `nexus-repository-docker`: format, storage, hosted, proxy, group,
permissions, REST API, search, browse, cleanup, restore. The forms for them already exist in the interface.

Shared work comes with the first format (FMT-001): a checklist, a test base for hosted, proxy and group, and the parts of
the Docker module that others need, such as limits for answers of other registries.

| Group | Format | Types | Specification | Tested with |
|---|---|---|---|---|
| A | npm | hosted, proxy, group | npm registry API | npm, pnpm, yarn |
| A | PyPI | hosted, proxy, group | PEP 503, 658, 691, 700 | pip, uv, twine |
| A | Helm | hosted, proxy, group | Helm chart repository | helm |
| A | OCI | in Docker repositories | OCI Distribution 1.1 | helm push, oras, cosign |
| B | NuGet | hosted, proxy, group | NuGet v3 | dotnet, nuget |
| B | Go | hosted, proxy, group | GOPROXY protocol | go |
| B | Terraform | hosted, proxy | provider and module registry protocol | terraform, tofu |
| C | Cargo | hosted, proxy, group | sparse index, registry API | cargo |
| C | RubyGems | hosted, proxy, group | RubyGems compact index | gem, bundler |
| C | Composer | hosted, proxy, group | Composer v2 repository | composer |
| D | Pub | hosted, proxy, group | pub repository v2 | dart |
| D | Swift | hosted, proxy | Swift package registry | swift |
| D | Conan | hosted, proxy | Conan 2 | conan |
| D | CocoaPods | proxy | CocoaPods CDN | pod |

- **OCI is not a separate format.** Docker repositories already store OCI images. What is missing is the referrers API, for
  signatures; the five failing conformance tests are about it. `helm push` gets a test of its own.
- **Access tokens.** Today an SSO token works for `/repository` downloads and Docker. Publishing packages with it needs a
  choice of "read" or "read and publish" when the token is made. Existing tokens stay read-only.
- **Safety.** Packages of others are untrusted: names cannot leave their folder, archives are read with limits on size and
  number of files, checksums are verified, and a proxy fetches only from addresses that the outbound rules allow.
- **Dependency confusion.** In a group, a name that exists in a hosted member is never taken from a proxy, unless the
  administrator allows it. This applies to npm, PyPI, NuGet, RubyGems, Composer and Cargo.
- **Minimum age** (FMT-020): a proxy can hide versions younger than a number of days, starting with npm and PyPI.

Each group ends with a release. After group A we decide whether D is worth it.

## Tests

| Part | How |
|---|---|
| Security | Unit tests, and requests with a forged `Host` against a running Nexus |
| Chart | `helm lint`, schema tests, then a new minikube cluster of its own: install, log in, push and pull, restart, upgrade, uninstall, install again with the same data |
| Look | Jest, both colour modes, keyboard, and every main task done once in Chrome |
| Formats | Unit tests, then the real tool: publish, install, install through the proxy with the source offline, install through the group, wrong password, missing permission |
| All | The existing tests of OIDC, Docker, Maven, APT and raw |

## Risks

- Many formats mean a lot of code to maintain. Hence the groups, and a decision after each.
- Sonatype publishes source later than its releases, so fixes for new weaknesses may have to be written here.
- A large change of the look makes merging harder. Hence tokens first, and few changed pages at a time.

## Tasks

Status: Pending, In Progress, Completed.

| ID | Task | Status |
|---|---|---|
| SEC-101 | Forced address used everywhere, switch on the page, no caching | Completed |
| SEC-102 | Tokens of deleted users: test, and fix if needed | Completed |
| K8S-001 | Helm chart with H2 | Completed |
| K8S-002 | Chart tested in a separate minikube cluster | In Progress: the rendered chart was installed, changed, removed and installed again with the same data. Missing: the same with `helm install`, `upgrade` and `uninstall`, and an ingress |
| DB-001 | PostgreSQL settings and tests | Pending |
| K8S-003 | PostgreSQL in the chart | Pending |
| UI-101 | Mockups to choose from | Pending |
| UI-102 | Tokens, name, logo, fixed colours | Pending |
| UI-103 | Side menu, pages without function hidden | Pending |
| UI-104 | Home | Pending |
| UI-105 | Create a repository | Pending |
| UI-106 | Settings pages | Pending |
| FMT-001 | npm, with the shared parts | Pending |
| FMT-002 | PyPI | Pending |
| FMT-003 | Helm | Pending |
| FMT-004 | OCI: referrers, `helm push`, `oras`, `cosign` | Pending |
| FMT-005 | Access tokens that may publish | Pending |
| FMT-006 | NuGet | Pending |
| FMT-007 | Go | Pending |
| FMT-008 | Terraform | Pending |
| FMT-009 | Cargo | Pending |
| FMT-010 | RubyGems | Pending |
| FMT-011 | Composer | Pending |
| FMT-012 | Pub, Swift, Conan, CocoaPods, if still wanted | Pending |
| FMT-020 | Minimum age of packages | Pending |

## Decisions that are yours

1. The name and logo of the product. Until then it stays "Nexus Repository Core with OpenID Connect".
2. The style, chosen from the mockups (UI-101).
3. After group A: which of the formats in group D.
