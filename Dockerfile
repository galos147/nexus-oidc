# syntax=docker/dockerfile:1
#
# Sonatype Nexus (TM) Open Source Version
# Copyright (c) 2008-present Sonatype, Inc.
# All rights reserved. Includes the third-party code listed at http://links.sonatype.com/products/nexus/oss/attributions.
#
# This program and the accompanying materials are made available under the terms of the Eclipse Public License Version 1.0,
# which accompanies this distribution and is available at http://www.eclipse.org/legal/epl-v10.html.
#
# Sonatype Nexus (TM) Professional Version is available from Sonatype, Inc. "Sonatype" and "Sonatype Nexus" are trademarks
# of Sonatype, Inc. Apache Maven is a trademark of the Apache Software Foundation. M2eclipse is a trademark of the
# Eclipse Foundation. All other trademarks are the property of their respective owners.
#

# Builds Nexus with single sign-on from this source; needs nothing but Docker. How to use it: docs/DOCKER.md

FROM maven:3.9-eclipse-temurin-25 AS build
# needed by the version of Node that the build installs
RUN apt-get update && apt-get install -y --no-install-recommends libatomic1 && rm -rf /var/lib/apt/lists/*
WORKDIR /src
COPY . .
# "ca" is optional: certificates of a proxy or company to trust during the build. They do not end up in the image.
RUN --mount=type=secret,id=ca \
    --mount=type=cache,target=/root/.m2/repository \
    --mount=type=cache,target=/root/.yarn \
    set -e; \
    if [ -s /run/secrets/ca ]; then \
      export NODE_EXTRA_CA_CERTS=/run/secrets/ca; \
      mkdir /tmp/ca; csplit -s -z -f /tmp/ca/ -b '%03d.pem' /run/secrets/ca '/-----BEGIN CERTIFICATE-----/' '{*}'; \
      for c in /tmp/ca/*.pem; do \
        keytool -importcert -noprompt -cacerts -storepass changeit -alias "$(basename "$c")" -file "$c" >/dev/null 2>&1 || true; \
      done; \
    fi; \
    git init -q; \
    git -c user.name=build -c user.email=build@localhost commit -q --allow-empty -m build; \
    MAVEN_OPTS=-Xmx3g mvn -B -ntp -Ppublic -T 2 -DskipTests clean install; \
    cp -r public/selfhosted/assemblies/nexus-repository-core/target/assembly /nexus

FROM eclipse-temurin:25-jre
# Security updates that the base image does not have yet. Not needed here: pebble, a service manager of the base image, and
# the right of programs such as su to run as root.
RUN apt-get update \
    && DEBIAN_FRONTEND=noninteractive apt-get upgrade -y --no-install-recommends \
    && rm -rf /var/lib/apt/lists/* /usr/bin/pebble /var/lib/pebble \
    && find / -xdev -type f -perm /6000 -exec chmod a-s {} +
RUN groupadd -r -g 200 nexus \
    && useradd -r -u 200 -g nexus -d /nexus-data -s /usr/sbin/nologin nexus \
    && install -d -o nexus -g nexus /nexus-data
# owned by root, so that Nexus cannot change its own program
COPY --from=build /nexus /opt/nexus
COPY docker/entrypoint.sh /usr/local/bin/nexus-entrypoint.sh
WORKDIR /opt/nexus
USER 200:200
ENV JAVA_OPTS="-XX:MaxRAMPercentage=50"
VOLUME /nexus-data
EXPOSE 8081
ENTRYPOINT ["sh", "/usr/local/bin/nexus-entrypoint.sh"]
