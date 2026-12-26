#!/bin/sh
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

# Starts Nexus. Certificates mounted at /certificates (*.crt, PEM) are trusted in addition to those of Java. The script of
# the base image does this in a way that Nexus cannot read.
set -e
mkdir -p /nexus-data/tmp

if ls /certificates/*.crt >/dev/null 2>&1; then
  store=/nexus-data/tmp/truststore
  rm -f "$store"
  cp "$JAVA_HOME/lib/security/cacerts" "$store"
  chmod u+w "$store"
  parts=$(mktemp -d)
  for file in /certificates/*.crt; do
    name=$(basename "$file" .crt)
    # a file may hold several certificates, keytool reads the first one only
    csplit -s -z -f "$parts/$name-" -b '%03d' "$file" '/-----BEGIN CERTIFICATE-----/' '{*}'
  done
  for part in "$parts"/*; do
    grep -q 'BEGIN CERTIFICATE' "$part" || continue
    keytool -importcert -noprompt -keystore "$store" -storepass changeit -alias "mounted-$(basename "$part")" \
      -file "$part" 2>/dev/null
    echo "Trusting certificate $(basename "$part")"
  done
  rm -rf "$parts"
  # no password: these are public certificates, and Nexus refuses one for a store that has none
  JAVA_OPTS="$JAVA_OPTS -Djavax.net.ssl.trustStore=$store"
fi

# shellcheck disable=SC2086 # several options in one variable
exec java $JAVA_OPTS -Dkaraf.data=/nexus-data -Djava.io.tmpdir=/nexus-data/tmp -jar bin/nexus-repository-core-*.jar "$@"
