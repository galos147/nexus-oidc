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

import java.util.Map;
import java.util.Optional;

import org.sonatype.nexus.rapture.StateContributor;
import org.sonatype.nexus.security.realm.RealmManager;

import org.apache.shiro.SecurityUtils;
import org.apache.shiro.subject.PrincipalCollection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Tells the login page to offer SSO, which it does next to the local login form.
 */
@Component
@ConditionalOnOidcAvailable
class OidcStateContributor
    implements StateContributor
{
  private final OidcSettings settings;

  private final RealmManager realmManager;

  @Autowired
  OidcStateContributor(final OidcSettings settings, final RealmManager realmManager) {
    this.settings = requireNonNull(settings);
    this.realmManager = requireNonNull(realmManager);
  }

  @Override
  public Map<String, Object> getState() {
    Optional<OidcConfiguration> usable = settings.get().filter(any -> realmManager.isRealmEnabled(OidcRealm.NAME));
    return Map.of(
        "ssoAdministration", true,
        "oauth2Enabled", usable.isPresent(),
        "ssoProviderName", usable.map(OidcConfiguration::providerName).orElse(""),
        "ssoProviderLogout", usable.filter(OidcConfiguration::providerLogout).isPresent(),
        "ssoDownloadToken", isSsoUser()
            && usable.filter(configuration -> configuration.tokenLifetime().isPositive()).isPresent());
  }

  private static boolean isSsoUser() {
    PrincipalCollection principals = SecurityUtils.getSubject().getPrincipals();
    return principals != null && principals.getRealmNames().contains(OidcRealm.NAME);
  }
}
