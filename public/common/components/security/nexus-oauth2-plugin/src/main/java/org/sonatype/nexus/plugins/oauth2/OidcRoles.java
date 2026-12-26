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
import java.util.Set;

import org.sonatype.nexus.security.config.CRole;
import org.sonatype.nexus.security.config.SecurityConfigurationManager;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Answers which Nexus roles an account has through its groups. This is the only place where something the provider says
 * turns into permissions, and it takes an administrator's mapping to do so. Roles assigned directly to the user come on
 * top, by way of the local authorizing realm, but do not open the door: without a role from here nobody signs in.
 */
@Component
@ConditionalOnOidcAvailable
class OidcRoles
{
  private final OidcSettings settings;

  private final SecurityConfigurationManager securityConfiguration;

  @Autowired
  OidcRoles(final OidcSettings settings, final SecurityConfigurationManager securityConfiguration) {
    this.settings = requireNonNull(settings);
    this.securityConfiguration = requireNonNull(securityConfiguration);
  }

  /** Empty for a disabled account, one of an earlier provider, and for everybody while OIDC is switched off. */
  Set<String> of(final OidcIdentityData account) {
    Set<String> mapped = new LinkedHashSet<>();
    if (account.isEnabled()) {
      settings.get()
          .filter(configuration -> configuration.issuer().equals(account.getIssuer()))
          .ifPresent(configuration -> account.getGroupNames()
              .forEach(group -> mapped.addAll(configuration.groupRoles().getOrDefault(group, Set.of()))));
    }
    return existing(mapped);
  }

  boolean maySignIn(final OidcIdentityData account) {
    return !of(account).isEmpty();
  }

  /** The given role IDs without those that Nexus does not know. */
  Set<String> existing(final Set<String> roleIds) {
    Set<String> known = new LinkedHashSet<>();
    if (!roleIds.isEmpty()) {
      securityConfiguration.readRoles(roleIds).stream().map(CRole::getId).forEach(known::add);
    }
    return known;
  }
}
