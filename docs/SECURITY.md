# Security

## Rules

- A person is identified by issuer and subject. Email and username never identify anyone.
- No claim grants a role. Only mappings made by an administrator do.
- An SSO account can never use the name of a local user, nor the other way round.
- Local login always remains; if it was turned off, a restart turns it on again.
- Secrets, codes and tokens are never logged and never returned by an API.

## Threats and tests

| Threat | Protection | Test |
|---|---|---|
| Login CSRF, callback moved to another browser | State bound to a single-use, short-lived cookie | `OidcServletTest`, `KeycloakLoginIT.aCallbackMovedToAnotherBrowserIsRefused` |
| Replay | Pending login consumed once; nonce | `KeycloakLoginIT.aCallbackCannotBeReplayed`, `OidcClientTest.rejectsInvalidNonce` |
| Stolen authorization code | PKCE S256, code not logged | `OidcClientTest.aCodeCannotBeRedeemedWithAnotherVerifier`, log tests |
| Forged or foreign token | Signature, algorithm, issuer, audience, expiry | `OidcClientTest.rejects*` |
| Session fixation | Earlier session is discarded | `KeycloakLoginIT.anEarlierSessionIsDiscardedNotPromoted` |
| Account takeover by name or email | Collision rules | `OidcAccountsTest` |
| Privilege escalation through role or group names | Explicit mapping, no default role | `OidcEffectivePermissionsTest`, `KeycloakLoginIT.nexusRolesNamedLikeProviderGroupsGrantNothing` |
| Credentials sent to another host | Redirects are never followed | `OidcClientTest.neverFollowsRedirectsFromAValidatedEndpoint` |
| Secrets in logs | Redaction, connections without logging | `OidcServletTest.nothingSecretIsLoggedEvenWhenEverythingIsTraced`, `KeycloakLoginIT.noLogReveals*` |
| Unauthorised administration | `nexus:*` on every operation, anti-CSRF token | `SsoAdministrationResourceTest.everyOperationTakesAnAdministrator`, `SsoAdministrationIT.onlyAdministratorsGetIn`, `otherSitesCannotUseAnAdministratorsSession` |
| Administrator rights given by mistake | Preview and confirmation for every role that leads to them | `OidcPrivilegedRolesTest`, `OidcAdministrationTest`, `SsoAdministrationIT.rolesThatRunScriptsNeedConfirmation` |
| Client secret read back or sent elsewhere | Never returned; a new issuer needs a new secret; the connection test sends none | `SsoAdministrationResourceTest`, `OidcSettingsTest`, `SsoAdministrationIT.settingsAreSavedWithoutEverShowingTheSecret` |
| Stolen access token | Repositories only (`/repository`, and `/v2` for Docker), expires, revocable, bound to username and account | `OidcTokensTest`, `SsoAdministrationIT.aTokenDownloadsAndDoesNothingElse` |
| Lockout | Enabling needs an active local administrator; nobody disables or deletes themselves | `OidcAdministrationTest` |
| Finding out why an account is refused | One message for every lack of access | `OidcServletTest.everyLackOfAccessLooksTheSame` |
| Redirect after logout to another site | Only the configured address is used, and the provider checks it | `OidcServletTest.logoutEndsTheSessionAtTheProviderToo` |

## Forged host names

Without further settings Nexus builds links from the address in the request, which a client can choose freely. Behind a
shared cache this can lead others to a foreign host. Set the capability *Base URL* and turn on *Always use this address*, or
start Nexus with `-Dnexus.base.url=https://nexus.example.com` and
`-Dorg.sonatype.nexus.internal.app.BaseUrlManagerImpl.force=true`; the Helm chart does this. Let the
reverse proxy accept only your own host name. Docker repositories with a port of their own keep the address of the client.
Tests: `BaseUrlCapabilityTest`, `RepositoryBrowseResourceTest`, `DockerChallengeTest`, `EnvironmentFilterTest`, and requests
with a forged `Host` against a running Nexus.

## Docker repositories

| Threat | Protection | Test |
|---|---|---|
| A login that outlives the account | Own tokens, valid for 5 minutes, that only say who the user is; the account and its rights are checked at each request | `DockerTokensTest`, `SsoAdministrationIT.aTokenWorksWithDockerToo` |
| A Docker token used elsewhere, or to get another one | Accepted below `/v2` only, and not at `/v2/token` | `aTokenWorksWithDockerToo`, script |
| Layers of images that a user may not read | A layer is served only through an image that refers to it. Foreign layers do not count, and in a proxy the other registry has to confirm it | `DockerReferenceDAOTest`, `DockerRestoreTest`, script |
| Forged content | Every digest is verified, for uploads and for what a proxy gets | OCI conformance suite, `DockerUpstreamTest` |
| Password of the other registry sent elsewhere | Only the registry and its token service get it, never the target of a redirect; no step back from https to http | `DockerUpstreamTest` |
| A proxy used to reach internal addresses | Nexus' own protection applies to the registry, to redirects and to the token service | `DockerUpstreamTest.doesNotFollowToForbiddenHosts` |
| The port of a repository as a way to the UI or REST API | It answers to `/v2` only | script |
| Uploads taken over by others | An upload belongs to its user, repository and image | `DockerUploadsTest.nobodyElseCanContinueAnUpload` |
| Clean-up that breaks images | Only what nothing refers to and is older than 24 hours, locked against pushes | script, see TEST_REPORT.md |

*Script* means a check against a running Nexus that is not part of the repository; see [TEST_REPORT.md](TEST_REPORT.md).

Whoever may read a group gets what is in its members, as with other formats. A name or password for another registry goes
to its token service, which the registry itself names.

## Why not `response_mode=form_post`

It would keep the code out of the address, but the callback would become a cross-site POST. Nexus rejects those, and the
login cookie would need `SameSite=None`. Both protections are worth more than the change, so the address is redacted.

## Revocation: what is immediate and what is not

| Event | Effect |
|---|---|
| Account deleted in Nexus | Sessions end at once. The person can return if the provider still lets them in |
| User refused at a later login (no group left) | All their sessions end at once |
| User disabled, or removed from a group, in Keycloak | **Not immediate.** Nexus learns of it at the next login; open sessions end at the maximum lifetime (default 8 hours) |
| Account disabled, mapping changed, or SSO switched off in Nexus | Sessions and access tokens stop at once |
| User disabled in Keycloak only | **Access token works until it expires** (default 30 days) |

To shut someone out at once: disable the account in Nexus, and disable them at the provider.

## Asking for the password again

Some stock actions, such as showing the NuGet API key, make users confirm their password. SSO users have none, so the
server refuses these actions to them and the UI explains why. Nothing bypasses the check.
