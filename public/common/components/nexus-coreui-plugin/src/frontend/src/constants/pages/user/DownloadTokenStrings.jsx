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
      text: 'Access Token',
      description: 'Credentials for Maven, curl and other clients',
      icon: faKey
    },
    INSTRUCTIONS: 'Use this token with your username instead of a password. It has your repository permissions.',
    NONE: 'No active token',
    VALID: (created, expires) => `Created ${created}. Expires ${expires}.`,
    NOT_ALLOWED: 'Access tokens are disabled by your administrator.',
    CREATE: 'Create Token',
    REPLACE: 'Replace Token',
    REVOKE: 'Revoke Token',
    REPLACE_WARNING: 'Clients that use the current token will stop working until you update them.',
    REVOKE_WARNING: 'Clients that use this token will stop working.',
    CONFIRM_REPLACE: 'Replace',
    CONFIRM_REVOKE: 'Revoke',
    CANCEL: 'Cancel',
    CLOSE: 'Close',
    NEW: 'New Access Token',
    ONCE: "Copy this token now. You won't see it again.",
    USERNAME: 'Username',
    TOKEN: 'Token',
    MAVEN: 'Maven settings.xml',
    CURL: 'curl (prompts for the token)'
  }
};
