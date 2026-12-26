/*
 * Sonatype Nexus (TM) Open Source Version
 * Copyright (c) 2008-present Sonatype, Inc.
 * All rights reserved. Includes the third-party code listed at http://links.sonatype.com/products/nexus/oss/attributions.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse Public License Version 1.0,
 * which accompanies this distribution and is available at http://www.eclipse.org/legal/epl-v10.html.
 *
 * Sonatype Nexus (TM) Professional Version is available from Sonatype, Inc. "Sonatype" and "Sonatype Nexus" are trademarks
 * of Sonatype, Inc. Apache Maven is a trademark of the Apache Software Foundation. M2eclipse is a trademark of the
 * Eclipse Foundation. All other trademarks are the property of their respective owners.
 */
package org.sonatype.nexus.plugins.oauth2;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

import javax.annotation.Nullable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Holds the OIDC configuration. Invalid settings disable OIDC login instead of failing startup, so that a mistake here
 * can never lock out the local administrator.
 */
@Component
@ConditionalOnOidcEnabled
class OidcSettings
{
  private static final Logger log = LoggerFactory.getLogger(OidcSettings.class);

  @Nullable
  private final OidcConfiguration configuration;

  @Autowired
  OidcSettings(final Environment environment) {
    this((UnaryOperator<String>) environment::getProperty);
  }

  OidcSettings(final UnaryOperator<String> properties) {
    OidcConfiguration loaded = null;
    try {
      loaded = OidcConfiguration.load(properties);
      log.info("OIDC login configured: {}", loaded);
    }
    catch (IllegalArgumentException e) {
      log.error("OIDC login is disabled because its configuration is invalid: {}", e.getMessage());
    }
    this.configuration = loaded;
  }

  Optional<OidcConfiguration> get() {
    return Optional.ofNullable(configuration);
  }

  /** Nexus role IDs currently mapped to the account's groups. */
  Set<String> rolesOf(final OidcIdentityData account) {
    Set<String> roles = new LinkedHashSet<>();
    if (configuration != null) {
      account.getGroupNames()
          .forEach(group -> roles.addAll(configuration.groupRoles().getOrDefault(group, Set.of())));
    }
    return roles;
  }
}
