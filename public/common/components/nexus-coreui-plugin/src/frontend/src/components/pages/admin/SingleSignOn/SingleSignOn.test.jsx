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
import React from 'react';
import {render, screen, waitFor, within} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import Axios from 'axios';
import {memoryLocationPlugin, servicesPlugin, UIRouter, UIRouterReact, UIView} from '@uirouter/react';
import {ExtJS} from '@sonatype/nexus-ui-plugin';

import UIStrings from '../../../../constants/UIStrings';
import SingleSignOn from './SingleSignOn';
import {adminRoutes} from '../../../../routerConfig/routes/adminRoutes';

jest.mock('axios', () => ({
  ...jest.requireActual('axios'),
  get: jest.fn(),
  put: jest.fn(),
  post: jest.fn(),
  delete: jest.fn()
}));

jest.mock('swagger-ui-react', () => jest.fn().mockReturnValue(null));

const {SSO: LABELS} = UIStrings;
const SSO = '/service/rest/internal/ui/sso';

const SETTINGS = {
  enabled: true,
  providerName: 'Example ID',
  issuer: 'https://idp.example.com',
  clientId: 'nexus',
  clientSecretSet: true,
  redirectUri: 'https://nexus.example.com/oidc/callback',
  scopes: 'openid profile email',
  usernameClaim: 'preferred_username',
  emailClaim: 'email',
  groupsClaim: 'groups',
  allowedAlgorithms: 'RS256',
  sessionLifetimeMinutes: '480',
  tokenLifetimeDays: '30',
  providerLogout: false,
  stored: true,
  problem: null
};

const ROLES = [{id: 'dev', name: 'dev'}, {id: 'nx-admin', name: 'nx-admin'}, {id: 'reader', name: 'reader'}];

const ALICE = {
  userId: 'alice',
  name: 'Alice Test',
  email: 'alice@example.com',
  issuer: 'https://idp.example.com',
  subject: 'subj\u20261234',
  roles: ['dev', 'reader'],
  groups: ['devs'],
  status: 'active',
  created: '2026-01-02T03:04:05Z',
  lastLogin: null
};

const DETAILS = {
  user: ALICE,
  groupRoles: ['dev'],
  assignedRoles: ['reader'],
  permissions: ['nexus:repository-view:*:*:read'],
  sessions: 2,
  tokenExpires: '2026-02-02T03:04:05Z',
  isYou: false,
  events: [{time: '2026-01-02T03:04:05Z', type: 'login', initiator: 'alice/127.0.0.1', detail: ''}]
};

const MAPPINGS = [
  {group: 'admins', roles: [{id: 'nx-admin', exists: true, privileged: true}], users: 1},
  {group: 'devs', roles: [{id: 'dev', exists: true, privileged: false}, {id: 'old', exists: false, privileged: false}], users: 2}
];

const refusal = (id, message) => ({response: {status: 400, data: [{id, message}]}});

