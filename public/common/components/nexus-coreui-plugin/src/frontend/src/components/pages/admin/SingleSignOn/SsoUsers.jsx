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
  NxErrorAlert,
  NxFilterInput,
  NxFormSelect,
  NxP,
  NxPagination,
  NxTable,
  NxTableBody,
  NxTableCell,
  NxTableHead,
  NxTableRow
} from '@sonatype/react-shared-components';

import UIStrings from '../../../../constants/UIStrings';
import SsoUserDetails from './SsoUserDetails';
import StatusTag from './StatusTag';
import {STATUS_KINDS, formatTime, ssoApi, useLoaded} from './ssoApi';

const {SSO: {USERS: LABELS, NEVER}} = UIStrings;
const {COLUMNS: {USERNAME, EMAIL, ROLES, STATUS, LAST_LOGIN}} = LABELS;

// everything else is on the page of the user
const COLUMNS = [USERNAME, EMAIL, ROLES, STATUS, LAST_LOGIN];
const PAGE_SIZE = 25;
const NO_FILTER = {search: '', status: '', role: '', issuer: ''};

export default function SsoUsers() {
  const [filter, setFilter] = useState(NO_FILTER);
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState(null);
  const roles = useLoaded(ssoApi.roles);
  const fetchUsers = useCallback(() => {
    const given = Object.entries(filter).filter(([, value]) => value);
    return ssoApi.users({...Object.fromEntries(given), page: page + 1, pageSize: PAGE_SIZE});
  }, [filter, page]);
  const {isLoading, data, error, reload} = useLoaded(fetchUsers);

  if (selected) {
    const back = () => {
      setSelected(null);
      reload();
    };
    return <SsoUserDetails userId={selected} onBack={back} />;
  }

  const filterBy = (name) => (value) => {
    setFilter({...filter, [name]: value});
    setPage(0);
  };
  const select = (name, label, all, options) => (
    <NxFormSelect aria-label={label} value={filter[name]} onChange={filterBy(name)}>
      <option value="">{all}</option>
      {options.map(([value, text]) => <option key={value} value={value}>{text}</option>)}
    </NxFormSelect>
  );
  const pageCount = Math.ceil((data?.total ?? 0) / PAGE_SIZE);

  return <>
    {roles.error && <NxErrorAlert>{roles.error}</NxErrorAlert>}
    <div className="nxrm-sso-filters">
      <NxFilterInput
          searchIcon
          aria-label={LABELS.SEARCH}
          placeholder={LABELS.SEARCH}
          value={filter.search}
          onChange={filterBy('search')}
      />
      {select('status', LABELS.STATUS_LABEL, LABELS.ALL_STATUSES, Object.entries(LABELS.STATUS))}
      {select('role', LABELS.ROLE_LABEL, LABELS.ALL_ROLES, (roles.data ?? []).map(({id, name}) => [id, name]))}
      {select('issuer', LABELS.ISSUER_LABEL, LABELS.ALL_ISSUERS, (data?.issuers ?? []).map((it) => [it, it]))}
    </div>
    <div className="nxrm-sso-table">
      <NxTable>
        <NxTableHead>
          <NxTableRow>
            {COLUMNS.map((column) => <NxTableCell key={column}>{column}</NxTableCell>)}
            <NxTableCell chevron />
          </NxTableRow>
        </NxTableHead>
        <NxTableBody isLoading={isLoading} error={error} retryHandler={reload} emptyMessage={LABELS.EMPTY}>
          {(data?.users ?? []).map((user) => (
            <NxTableRow key={user.userId} isClickable onClick={() => setSelected(user.userId)}>
              <NxTableCell>{user.userId}</NxTableCell>
              <NxTableCell>{user.email}</NxTableCell>
              <NxTableCell>{user.roles.join(', ')}</NxTableCell>
              <NxTableCell>
                <StatusTag kind={STATUS_KINDS[user.status]}>{LABELS.STATUS[user.status]}</StatusTag>
              </NxTableCell>
              <NxTableCell>{formatTime(user.lastLogin) ?? NEVER}</NxTableCell>
              <NxTableCell chevron />
            </NxTableRow>
          ))}
        </NxTableBody>
      </NxTable>
    </div>
    {data && <NxP>{LABELS.TOTAL(data.total)}</NxP>}
    {pageCount > 1 && <NxPagination pageCount={pageCount} currentPage={page} onChange={setPage} />}
  </>;
}
