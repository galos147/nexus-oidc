# Installation

To build and run with nothing but Docker, see [DOCKER.md](DOCKER.md).

## Build

You need Git, JDK 25 and Maven 3.9, about 10 GB of disk space, and access to Maven Central and the npm registry. The
build installs Node and Yarn for itself. There is no `mvnw` in the source tree, whatever the upstream README says.

```shell
git clone https://github.com/galos147/nexus-oidc.git
cd nexus-oidc
mvn -Ppublic -DskipTests clean install
```

On Linux, Node needs the library `libatomic1` (Debian, Ubuntu) or `libatomic` (Fedora, RHEL).

On Windows, clone to a short path such as `C:\src`, and run `git config --global core.longpaths true` first.

Behind a proxy that replaces certificates, the downloads fail with certificate errors. On Windows, this makes the build
trust what Windows trusts:

```powershell
$env:MAVEN_OPTS = "-Djavax.net.ssl.trustStoreType=Windows-ROOT"
$env:NODE_OPTIONS = "--use-system-ca"
```

## Run

```shell
cd public/selfhosted/assemblies/nexus-repository-core/target/assembly
java -Dkaraf.data=/path/to/data -jar bin/nexus-repository-core-3.98.1-01.jar
```

Nexus answers on <http://localhost:8081> after a minute or so. The first password of `admin` is in
`/path/to/data/admin.password`. Keep the data directory outside `target`, which the next build deletes.

To use the build on another computer, copy the directory `assembly`; it needs nothing but Java there.

## Try single sign-on

With Docker, start a Keycloak that is set up for tests:

```shell
docker compose -f public/common/components/security/nexus-oauth2-plugin/src/test/keycloak/docker-compose.yml up -d
```

It accepts Nexus on `http://localhost:8081` of the same computer. In Nexus, sign in as `admin`, then:

1. *Security > Single Sign-On > Group Mappings*: map `nexus-admins` to `nx-admin`.
2. *Configuration*: issuer `http://localhost:8180/realms/nexus`, client ID `nexus`, client secret
   `nexus-development-secret`, redirect URI `http://localhost:8081/oidc/callback`. Test, enable, save.
3. Sign out, and sign in with SSO as `alice`, password `alice-password`.

For real use, follow the [guide](../public/common/components/security/nexus-oauth2-plugin/README.md). It needs https.
