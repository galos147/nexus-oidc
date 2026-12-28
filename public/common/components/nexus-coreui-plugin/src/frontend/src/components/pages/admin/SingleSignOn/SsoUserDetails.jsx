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
import React, {useCallback, useState} from 'react';
import {
  NxAccordion,
  NxButton,
  NxButtonBar,
  NxErrorAlert,
  NxH2,
  NxInfoAlert,
  NxLoadWrapper,
  NxP,
  NxReadOnly,
  NxStatefulTransferList,
  NxTab,
  NxTabList,
  NxTabPanel,
  NxTable,
  NxTableBody,
  NxTableCell,
  NxTableHead,
  NxTableRow,
  NxTabs
} from '@sonatype/react-shared-components';

import UIStrings from '../../../../constants/UIStrings';
import ConfirmModal from './ConfirmModal';
import StatusTag from './StatusTag';
import {STATUS_KINDS, formatTime, needsConfirmation, problemOf, ssoApi, useLoaded} from './ssoApi';

const {SSO: {USER: LABELS, USERS, PRIVILEGED, NONE, NEVER, CANCEL, CONFIRM}} = UIStrings;
const {COLUMNS} = USERS;

const list = (items) => items.join(', ') || NONE;
const capitalized = (text) => text.charAt(0).toUpperCase() + text.slice(1);
const isSame = (one, other) => one.size === other.length && other.every((it) => one.has(it));

