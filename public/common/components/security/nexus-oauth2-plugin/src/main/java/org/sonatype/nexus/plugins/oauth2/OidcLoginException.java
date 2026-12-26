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
    NOT_CONFIGURED(503, Advice.UNAVAILABLE),
    PROVIDER_UNAVAILABLE(502, Advice.UNAVAILABLE),
    PROVIDER_ERROR(401, Advice.FAILED),
    CANCELLED(401, Advice.CANCELLED),
    INVALID_STATE(400, Advice.EXPIRED),
    INVALID_TOKEN(401, Advice.FAILED),
    INVALID_USERNAME(403, Advice.NO_ACCESS),
    USERNAME_COLLISION(403, Advice.NO_ACCESS),
    NOT_AUTHORIZED(403, Advice.NO_ACCESS),
    ACCOUNT_DISABLED(403, Advice.NO_ACCESS),
    INTERNAL_ERROR(500, Advice.FAILED);

    private final int status;

    private final String advice;

    Reason(final int status, final String advice) {
      this.status = status;
      this.advice = advice;
    }

    /** What the user is told. It must not tell apart why somebody has no access. */
    String advice() {
      return advice;
    }

    int status() {
      return status;
    }
  }

  private static class Advice
  {
    static final String UNAVAILABLE =
        "Single sign-on is not available at the moment. Try again later, or sign in with a local account.";

    static final String FAILED = "Single sign-on could not be completed.";

    static final String CANCELLED = "The sign-in was cancelled.";

    static final String EXPIRED =
        "The sign-in took too long, was already completed, or was started in another browser.";

    static final String NO_ACCESS =
        "You have no access to this Nexus Repository. Ask its administrator, and give them the reference below.";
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
