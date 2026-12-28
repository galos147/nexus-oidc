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
import {ExtJS} from '@sonatype/nexus-ui-plugin';

import UIStrings from '../../../../constants/UIStrings';
import DownloadToken from './DownloadToken';

jest.mock('axios', () => ({
  ...jest.requireActual('axios'),
  get: jest.fn(),
  post: jest.fn(),
  delete: jest.fn()
}));

const {DOWNLOAD_TOKEN: LABELS} = UIStrings;
const URL = '/service/rest/internal/ui/sso-token';
const TOKEN = 'nxsso_secret';
const EXISTING = {allowed: true, username: 'alice', created: '2026-01-02T03:04:05Z', expires: '2026-02-01T03:04:05Z'};

describe('DownloadToken', () => {
  beforeEach(() => {
    jest.spyOn(ExtJS, 'absolutePath').mockImplementation((path) => `https://nexus.example.com/${path}`);
    Axios.get.mockResolvedValue({data: {allowed: true, username: 'alice', created: null, expires: null}});
    Axios.post.mockResolvedValue({data: {username: 'alice', token: TOKEN, expires: EXISTING.expires}});
    Axios.delete.mockResolvedValue({});
  });

  const click = async (name) => userEvent.click(await screen.findByRole('button', {name}));

  it('shows a new token once', async () => {
    render(<DownloadToken />);
    await click(LABELS.CREATE);

    const dialog = within(await screen.findByRole('dialog'));
    expect(dialog.getByLabelText(LABELS.TOKEN)).toHaveValue(TOKEN);
    expect(dialog.getByLabelText(LABELS.MAVEN).value).toContain(`<password>${TOKEN}</password>`);
    expect(dialog.getByLabelText(LABELS.CURL).value).not.toContain(TOKEN);

    userEvent.click(dialog.getByRole('button', {name: LABELS.CLOSE}));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(document.body.innerHTML).not.toContain(TOKEN);
  });

  it.each([
    [LABELS.REPLACE, LABELS.CONFIRM_REPLACE, () => Axios.post],
    [LABELS.REVOKE, LABELS.CONFIRM_REVOKE, () => Axios.delete]
  ])('asks before "%s"', async (name, confirm, request) => {
    Axios.get.mockResolvedValue({data: EXISTING});
    render(<DownloadToken />);
    await click(name);
    expect(request()).not.toHaveBeenCalled();

    await click(confirm);
    await waitFor(() => expect(request()).toHaveBeenCalledWith(URL));
  });

  it('says when tokens are not allowed', async () => {
    Axios.get.mockResolvedValue({data: {allowed: false, username: 'alice', created: null, expires: null}});
    render(<DownloadToken />);

    expect(await screen.findByText(LABELS.NOT_ALLOWED)).toBeInTheDocument();
    expect(screen.queryByRole('button', {name: LABELS.CREATE})).not.toBeInTheDocument();
  });
});
