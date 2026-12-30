# nexus-repository-docker

Docker repositories for Nexus Repository Core: your own images (hosted), those of other registries (proxy), and several
repositories under one address (group). Written from the public specifications of the Open Container Initiative (OCI) and
the Docker Registry API V2; it contains nothing of Sonatype's own Docker format, and is not compatible with its data.

Contents: [Reach a repository](#reach-a-repository) · [Log in](#log-in) · [Hosted](#hosted) · [Proxy](#proxy) ·
[Group](#group) · [Free disk space](#free-disk-space) · [REST API](#rest-api) · [Limitations](#limitations)

How it is built: [ARCHITECTURE.md](../../../../../docs/ARCHITECTURE.md#module-nexus-repository-docker). What it protects
against: [SECURITY.md](../../../../../docs/SECURITY.md#docker-repositories).

## Reach a repository

| | Address of an image | Needs |
|---|---|---|
| By path, always | `nexus.example.com/my-repo/app:1.0` | Nexus at the root of its host, because clients always ask for `/v2/` there. Lower case repository name |
| By a port of its own | `nexus.example.com:5000/app:1.0` | *HTTP* or *HTTPS* port in the repository. In a container, publish that port too |

Its own port serves images only, not the UI or the REST API. An HTTPS port needs HTTPS to be set up in Nexus itself.
Docker insists on https except for `localhost`; behind a reverse proxy, let it send `X-Forwarded-Proto` and `Host`, and
allow large uploads.

For a host name of its own, such as `docker.example.com/app:1.0`, let the reverse proxy send that host to the port of the
repository. Sending it to `/repository/my-repo/` on port 8081, as older guides for Nexus describe, does not work here.

```shell
docker login nexus.example.com
docker tag app:1.0 nexus.example.com/my-repo/app:1.0
docker push nexus.example.com/my-repo/app:1.0
docker pull nexus.example.com/my-repo/app:1.0
```

## Log in

Local users log in with their password, SSO users with their username and
[access token](../../security/nexus-oauth2-plugin/README.md#access-tokens). No realm has to be activated.

Pulling without login works if *Security > Anonymous Access* is on, its user may read the repository, and the repository
allows it (*Allow anonymous Docker pulls*; in the new UI, *Force Basic Authentication* off).

Permissions are those of other formats: *read* to pull, *add* and *edit* to push, *delete* to delete. Content selectors see
paths such as `/v2/team/app/manifests/1.0`; a user limited to `/v2/team/app/` cannot get layers of other images either.

After an account was disabled or lost its rights, it is refused at the next request. After a password was changed or an
access token revoked, a client that had logged in before can go on for up to 5 minutes.

## Hosted

The deployment policy applies to tags. With *Disable redeploy*, a tag stays what it is; the tag `latest` can be exempted.
Uploads are collected in the data directory first, so it needs free space for the largest layer. An upload that nobody
continues is removed after 24 hours.

## Proxy

*Remote storage* is the address of the registry without `/v2`: `https://registry-1.docker.io` for Docker Hub,
`https://quay.io`, `https://ghcr.io`. For Docker Hub, `busybox` means `library/busybox`.

- Tags are checked again after *Maximum metadata age*. What is addressed by its digest never changes and is kept.
- If the registry cannot be reached, images in the cache can still be pulled.
- A layer is stored completely before the client gets it, so the first pull of a large image starts slowly.
- Docker Hub limits pulls. *Authentication* with an account there raises the limit; its answer is passed on.
- Nexus refuses registries in private networks until they are allowed, at
  `/service/rest/v1/security/ssrf-protection`.

## Group

Asks its members in their order; the first that has an image gives it. Lists of tags are combined. Groups are for pulling
only. Whoever may read the group gets what is in its members. Only members that do not allow anonymous pulls stay closed
to clients without a login.

## Free disk space

Deleting an image deletes its tag. Layers stay, because other images may share them, until the task **Docker - Delete unused
layers** runs. It keeps what was pushed or pulled in the last 24 hours, and can run at any time. Afterwards,
*Admin - Compact blob store* frees the space.

*Delete untagged images* also removes images that lost their tag because it moved on or a cleanup policy deleted it.
Without it, cleanup policies free little. Do not use it if images are pulled by their digest.

Cleanup policies can use age, last download and a pattern for paths.

## REST API

`/service/rest/v1/repositories/docker/hosted`, `/proxy` and `/group`, like those of other formats and described in
*API* in the UI:

```shell
curl -u admin -H 'Content-Type: application/json' https://nexus.example.com/service/rest/v1/repositories/docker/hosted -d '{
  "name": "my-repo", "online": true,
  "storage": {"blobStoreName": "default", "strictContentTypeValidation": true, "writePolicy": "ALLOW"},
  "docker": {"forceBasicAuth": true, "httpPort": 5000}}'
```

Search knows `docker.imageName`, `docker.imageTag` and `docker.contentDigest`.

## Limitations

Compared with what Sonatype's documentation says about its own Docker repositories, on 2026-12-30, this is missing:
pushing through a group, the registry API V1, subdomains, foreign layers of Windows images, the login of AWS ECR, the
referrers API (clients then store signatures as tags), Firewall, the separate format *OCI*, and more than one Nexus node.
`docker search` needs the API V1, so it does not work either.
