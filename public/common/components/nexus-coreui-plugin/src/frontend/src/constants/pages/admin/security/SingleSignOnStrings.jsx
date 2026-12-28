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
      description: 'Configure OpenID Connect and manage SSO access',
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
      PROVIDER: 'Provider',
      CLAIMS: 'User Claims',
      LIFETIMES: 'Sessions and Tokens',
      ADVANCED: 'Advanced',
      PROPERTIES_NOTICE: 'These settings come from nexus.properties. Saving them here overrides the properties.',
      ENABLED: {
        LABEL: 'Single sign-on',
        SUBLABEL: 'Local accounts can still log in',
        CHECKBOX: 'Enable single sign-on'
      },
      PROVIDER_NAME: {LABEL: 'Provider name', SUBLABEL: 'Shown on the login button'},
      ISSUER: {LABEL: 'Issuer URL', SUBLABEL: 'Example: https://idp.example.com/realms/main'},
      CLIENT_ID: {LABEL: 'Client ID'},
      CLIENT_SECRET: {
        LABEL: 'Client secret',
        KEEP: 'Leave empty to keep the current secret',
        NEW: 'Stored encrypted'
      },
      REDIRECT_URI: {LABEL: 'Redirect URI', SUBLABEL: 'Register this URL with your provider: https://nexus.example.com/oidc/callback'},
      SCOPES: {LABEL: 'Scopes', SUBLABEL: 'Separated by spaces'},
      USERNAME_CLAIM: {LABEL: 'Username claim'},
      EMAIL_CLAIM: {LABEL: 'Email claim'},
      GROUPS_CLAIM: {LABEL: 'Groups claim'},
      ALGORITHMS: {LABEL: 'Allowed signature algorithms', SUBLABEL: 'Separated by commas'},
      SESSION_LIFETIME: {LABEL: 'Session lifetime in minutes', SUBLABEL: 'Users must log in again after this time'},
      TOKEN_LIFETIME: {LABEL: 'Access token lifetime in days', SUBLABEL: 'Enter 0 to disable access tokens'},
      PROVIDER_LOGOUT: {LABEL: 'Logout', CHECKBOX: 'Also log out of the provider'},
      TEST: 'Test Configuration',
      TESTING: 'Testing\u2026',
      TEST_PASSED: 'Connection successful. The client secret is not tested.',
      TEST_FAILED: 'Connection failed'
    },
    CHECKS: {
      localLogin: 'Local login',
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
        LAST_LOGIN: 'Last login',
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
      TABS: {
        OVERVIEW: 'Overview',
        ROLES: 'Roles',
        ACTIVITY: 'Activity'
      },
      NAME: 'Name',
      SESSIONS: 'Active sessions',
      TOKEN: 'Access token',
      TOKEN_UNTIL: (date) => `Valid until ${date}`,
      GROUP_ROLES: 'Group Roles',
      GROUP_ROLES_NOTE: 'Inherited from provider groups. Edit them in Group Mappings.',
      ASSIGNED_ROLES: 'Direct Roles',
      ASSIGNED_ROLES_NOTE: 'Added to the group roles. Login still requires a mapped group.',
      AVAILABLE: 'Available',
      ASSIGNED: 'Assigned',
      SAVE_ROLES: 'Save Roles',
      PERMISSIONS: 'Effective Permissions',
      NO_EVENTS: 'No recent activity',
      EVENT: {TIME: 'Time', TYPE: 'Event', INITIATOR: 'By', DETAIL: 'Details'},
      YOU: 'You cannot disable or delete your own account.',
      ENABLE: 'Enable Account',
      DISABLE: 'Disable Account',
      END_SESSIONS: 'End Sessions',
      REVOKE_TOKEN: 'Revoke Token',
      DELETE: 'Delete Account',
      CONFIRM_DISABLE: 'Disable',
      CONFIRM_END_SESSIONS: 'End Sessions',
      CONFIRM_REVOKE: 'Revoke',
      CONFIRM_DELETE: 'Delete',
      DISABLE_WARNING: (id) => `${id} will be logged out and lose access immediately.`,
      END_SESSIONS_WARNING: (id) => `${id} will be logged out everywhere but can log in again. To block access, disable the account instead.`,
      REVOKE_TOKEN_WARNING: (id) => `Clients that use this token will stop working. Only ${id} can create a new one.`,
      DELETE_WARNING: (id) => `This deletes the roles, token and history of ${id}. To block access, disable the account instead.`
    },
    PRIVILEGED: {
      TITLE: 'Confirm Administrator Access',
      WARNING: 'This change grants or removes administrator access.'
    },
    MAPPINGS: {
      DESCRIPTION: 'Assign Nexus roles to provider groups. Group names are case-sensitive.',
      EMPTY: "No group mappings. SSO users can't log in yet.",
      ADD: 'Add Mapping',
      ADD_TITLE: 'Add Group Mapping',
      EDIT_TITLE: 'Edit Group Mapping',
      REMOVE_TITLE: 'Remove Group Mapping',
      EDIT_BUTTON: 'Edit',
      REMOVE_BUTTON: 'Remove',
      EDIT: (group) => `Edit mapping of ${group}`,
      REMOVE: (group) => `Remove mapping of ${group}`,
      GROUP: 'Provider group',
      ROLES: 'Nexus roles',
      USERS: 'Users',
      ACTIONS: 'Actions',
      DELETED_ROLE: 'deleted',
      PRIVILEGED: 'administrator',
      AVAILABLE: 'Available',
      SELECTED: 'Assigned',
      REVIEW: 'Review',
      REVIEW_TITLE: 'Review Changes',
      REVIEW_NOTE: "Based on users' groups at their last login",
      REPLACES: (roles) => `Replaces the current roles: ${roles}`,
      AFFECTS_YOU: 'You will lose some of your own roles.',
      NOBODY: 'No users are affected',
      GAINS: 'Gains',
      LOSES: 'Loses',
      LOSES_ACCESS: 'all access',
      SAVE: 'Save Mapping'
    },
    DIAGNOSTICS: {
      REFRESH: 'Run Checks',
      CHECKS: 'Checks',
      LAST_SUCCESS: 'Last Successful Login',
      SINCE_START: 'None since the last restart',
      FAILURES: 'Recent Failures',
      NO_FAILURES: 'None since the last restart',
      FAILURE: {TIME: 'Time', REFERENCE: 'Reference', REASON: 'Reason', MESSAGE: 'Details', COUNT: 'Count'}
    }
  }
};