export default function SsoUserDetails({userId, onBack}) {
  const fetchUser = useCallback(() => Promise.all([ssoApi.user(userId), ssoApi.roles()])
      .then(([details, roles]) => ({details, roles})), [userId]);
  const {isLoading, data, error, reload, setData} = useLoaded(fetchUser);
  const [tab, setTab] = useState(0);
  const [arePermissionsOpen, setPermissionsOpen] = useState(false);
  const [chosen, setChosen] = useState(null);
  const [pending, setPending] = useState(null);
  const [problem, setProblem] = useState(null);

  const update = (request) => {
    setProblem(null);
    return request.then((details) => {
      setPending(null);
      setData({...data, details});
      return details;
    });
  };
  const fail = (e) => setProblem(problemOf(e));

  const saveRoles = (confirmed) => update(ssoApi.setRoles(userId, [...chosen], confirmed)).then(
      () => setChosen(null),
      (e) => {
        if (!confirmed && needsConfirmation(e)) {
          setPending({
            title: PRIVILEGED.TITLE,
            warning: PRIVILEGED.WARNING,
            confirm: CONFIRM,
            run: () => saveRoles(true)
          });
        }
        else {
          fail(e);
        }
      });

  const ask = (title, warning, confirm, request) => {
    setProblem(null);
    setPending({title, warning: warning(userId), confirm, run: () => update(request()).catch(fail)});
  };
  const remove = () => {
    setProblem(null);
    setPending({
      title: LABELS.DELETE,
      warning: LABELS.DELETE_WARNING(userId),
      confirm: LABELS.CONFIRM_DELETE,
      isDestructive: true,
      run: () => ssoApi.deleteUser(userId).then(onBack, fail)
    });
  };

  const details = data?.details;
  const isDisabled = details?.user.status === 'disabled';
  const assigned = chosen ?? new Set(details?.assignedRoles);

  return <>
    <NxButton type="button" variant="tertiary" onClick={onBack}>{LABELS.BACK}</NxButton>
    <NxLoadWrapper loading={isLoading} error={error} retryHandler={reload}>
      {() => <>
        <NxH2>{userId}</NxH2>
        {details.isYou && <NxInfoAlert>{LABELS.YOU}</NxInfoAlert>}
        {problem && !pending && <NxErrorAlert>{problem}</NxErrorAlert>}
        <NxButtonBar>
          {isDisabled
              ? <NxButton type="button" onClick={() => update(ssoApi.setEnabled(userId, true)).catch(fail)}>
                  {LABELS.ENABLE}
                </NxButton>
              : <NxButton
                    type="button"
                    disabled={details.isYou}
                    onClick={() => ask(LABELS.DISABLE, LABELS.DISABLE_WARNING, LABELS.CONFIRM_DISABLE,
                        () => ssoApi.setEnabled(userId, false))}
                >
                  {LABELS.DISABLE}
                </NxButton>
          }
          <NxButton
              type="button"
              disabled={!details.sessions}
              onClick={() => ask(LABELS.END_SESSIONS, LABELS.END_SESSIONS_WARNING, LABELS.CONFIRM_END_SESSIONS,
                  () => ssoApi.endSessions(userId))}
          >
            {LABELS.END_SESSIONS}
          </NxButton>
          <NxButton
              type="button"
              disabled={!details.tokenExpires}
              onClick={() => ask(LABELS.REVOKE_TOKEN, LABELS.REVOKE_TOKEN_WARNING, LABELS.CONFIRM_REVOKE,
                  () => ssoApi.revokeToken(userId))}
          >
            {LABELS.REVOKE_TOKEN}
          </NxButton>
          <NxButton type="button" variant="error" disabled={details.isYou} onClick={remove}>{LABELS.DELETE}</NxButton>
        </NxButtonBar>

        <NxTabs activeTab={tab} onTabSelect={setTab}>
          <NxTabList>
            <NxTab>{LABELS.TABS.OVERVIEW}</NxTab>
            <NxTab>{LABELS.TABS.ROLES}</NxTab>
            <NxTab>{LABELS.TABS.ACTIVITY}</NxTab>
          </NxTabList>
          <NxTabPanel>
            <NxReadOnly>
              {[
                [LABELS.NAME, details.user.name],
                [COLUMNS.EMAIL, details.user.email],
                [COLUMNS.ISSUER, details.user.issuer],
                [COLUMNS.SUBJECT, details.user.subject],
                [COLUMNS.GROUPS, list(details.user.groups)],
                [COLUMNS.STATUS, (
                  <StatusTag kind={STATUS_KINDS[details.user.status]}>{USERS.STATUS[details.user.status]}</StatusTag>
                )],
                [COLUMNS.CREATED, formatTime(details.user.created)],
                [COLUMNS.LAST_LOGIN, formatTime(details.user.lastLogin) ?? NEVER],
                [LABELS.SESSIONS, details.sessions],
                [LABELS.TOKEN, details.tokenExpires ? LABELS.TOKEN_UNTIL(formatTime(details.tokenExpires)) : NONE]
              ].map(([label, value]) => (
                <React.Fragment key={label}>
                  <NxReadOnly.Label>{label}</NxReadOnly.Label>
                  <NxReadOnly.Data>{value}</NxReadOnly.Data>
                </React.Fragment>
              ))}
            </NxReadOnly>
          </NxTabPanel>
          <NxTabPanel>
            <NxH2>{LABELS.GROUP_ROLES}</NxH2>
            <NxP>{list(details.groupRoles)}</NxP>
            <NxP>{LABELS.GROUP_ROLES_NOTE}</NxP>

            <NxH2>{LABELS.ASSIGNED_ROLES}</NxH2>
            <NxP>{LABELS.ASSIGNED_ROLES_NOTE}</NxP>
            <NxStatefulTransferList
                id="sso-user-roles"
                availableItemsLabel={LABELS.AVAILABLE}
                selectedItemsLabel={LABELS.ASSIGNED}
                allItems={data.roles.map(({id, name}) => ({id, displayName: name}))}
                selectedItems={assigned}
                onChange={setChosen}
            />
            <NxButton
                type="button"
                variant="primary"
                disabled={isSame(assigned, details.assignedRoles)}
                onClick={() => saveRoles(false)}
            >
              {LABELS.SAVE_ROLES}
            </NxButton>

            <NxAccordion open={arePermissionsOpen} onToggle={setPermissionsOpen}>
              <NxAccordion.Header>
                <NxAccordion.Title>{LABELS.PERMISSIONS}</NxAccordion.Title>
              </NxAccordion.Header>
              <ul className="nxrm-sso-permissions">
                {details.permissions.map((permission) => <li key={permission}><code>{permission}</code></li>)}
              </ul>
            </NxAccordion>
          </NxTabPanel>
          <NxTabPanel>
            <NxTable>
              <NxTableHead>
                <NxTableRow>
                  {Object.values(LABELS.EVENT).map((column) => <NxTableCell key={column}>{column}</NxTableCell>)}
                </NxTableRow>
              </NxTableHead>
              <NxTableBody emptyMessage={LABELS.NO_EVENTS}>
                {details.events.map(({time, type, initiator, detail}, index) => (
                  <NxTableRow key={index}>
                    <NxTableCell>{formatTime(time)}</NxTableCell>
                    <NxTableCell>{capitalized(type)}</NxTableCell>
                    <NxTableCell>{initiator}</NxTableCell>
                    <NxTableCell>{detail}</NxTableCell>
                  </NxTableRow>
                ))}
              </NxTableBody>
            </NxTable>
          </NxTabPanel>
        </NxTabs>
      </>}
    </NxLoadWrapper>
    {pending &&
      <ConfirmModal
          title={pending.title}
          warning={pending.warning}
          confirm={pending.confirm}
          isDestructive={pending.isDestructive}
          cancel={CANCEL}
          error={problem}
          onConfirm={pending.run}
          onCancel={() => setPending(null)}
      />
    }
  </>;
}
