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
import {useCallback, useEffect, useState} from 'react';
import Axios from 'axios';

const SSO = '/service/rest/internal/ui/sso';
const user = (userId) => `${SSO}/users/${encodeURIComponent(userId)}`;
const data = (request) => request.then((response) => response.data);

export const ssoApi = {
  SETTINGS: `${SSO}/settings`,
  test: (settings) => data(Axios.post(`${SSO}/settings/test`, settings)),
  diagnostics: () => data(Axios.get(`${SSO}/diagnostics`)),
  mappings: () => data(Axios.get(`${SSO}/mappings`)),
  previewMapping: (group, roles) => data(Axios.post(`${SSO}/mappings/preview`, {group, roles})),
  saveMapping: (group, roles, confirmed) => data(Axios.put(`${SSO}/mappings`, {group, roles, confirmed})),
  users: (params) => data(Axios.get(`${SSO}/users`, {params})),
  user: (userId) => data(Axios.get(user(userId))),
  setEnabled: (userId, enabled) => data(Axios.put(`${user(userId)}/status`, {enabled})),
  setRoles: (userId, roles, confirmed) => data(Axios.put(`${user(userId)}/roles`, {roles, confirmed})),
  endSessions: (userId) => data(Axios.delete(`${user(userId)}/sessions`)),
  revokeToken: (userId) => data(Axios.delete(`${user(userId)}/token`)),
  deleteUser: (userId) => data(Axios.delete(user(userId))),
  roles: () => data(Axios.get('/service/rest/internal/ui/roles'))
};

/** What the server says is wrong, as one text. */
export function problemOf(error) {
  const answer = error?.response?.data;
  if (Array.isArray(answer)) {
    return answer.map(({message}) => message).join(' ');
  }
  return error?.message || 'Unknown error';
}

/** Whether the server wants administrator rights to be given or taken away knowingly. */
export function needsConfirmation(error) {
  const answer = error?.response?.data;
  return Array.isArray(answer) && answer.some(({id}) => id === 'confirmed');
}

/** Loads on first use and whenever fetch changes, which therefore has to be stable. */
export function useLoaded(fetch) {
  const [state, setState] = useState({isLoading: true, data: null, error: null});
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let isCurrent = true;
    setState((previous) => ({...previous, isLoading: true, error: null}));
    fetch().then(
        (result) => isCurrent && setState({isLoading: false, data: result, error: null}),
        (error) => isCurrent && setState({isLoading: false, data: null, error: problemOf(error)})
    );
    return () => {
      isCurrent = false;
    };
  }, [fetch, attempt]);

  const reload = useCallback(() => setAttempt((previous) => previous + 1), []);
  const setData = useCallback((result) => setState({isLoading: false, data: result, error: null}), []);
  return {...state, reload, setData};
}

/** What a StatusTag shows for the status of a user. */
export const STATUS_KINDS = {active: 'good', disabled: 'bad'};

export const formatTime = (time) => time ? new Date(time).toLocaleString() : null;
