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

/**
 * A refused login. The message is for the server log only; browsers get a generic page.
 */
class OidcLoginException
    extends Exception
{
  enum Reason
  {
    NOT_CONFIGURED(503),
    PROVIDER_UNAVAILABLE(502),
    PROVIDER_ERROR(401),
    INVALID_STATE(400),
    INVALID_TOKEN(401),
    INVALID_USERNAME(403),
    USERNAME_COLLISION(403),
    NOT_AUTHORIZED(403),
    ACCOUNT_DISABLED(403),
    INTERNAL_ERROR(500);

    private final int status;

    Reason(final int status) {
      this.status = status;
    }

    int status() {
      return status;
    }
  }

  private final Reason reason;

  OidcLoginException(final Reason reason, final String message) {
    super(message);
    this.reason = reason;
  }

  Reason getReason() {
    return reason;
  }
}
