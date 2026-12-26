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
import {faUserShield} from '@fortawesome/free-solid-svg-icons';

export default {
  SSO: {
    MENU: {
      text: 'Single Sign-On',
      description: 'Let users sign in with an OpenID Connect provider and manage what they may do',
      icon: faUserShield
    },
    TABS: {
      CONFIGURATION: 'Configuration',
      USERS: 'Users',
      MAPPINGS: 'Group Mappings',
      DIAGNOSTICS: 'Diagnostics'
    },
    NONE: 'None',
    NEVER: 'Never',
    CANCEL: 'Cancel',
    CONFIRM: 'Confirm',
    CONFIGURATION: {
      PROPERTIES_NOTICE: 'These settings come from nexus.properties. Once you save them here, the properties no longer apply.',
      ENABLED: {
        LABEL: 'Single sign-on',
        SUBLABEL: 'Signing in with a local account always remains possible',
        CHECKBOX: 'Enable single sign-on'
      },
      PROVIDER_NAME: {LABEL: 'Provider name', SUBLABEL: 'Shown on the sign-in button'},
      ISSUER: {LABEL: 'Issuer URL', SUBLABEL: 'Exactly as the provider writes it, for example https://idp.example.com/realms/main'},
      CLIENT_ID: {LABEL: 'Client ID'},
      CLIENT_SECRET: {
        LABEL: 'Client secret',
        KEEP: 'A secret is stored and cannot be shown. Leave this empty to keep it.',
        NEW: 'Stored encrypted, and never shown again'
      },
      REDIRECT_URI: {LABEL: 'Redirect URI', SUBLABEL: 'The address of this Nexus Repository followed by /oidc/callback. Register the same at the provider.'},
      SCOPES: {LABEL: 'Scopes', SUBLABEL: 'Separated by spaces'},
      USERNAME_CLAIM: {LABEL: 'Username claim'},
      EMAIL_CLAIM: {LABEL: 'Email claim'},
      GROUPS_CLAIM: {LABEL: 'Groups claim'},
      ALGORITHMS: {LABEL: 'Allowed signature algorithms', SUBLABEL: 'Separated by commas'},
      SESSION_LIFETIME: {LABEL: 'Session lifetime in minutes', SUBLABEL: 'After this time users sign in again, which also updates their groups'},
      TOKEN_LIFETIME: {LABEL: 'Download token lifetime in days', SUBLABEL: 'For Maven, curl and other tools; 0 allows no tokens'},
      PROVIDER_LOGOUT: {LABEL: 'Signing out', CHECKBOX: 'Also offer to sign out at the provider'},
      TEST: 'Test Configuration',
      TESTING: 'Testing\u2026',
      TEST_NOTE: 'The test contacts the provider without the client secret. Only a real sign-in can tell whether the secret is right.'
    },
    CHECKS: {
      localLogin: 'Local sign-in',
      localAdministrator: 'Local administrator',
      settings: 'Settings',
      realm: 'Realm',
      mappings: 'Group mappings',
      discovery: 'Provider discovery',
      issuer: 'Issuer',
      keys: 'Signing keys',
      OK: 'OK',
      PROBLEM: 'Problem',
      NAME: 'Check',
      RESULT: 'Result',
      MESSAGE: 'Details'
    },
    USERS: {
      EMPTY: 'No users found',
      SEARCH: 'Search by name or email',
      ALL_STATUSES: 'All statuses',
      ALL_ROLES: 'All roles',
      ALL_ISSUERS: 'All issuers',
      STATUS_LABEL: 'Filter by status',
      ROLE_LABEL: 'Filter by role',
      ISSUER_LABEL: 'Filter by issuer',
      TOTAL: (count) => `${count} ${count === 1 ? 'user' : 'users'}`,
      COLUMNS: {
        USERNAME: 'Username',
        EMAIL: 'Email',
        ISSUER: 'Issuer',
        SUBJECT: 'Subject',
        ROLES: 'Nexus roles',
        GROUPS: 'Provider groups',
        STATUS: 'Status',
        LAST_LOGIN: 'Last sign-in',
        CREATED: 'Created'
      },
      STATUS: {
        active: 'Active',
        disabled: 'Disabled',
        'no-access': 'No access'
      }
    },
    USER: {
      BACK: 'Back to users',
      IDENTITY: 'Identity',
      NAME: 'Name',
      ACCESS: 'Access',
      SESSIONS: 'Open sessions',
      TOKEN: 'Download token',
      TOKEN_UNTIL: (date) => `Valid until ${date}`,
      GROUP_ROLES: 'Roles from groups',
      GROUP_ROLES_NOTE: 'Change these under Group Mappings, or the groups at the provider.',
      ASSIGNED_ROLES: 'Roles assigned to this user',
      ASSIGNED_ROLES_NOTE: 'Added to those from groups. They do not let anybody in who has no mapped group.',
      AVAILABLE: 'Available',
      ASSIGNED: 'Assigned',
      SAVE_ROLES: 'Save Roles',
      PERMISSIONS: 'Effective permissions',
      EVENTS: 'Recent events',
      NO_EVENTS: 'Nothing recorded',
      EVENT: {TIME: 'Time', TYPE: 'Event', INITIATOR: 'By', DETAIL: 'Details'},
      YOU: 'This is your own account, so you cannot disable or delete it.',
      ENABLE: 'Enable Account',
      DISABLE: 'Disable Account',
      END_SESSIONS: 'End Sessions',
      REVOKE_TOKEN: 'Revoke Token',
      DELETE: 'Delete Account',
      DISABLE_WARNING: (id) => `${id} will be signed out at once, and can neither sign in nor use a download token.`,
      END_SESSIONS_WARNING: (id) => `${id} will be signed out everywhere, but can sign in again. To keep somebody out, disable the account.`,
      REVOKE_TOKEN_WARNING: (id) => `Tools that use the token of ${id} will stop working. A new one can be created by its owner only.`,
      DELETE_WARNING: (id) => `Assigned roles, the token and the history of ${id} will be lost. Somebody whose group is still mapped gets a new account at their next sign-in; to keep them out, disable the account instead.`
    },
    PRIVILEGED: {
      TITLE: 'Administrator Rights',
      WARNING: 'This gives or takes away roles that make somebody an administrator, or let them become one.'
    },
    MAPPINGS: {
      DESCRIPTION: 'Users get access only through groups that are mapped to roles here. Names of groups are case sensitive.',
      EMPTY: 'No group is mapped, so nobody can sign in with single sign-on',
      ADD: 'Add Mapping',
      EDIT_TITLE: 'Map a Group to Roles',
      EDIT: (group) => `Edit mapping of ${group}`,
      REMOVE: (group) => `Remove mapping of ${group}`,
      GROUP: 'Provider group',
      ROLES: 'Nexus roles',
      USERS: 'Users',
      ACTIONS: 'Actions',
      DELETED_ROLE: 'no longer exists',
      PRIVILEGED: 'administrator rights',
      AVAILABLE: 'Available',
      SELECTED: 'Mapped',
      REVIEW: 'Review Changes',
      REVIEW_TITLE: 'Review the Effect',
      REVIEW_NOTE: 'Based on the groups users had at their latest sign-in.',
      REPLACES: (roles) => `This replaces the roles the group is mapped to now: ${roles}`,
      AFFECTS_YOU: 'You would lose roles yourself.',
      NOBODY: 'No current user is affected.',
      GAINS: 'Gains',
      LOSES: 'Loses',
      LOSES_ACCESS: 'all access',
      SAVE: 'Save Mapping',
      REMOVE_BUTTON: 'Remove Mapping'
    },
    DIAGNOSTICS: {
      REFRESH: 'Run Checks',
      CHECKS: 'Checks',
      LAST_SUCCESS: 'Last successful sign-in',
      SINCE_START: 'None since Nexus Repository was started',
      FAILURES: 'Failed sign-ins since Nexus Repository was started',
      NO_FAILURES: 'None',
      FAILURE: {TIME: 'Time', REFERENCE: 'Reference', REASON: 'Reason', MESSAGE: 'Details', COUNT: 'Count'}
    }
  }
};
