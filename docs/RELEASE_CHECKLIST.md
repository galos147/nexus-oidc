# Release checklist for 1.0.0-rc1

Overall status: **NOT READY**. It stays so until every box is ticked with evidence.

- [ ] Native OIDC login works (TEST-004)
- [ ] Local login works, also while the provider is down (TEST-004)
- [ ] SSO users are managed in the Nexus UI (UI-003, UI-004)
- [ ] Roles and group mappings are managed in the Nexus UI (UI-004, UI-005)
- [ ] Users without permission cannot reach SSO administration, in UI and API (TEST-002)
- [ ] Disabling a user and ending sessions work (USER-001, SESSION-001)
- [ ] Download tokens work and are limited as designed (TOKEN-001)
- [ ] No credential or token in logs or API responses (SEC-001, TEST-002)
- [ ] Security and regression tests pass (TEST-005)
- [ ] Full clean build passes (TEST-005)
- [ ] Keycloak end-to-end tests pass (TEST-004)
- [ ] Documentation is complete (DOC-001, DOC-002)
- [ ] Licences, attribution and Sonatype trademarks reviewed (REL-001)
- [ ] Secret scan is clean, `.gitignore` reviewed, no generated files (REL-001)
- [ ] Known limitations are listed (REL-002)
- [ ] Upstream history and Maven versions unchanged (REL-001)
- [ ] Nothing pushed or published without the owner's decision
