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
import {faKey} from '@fortawesome/free-solid-svg-icons';

export default {
  DOWNLOAD_TOKEN: {
    MENU: {
      text: 'Download Token',
      description: 'Use repositories from Maven, curl and other tools without a password',
      icon: faKey
    },
    INSTRUCTIONS: 'You signed in with single sign-on, so you have no password in Nexus Repository. Give your tools this token instead, together with your username. It opens repositories with the permissions you have, and nothing else.',
    NONE: 'You have no valid token.',
    VALID: (created, expires) => `Your token was created on ${created} and is valid until ${expires}.`,
    NOT_ALLOWED: 'Your administrator does not allow download tokens.',
    CREATE: 'Create Token',
    REPLACE: 'Replace Token',
    REVOKE: 'Revoke Token',
    REPLACE_WARNING: 'Tools that use your current token will stop working until you give them the new one.',
    REVOKE_WARNING: 'Tools that use your current token will stop working.',
    CONFIRM: 'Confirm',
    CANCEL: 'Cancel',
    CLOSE: 'Close',
    NEW: 'Your New Token',
    ONCE: 'Copy the token now. It cannot be shown again.',
    USERNAME: 'Username',
    TOKEN: 'Token',
    MAVEN: 'Server in Maven settings.xml',
    CURL: 'Download with curl, which asks for the token'
  }
};
