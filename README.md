<!--

    Sonatype Nexus (TM) Open Source Version
    Copyright (c) 2008-present Sonatype, Inc.
    All rights reserved. Includes the third-party code listed at http://links.sonatype.com/products/nexus/oss/attributions.

    This program and the accompanying materials are made available under the terms of the Eclipse Public License Version 1.0,
    which accompanies this distribution and is available at http://www.eclipse.org/legal/epl-v10.html.

    Sonatype Nexus (TM) Professional Version is available from Sonatype, Inc. "Sonatype" and "Sonatype Nexus" are trademarks
    of Sonatype, Inc. Apache Maven is a trademark of the Apache Software Foundation. M2eclipse is a trademark of the
    Eclipse Foundation. All other trademarks are the property of their respective owners.

-->

# Nexus Repository Core with OpenID Connect sign-in

This is an unofficial fork of [sonatype/nexus-public](https://github.com/sonatype/nexus-public) 3.98.1-01, neither made
nor supported by Sonatype. It adds sign-in with an OpenID Connect provider such as Keycloak, administered in the Nexus
UI, and download tokens for the users who sign in that way.

- [Guide for administrators and users](public/common/components/security/nexus-oauth2-plugin/README.md)
- [Everything that was done, in one document](docs/PROJECT_REPORT.md)
- [Install and try it out](docs/INSTALLATION.md), [build and run it with Docker](docs/DOCKER.md)
- [Release notes](docs/RELEASE_NOTES.md), [changelog](docs/CHANGELOG.md), [test report](docs/TEST_REPORT.md)
- [Architecture](docs/ARCHITECTURE.md), [security](docs/SECURITY.md), [licences](docs/THIRD_PARTY.md)

To build this fork, follow [docs/INSTALLATION.md](docs/INSTALLATION.md). The text below is upstream's.

# Sonatype Nexus Repository Core

Sonatype Nexus Repository is the single source of truth for all your internal and third-party binaries, components, and packages. Integrate all your development tools into a centralized binary repository manager so that you can choose the best open source components, optimize your build performance, and ship code quickly while increasing visibility across your SDLC.

This is the open source codebase of Nexus Repository Core. This contains functionality for maven, raw, and APT repository formats, and uses an embedded H2 database that is appropriate for small workloads.

For a fully-featured version of Nexus Repository, download the Community Edition binary from https://www.sonatype.com/products/nexus-community-edition-download. Community Edition includes additional format support such as npm, Docker, NuGet, PyPI and many others. It also allows use of an external PostgreSQL database that allows you to deploy Nexus Repository under Kubernetes.

#### Issues

If you are using Nexus Repository Core or Community Edition and need to report an issue or request an enhancement, [open an issue here](https://github.com/sonatype/nexus-public/issues).

For help with Nexus Repository Core or Community Edition, please join the [Sonatype Community](https://community.sonatype.com/) to get tips and tricks from other users.

To report a security vulnerability, please see https://www.sonatype.com/report-a-security-vulnerability

Sonatype Nexus Repository Pro customers can contact our world-class support team at https://support.sonatype.com/.

## Build Requirements

Builds use Apache Maven and require Java 21 or later. Apache Maven wrapper scripts are included in the source tree.

## Building From Source

Released versions are tagged and branched using a name of the form `release-{version}`. For example: `release-3.89.0-09`

To build a tagged release, first fetch all tags:

```shell
git fetch --tags
```

Then checkout the remote branch you want. For example:

```shell
git checkout -b release-3.89.0-09 origin/release-3.89.0-09 --
```

### Initialize Yarn Workspaces

Before building with Maven, initialize the Yarn workspaces (required for frontend modules):

```shell
# Enable corepack (ships with Node.js 16.10+)
corepack enable

# Install workspace dependencies
corepack yarn install
```

### Build

Build using the included Maven wrapper script:

```shell
./mvnw clean install -Ppublic
```

## Running

To run Nexus Repository Core after building:

1. Navigate to `public/selfhosted/assemblies/nexus-repository-core/target/assembly`
2. Run `java -jar bin/nexus-repository-core-*.jar`

The application will create a sonatype-work directory at `public/selfhosted/assemblies/nexus-repository-core/target/sonatype-work`, 
which will contain the default administrator credentials, database, and file blobstore.

## License

This project is licensed under the Eclipse Public License - v 1.0, you can read the full text [here](LICENSE.txt)
