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

## Why not `response_mode=form_post`

It would keep the code out of the address, but the callback would become a cross-site POST. Nexus rejects those, and the
login cookie would need `SameSite=None`. Both protections are worth more than the change, so the address is redacted.

## Revocation: what is immediate and what is not

| Event | Effect |
|---|---|
| Account deleted in Nexus | Sessions end at once. The person can return if the provider still lets them in |
| User refused at a later login (no group left) | All their sessions end at once |
| User disabled, or removed from a group, in Keycloak | **Not immediate.** Nexus learns of it at the next login; open sessions end at the maximum lifetime (default 8 hours) |
| Account disabled in Nexus | *(planned, USER-001)* |

To shut someone out at once: disable them in Keycloak, then delete the account in Nexus.