describe('SingleSignOn', () => {
  let answers;
  let router;

  beforeEach(() => {
    jest.spyOn(ExtJS, 'setDirtyStatus').mockImplementation(() => {});
    jest.spyOn(ExtJS, 'showSuccessMessage').mockImplementation(() => {});
    jest.spyOn(ExtJS, 'showErrorMessage').mockImplementation(() => {});
    answers = {
      [`${SSO}/settings`]: SETTINGS,
      [`${SSO}/users`]: {users: [ALICE], total: 60, page: 1, pageSize: 25, issuers: ['https://idp.example.com']},
      [`${SSO}/users/alice`]: DETAILS,
      [`${SSO}/mappings`]: MAPPINGS,
      [`${SSO}/diagnostics`]: {
        checks: [{name: 'discovery', ok: true, message: 'found'}, {name: 'keys', ok: false, message: 'no key'}],
        lastSuccessTime: null,
        lastSuccessUserId: null,
        failures: [{time: '2026-01-02T03:04:05Z', reference: 'ref-1', reason: 'INVALID_STATE', message: 'late', count: 7}]
      },
      '/service/rest/internal/ui/roles': ROLES
    };
    Axios.get.mockImplementation((url) => Promise.resolve({data: answers[url]}));
  });

  /** Opens an address, as the browser does. */
  const visit = async (url) => {
    const {url: pattern, params} = adminRoutes.find(({name}) => name === 'admin.security.sso');
    router = new UIRouterReact();
    router.plugin(servicesPlugin);
    router.plugin(memoryLocationPlugin);
    router.stateRegistry.register({name: 'sso', url: pattern, params, component: SingleSignOn});
    router.urlService.url(url);
    render(<UIRouter router={router}><UIView /></UIRouter>);
    await screen.findByRole('tablist');
  };
  // the component repeats the text in a hidden element
  const tabOf = (name) => screen.getByRole('tab', {name: new RegExp(name)});
  const open = async (tab) => {
    await visit('/sso');
    userEvent.click(tabOf(tab));
    await waitFor(() => expect(tabOf(tab)).toHaveAttribute('aria-selected', 'true'));
  };
  const field = (label) => screen.getByLabelText(label, {exact: false});
  const button = (name) => screen.getByRole('button', {name});
  const dialog = () => within(screen.getByRole('dialog'));

  it('keeps the tab in the address', async () => {
    await open(LABELS.TABS.MAPPINGS);
    expect(router.urlService.url()).toBe('/sso?tab=mappings');
  });

  it.each([
    ['/sso?tab=users', LABELS.TABS.USERS],
    ['/sso', LABELS.TABS.CONFIGURATION],
    ['/sso?tab=unknown', LABELS.TABS.CONFIGURATION]
  ])('%s opens %s', async (url, tab) => {
    await visit(url);
    expect(tabOf(tab)).toHaveAttribute('aria-selected', 'true');
  });

  describe('configuration', () => {
    const secret = () => document.querySelector('input[type=password]');
    const loaded = async () => {
      await visit('/sso');
      await screen.findByDisplayValue('https://idp.example.com');
    };

    it('says that a secret is stored without showing it', async () => {
      await loaded();

      expect(secret()).toHaveValue('');
      expect(screen.getByText(LABELS.CONFIGURATION.CLIENT_SECRET.KEEP)).toBeInTheDocument();
    });

    it('keeps the secret unless a new one is given, and forgets that after saving', async () => {
      Axios.put.mockResolvedValue({data: {...SETTINGS, clientId: 'other'}});
      await loaded();

      userEvent.clear(screen.getByDisplayValue('nexus'));
      userEvent.type(screen.getByRole('textbox', {name: new RegExp(LABELS.CONFIGURATION.CLIENT_ID.LABEL)}), 'other');
      userEvent.click(button('Save'));
      await waitFor(() => expect(Axios.put).toHaveBeenCalledWith(`${SSO}/settings`,
          expect.objectContaining({clientId: 'other', clientSecret: ''})));

      await screen.findByDisplayValue('other');
      userEvent.type(secret(), 'n3w');
      userEvent.click(button('Save'));
      await waitFor(() => expect(Axios.put).toHaveBeenLastCalledWith(`${SSO}/settings`,
          expect.objectContaining({clientSecret: 'n3w'})));
      await waitFor(() => expect(secret()).toHaveValue(''));
    });

    it('does not enable an incomplete configuration', async () => {
      answers[`${SSO}/settings`] = {...SETTINGS, enabled: false, issuer: '', clientSecretSet: false, stored: false};
      await visit('/sso');
      const enable = await screen.findByRole('checkbox', {name: LABELS.CONFIGURATION.ENABLED.CHECKBOX});

      userEvent.click(enable);
      userEvent.click(button('Save'));

      expect(Axios.put).not.toHaveBeenCalled();
    });

    it('shows what the server refuses at its field', async () => {
      Axios.put.mockRejectedValue(refusal('redirectUri', 'Must use https'));
      await loaded();

      userEvent.type(screen.getByDisplayValue(SETTINGS.redirectUri), 'x');
      userEvent.click(button('Save'));

      expect(await screen.findByText('Must use https')).toBeInTheDocument();
    });

    it('opens the advanced settings when one of them is refused', async () => {
      Axios.put.mockRejectedValue(refusal('scopes', 'Must contain openid'));
      await loaded();
      const advanced = () => screen.getByText(LABELS.CONFIGURATION.ADVANCED).closest('details');
      const toggle = () => userEvent.click(screen.getByText(LABELS.CONFIGURATION.ADVANCED));
      toggle();
      userEvent.type(screen.getByDisplayValue(SETTINGS.scopes), ' x');
      toggle();
      expect(advanced()).not.toHaveAttribute('open');

      userEvent.click(button('Save'));

      expect(await screen.findByText('Must contain openid')).toBeInTheDocument();
      expect(advanced()).toHaveAttribute('open');
    });

    it('says that the connection works, until the settings change', async () => {
      Axios.post.mockResolvedValue({data: [{name: 'issuer', ok: true, message: 'fine'}]});
      await loaded();

      userEvent.click(button(LABELS.CONFIGURATION.TEST));
      expect(await screen.findByText(LABELS.CONFIGURATION.TEST_PASSED)).toBeInTheDocument();

      userEvent.type(screen.getByDisplayValue(SETTINGS.issuer), '/other');
      expect(screen.queryByText(LABELS.CONFIGURATION.TEST_PASSED)).not.toBeInTheDocument();
    });

    it('tests what is in the form without saving it', async () => {
      Axios.post.mockResolvedValue({data: [{name: 'issuer', ok: false, message: 'another issuer'}]});
      await loaded();

      userEvent.click(button(LABELS.CONFIGURATION.TEST));

      expect(await screen.findByText('Issuer: another issuer')).toBeInTheDocument();
      expect(screen.getByText(LABELS.CONFIGURATION.TEST_FAILED)).toBeInTheDocument();
      expect(Axios.post).toHaveBeenCalledWith(`${SSO}/settings/test`, expect.objectContaining({clientId: 'nexus'}));
      expect(Axios.put).not.toHaveBeenCalled();
    });
  });

  describe('users', () => {
    const openAlice = async () => {
      await open(LABELS.TABS.USERS);
      userEvent.click(await screen.findByRole('cell', {name: 'alice'}));
      await screen.findByRole('heading', {name: 'alice'});
    };

    it('lists users', async () => {
      await open(LABELS.TABS.USERS);

      const row = within((await screen.findByRole('cell', {name: 'alice'})).closest('tr'));
      ['alice@example.com', 'dev, reader', 'Active', 'Never']
          .forEach((text) => expect(row.getByText(text)).toBeInTheDocument());
      expect(screen.getByText('60 users')).toBeInTheDocument();
    });

    it('shows the rest on the page of the user', async () => {
      await openAlice();
      ['https://idp.example.com', 'subj\u20261234', 'devs'].forEach((text) => expect(screen.getByText(text)).toBeInTheDocument());

      userEvent.click(tabOf(LABELS.USER.TABS.ACTIVITY));
      expect(screen.getByRole('cell', {name: 'Login'})).toBeInTheDocument();
      expect(screen.getByRole('cell', {name: 'alice/127.0.0.1'})).toBeInTheDocument();
    });

    it('searches, filters and pages on the server', async () => {
      await open(LABELS.TABS.USERS);
      await screen.findByRole('cell', {name: 'alice'});
      expect(Axios.get).toHaveBeenCalledWith(`${SSO}/users`, {params: {page: 1, pageSize: 25}});

      userEvent.click(button(/page 2|^2$/i));
      await waitFor(() => expect(Axios.get).toHaveBeenLastCalledWith(`${SSO}/users`, {params: {page: 2, pageSize: 25}}));

      userEvent.selectOptions(field(LABELS.USERS.STATUS_LABEL), 'disabled');
      userEvent.selectOptions(field(LABELS.USERS.ROLE_LABEL), 'dev');
      userEvent.type(screen.getByPlaceholderText(LABELS.USERS.SEARCH), 'al');
      await waitFor(() => expect(Axios.get).toHaveBeenLastCalledWith(`${SSO}/users`,
          {params: {search: 'al', status: 'disabled', role: 'dev', page: 1, pageSize: 25}}));
    });

    it('disables an account only after confirmation', async () => {
      Axios.put.mockResolvedValue({data: {...DETAILS, user: {...ALICE, status: 'disabled'}}});
      await openAlice();

      userEvent.click(button(LABELS.USER.DISABLE));
      expect(Axios.put).not.toHaveBeenCalled();
      userEvent.click(dialog().getByRole('button', {name: LABELS.USER.CONFIRM_DISABLE}));

      expect(await screen.findByRole('button', {name: LABELS.USER.ENABLE})).toBeInTheDocument();
      expect(Axios.put).toHaveBeenCalledWith(`${SSO}/users/alice/status`, {enabled: false});
    });

    it.each([
      [LABELS.USER.END_SESSIONS, 'sessions', LABELS.USER.CONFIRM_END_SESSIONS],
      [LABELS.USER.REVOKE_TOKEN, 'token', LABELS.USER.CONFIRM_REVOKE]
    ])('%s after confirmation', async (name, path, confirm) => {
      Axios.delete.mockResolvedValue({data: {...DETAILS, sessions: 0, tokenExpires: null}});
      await openAlice();

      userEvent.click(button(name));
      userEvent.click(dialog().getByRole('button', {name: confirm}));

      await waitFor(() => expect(button(name)).toBeDisabled());
      expect(Axios.delete).toHaveBeenCalledWith(`${SSO}/users/alice/${path}`);
    });

    it('asks again before administrator rights are given', async () => {
      Axios.put.mockRejectedValueOnce(refusal('confirmed', 'Must be confirmed'));
      Axios.put.mockResolvedValueOnce({data: {...DETAILS, assignedRoles: ['nx-admin', 'reader']}});
      await openAlice();
      userEvent.click(tabOf(LABELS.USER.TABS.ROLES));

      const available = within(screen.getByRole('group', {name: LABELS.USER.AVAILABLE}));
      userEvent.click(available.getByText('nx-admin'));
      userEvent.click(button(LABELS.USER.SAVE_ROLES));
      await screen.findByRole('dialog');
      expect(Axios.put).toHaveBeenLastCalledWith(`${SSO}/users/alice/roles`,
          {roles: ['reader', 'nx-admin'], confirmed: false});

      userEvent.click(dialog().getByRole('button', {name: LABELS.CONFIRM}));
      await waitFor(() => expect(Axios.put).toHaveBeenLastCalledWith(`${SSO}/users/alice/roles`,
          {roles: ['reader', 'nx-admin'], confirmed: true}));
      await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    });

    it('does not offer to disable or delete your own account', async () => {
      answers[`${SSO}/users/alice`] = {...DETAILS, isYou: true};
      await openAlice();

      expect(button(LABELS.USER.DISABLE)).toBeDisabled();
      expect(button(LABELS.USER.DELETE)).toBeDisabled();
    });
  });

  describe('group mappings', () => {
    it('marks roles that no longer exist or give administrator rights', async () => {
      await open(LABELS.TABS.MAPPINGS);

      expect(await screen.findByText('nx-admin (administrator)')).toBeInTheDocument();
      expect(screen.getByText('dev, old (deleted)')).toBeInTheDocument();
    });

    it('shows the effect before a mapping can be saved', async () => {
      Axios.post.mockResolvedValue({data: {
        replaces: [], privilegedRoles: ['nx-admin'], needsConfirmation: true, affectsYou: false,
        users: [{userId: 'bob', gains: ['nx-admin'], loses: [], losesAccess: false}]
      }});
      Axios.put.mockResolvedValue({data: []});
      await open(LABELS.TABS.MAPPINGS);

      userEvent.click(await screen.findByRole('button', {name: LABELS.MAPPINGS.ADD}));
      expect(dialog().getByRole('button', {name: LABELS.MAPPINGS.REVIEW})).toBeDisabled();
      userEvent.type(dialog().getByLabelText(LABELS.MAPPINGS.GROUP, {exact: false}), 'ops');
      userEvent.click(dialog().getByText('nx-admin'));
      userEvent.click(dialog().getByRole('button', {name: LABELS.MAPPINGS.REVIEW}));

      expect(await dialog().findByText('bob')).toBeInTheDocument();
      expect(dialog().getByText(LABELS.PRIVILEGED.WARNING)).toBeInTheDocument();
      expect(Axios.put).not.toHaveBeenCalled();

      userEvent.click(dialog().getByRole('button', {name: LABELS.MAPPINGS.SAVE}));
      await waitFor(() => expect(Axios.put).toHaveBeenCalledWith(`${SSO}/mappings`,
          {group: 'ops', roles: ['nx-admin'], confirmed: true}));
    });

    it('shows who loses access before a mapping is removed', async () => {
      Axios.post.mockResolvedValue({data: {
        replaces: ['nx-admin'], privilegedRoles: ['nx-admin'], needsConfirmation: true, affectsYou: true,
        users: [{userId: 'root', gains: [], loses: ['nx-admin'], losesAccess: true}]
      }});
      Axios.put.mockResolvedValue({data: []});
      await open(LABELS.TABS.MAPPINGS);

      userEvent.click(await screen.findByRole('button', {name: LABELS.MAPPINGS.REMOVE('admins')}));
      expect(await dialog().findByText(LABELS.MAPPINGS.AFFECTS_YOU)).toBeInTheDocument();
      expect(dialog().getByText(LABELS.MAPPINGS.LOSES_ACCESS)).toBeInTheDocument();
      expect(Axios.post).toHaveBeenCalledWith(`${SSO}/mappings/preview`, {group: 'admins', roles: []});
      expect(Axios.put).not.toHaveBeenCalled();

      userEvent.click(dialog().getByRole('button', {name: LABELS.MAPPINGS.REMOVE_BUTTON}));
      await waitFor(() => expect(Axios.put).toHaveBeenCalledWith(`${SSO}/mappings`,
          {group: 'admins', roles: [], confirmed: true}));
      await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    });
  });

  it('shows checks and failures under diagnostics', async () => {
    await open(LABELS.TABS.DIAGNOSTICS);

    expect(await screen.findByText('no key')).toBeInTheDocument();
    expect(screen.getByText(LABELS.CHECKS.PROBLEM)).toBeInTheDocument();
    expect(screen.getByText('ref-1')).toBeInTheDocument();
    expect(screen.getByText(LABELS.DIAGNOSTICS.SINCE_START)).toBeInTheDocument();
  });
});
