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

/**
 * A setting that is missing or unsafe. The message never contains the client secret.
 */
class InvalidSettingException
    extends IllegalArgumentException
{
  private static final Map<String, String> SECRET_SOURCES = Map.of(
      OidcConfiguration.CLIENT_SECRET_ENV, "clientSecret",
      OidcConfiguration.CLIENT_SECRET_FILE, "clientSecret");

  private final String setting;

  private final boolean missing;

  InvalidSettingException(final String setting, final String problem, final boolean missing) {
    super(setting + " " + problem);
    this.setting = setting;
    this.missing = missing;
  }

  /** Whether there is no value at all, as opposed to a wrong one. */
  boolean isMissing() {
    return missing;
  }

  /** The setting as the user interface calls it: {@code nexus.oidc.redirect-uri} is {@code redirectUri}. */
  String field() {
    if (SECRET_SOURCES.containsKey(setting)) {
      return SECRET_SOURCES.get(setting);
    }
    StringBuilder field = new StringBuilder();
    for (String word : setting.substring(setting.lastIndexOf('.') + 1).split("-")) {
      field.append(field.isEmpty() ? word : Character.toUpperCase(word.charAt(0)) + word.substring(1));
    }
    return field.toString();
  }

  /** What is wrong, for display next to the field. */
  String problem() {
    return getMessage().substring(setting.length() + 1);
  }
}
