# Release checklist for 1.0.0-rc4

Overall status: **READY** for a controlled internal pilot. Not reviewed for production, see the end of the page.
Evidence: [TEST_REPORT.md](TEST_REPORT.md), [TASKS.md](TASKS.md).

- [x] Native OIDC login works (TEST-004)
- [x] Local login works (TEST-004), also while the provider is down (checked by script, no automated test)
- [x] SSO users are managed in the Nexus UI (UI-003, UI-004)
- [x] Roles and group mappings are managed in the Nexus UI (UI-004, UI-005)
- [x] Users without permission cannot reach SSO administration, in UI and API (TEST-002)
- [x] Disabling a user and ending sessions work (USER-001, SESSION-001)
- [x] Access tokens work and are limited as designed (TOKEN-001)
- [x] No credential or token in logs or API responses (SEC-001, TEST-002)
- [x] Security and regression tests pass (TEST-005); 9 UI tests fail in upstream's own source too
- [x] Full clean build passes (TEST-005)
- [x] Keycloak end-to-end tests pass (TEST-004)
- [x] Documentation is complete (DOC-001, DOC-002)
- [x] Licences, attribution and Sonatype trademarks reviewed (REL-001)
- [x] Secret scan is clean, `.gitignore` reviewed, no generated files (REL-001); a pattern search over every commit
- [x] Known limitations are listed (REL-002)
- [x] Upstream history and Maven versions unchanged (REL-001)
- [x] Trivy finds no critical or high vulnerability with a fix in the Docker image
- [x] Pushed to GitHub at the owner's request, and the Docker image published

Before production: an independent security review, a trial with the real provider over https, a trial upgrade on a copy
of the real data, and legal advice on the use of the Sonatype names, as this repository is public.
