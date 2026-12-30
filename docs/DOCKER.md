# Docker image

The `Dockerfile` builds Nexus from this source. Only Docker is needed, no Java or Maven.

## Use the published image

```shell
docker pull ghcr.io/galos147/nexus-oidc:1.0.0-rc4
```

It is built for amd64, and does not contain the Docker repositories of 1.0.0-rc5 yet; for those, build the image as below.
Use this name instead of `nexus-oidc:1.0.0-rc5` in the commands under [Run it](#run-it).

## Build

```shell
docker build -t nexus-oidc:1.0.0-rc5 .
```

The first build downloads all libraries and takes a while; later ones reuse them. Give Docker at least 6 GB of memory.
After a change to the code, build again with a new version as the tag. Do not use `latest`: you could not tell afterwards
what is running. The build does not run the tests.

If downloads fail with certificate errors, because a proxy or your company uses its own certificate authority, put those
certificates into one PEM file and pass it. They are used for the build only:

```shell
docker build --secret id=ca,src=ca.pem -t nexus-oidc:1.0.0-rc5 .
```

## Try it with a test Keycloak

```shell
docker compose -f docker/compose.yml up -d
docker compose -f docker/compose.yml exec nexus cat /nexus-data/admin.password
```

Open <http://localhost:8081>, log in as `admin` with that password, and set up single sign-on as described in
[INSTALLATION.md](INSTALLATION.md#try-single-sign-on). Ports 8081 and 8180 must be free. To stop it:

```shell
docker compose -f docker/compose.yml down      # keeps the data of Nexus
docker compose -f docker/compose.yml down -v   # deletes it
```

## Run it

```shell
docker run -d --name nexus -p 8081:8081 --stop-timeout 120 -v nexus-data:/nexus-data nexus-oidc:1.0.0-rc5
```

| What | How |
|---|---|
| Data | Volume `/nexus-data`. Without a named volume, a new container starts empty |
| User | 200, not root. A mounted directory must be writable for it |
| Port | 8081, plain http. Put a reverse proxy with https in front: single sign-on needs https everywhere but on localhost |
| Memory | Half of the container's memory goes to the Java heap; give it 4 GB. Other settings: `JAVA_OPTS` |
| Client secret | Enter it in the UI, or set `NEXUS_OIDC_CLIENT_SECRET`. Never build it into the image |
| Own certificate authority | Mount the certificates (`*.crt`, PEM) at `/certificates` |
| Encryption key for stored secrets | Mount a file and name it in `NEXUS_SECRETS_KEY_FILE`; without one Nexus uses a built-in key |
| Is it up? | `GET /service/rest/v1/status` answers 200 |

The key file looks like this. Set it up before you store secrets, and keep a copy: without it, they are lost.

```json
{"active": "key1", "keys": [{"id": "key1", "key": "a long random text"}]}
```

### Docker repositories

[Docker repositories](../public/common/components/formats/nexus-repository-docker/README.md) work through port 8081. If
one has a port of its own, publish that as well, for example with `-p 5000:5000`.

### With fewer rights

The image also runs with a read-only file system and without Linux capabilities. Add these options to `docker run`:

```shell
--read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges
```

## Kubernetes

There are no manifests here yet. What they have to respect:

- **One pod only**, a StatefulSet with `replicas: 1`. Two pods on the same data damage it.
- This edition stores its data in H2, a database in a file. Use a volume on block storage, not NFS. Give the pod time to
  stop (`terminationGracePeriodSeconds: 120`), and back up `/nexus-data` regularly. Sonatype recommends PostgreSQL for
  Kubernetes, which this edition does not offer.
- `securityContext`: `runAsNonRoot: true`, `runAsUser: 200`, `fsGroup: 200`. For the container also
  `readOnlyRootFilesystem: true` with an `emptyDir` at `/tmp`, `allowPrivilegeEscalation: false`, `capabilities.drop: [ALL]`.
- `httpGet` probes on `/service/rest/v1/status` (the image contains no `curl`), with a startup probe that allows a few minutes.
- An Ingress with https and a raised limit for uploads.
- The redirect URI is the public address: `https://nexus.example.com/oidc/callback`.

## Upgrade

Stop Nexus, back up `/nexus-data`, and start the new image with the same volume. To go back, use the previous image
**and** the backup.

## Tested

On 2026-12-26 with Docker 29 on Windows, amd64: the build from source; login, roles, tokens and disabling with the test
Keycloak; an orderly stop, and the same data in a new container; a provider with a private certificate authority, trusted
with the mounted certificate and refused without; the key file. Not tested: Kubernetes, arm64.

## Publishing the image

Pushing a version tag, such as `v1.0.0-rc5`, to GitHub starts `.github/workflows/docker-image.yml`. It builds the image,
checks that it starts, scans it with Trivy, and publishes it at `ghcr.io` with the version as its tag. It is as public as the repository.

A private registry is fine for your own use. Before offering the image to others, read about trademarks in
[THIRD_PARTY.md](THIRD_PARTY.md).
