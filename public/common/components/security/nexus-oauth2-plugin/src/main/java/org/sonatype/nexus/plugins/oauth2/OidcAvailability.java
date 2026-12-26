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

import org.sonatype.nexus.common.app.FeatureFlags;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Says so when OIDC was asked for in a deployment that does not support it. Clustering needs no check here: this
 * edition refuses to start with it.
 */
@Component
class OidcAvailability
{
  private static final Logger log = LoggerFactory.getLogger(OidcAvailability.class);

  @Autowired
  OidcAvailability(final Environment environment) {
    if (environment.getProperty(OidcConfiguration.ENABLED, Boolean.class, false)
        && !environment.getProperty(FeatureFlags.SESSION_ENABLED, Boolean.class, true)) {
      log.error("OIDC login is not available: it needs server-side sessions, which {}=true replaces",
          FeatureFlags.JWT_ENABLED);
    }
  }
}
