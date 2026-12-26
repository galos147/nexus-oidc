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
import {
  NxButton,
  NxH2,
  NxLoadWrapper,
  NxP,
  NxTable,
  NxTableBody,
  NxTableCell,
  NxTableHead,
  NxTableRow
} from '@sonatype/react-shared-components';

import UIStrings from '../../../../constants/UIStrings';
import ChecksTable from './ChecksTable';
import {formatTime, ssoApi, useLoaded} from './ssoApi';

const {SSO: {DIAGNOSTICS: LABELS}} = UIStrings;

export default function SsoDiagnostics() {
  const {isLoading, data, error, reload} = useLoaded(ssoApi.diagnostics);

  return (
    <NxLoadWrapper loading={isLoading} error={error} retryHandler={reload}>
      {() => <>
        <NxButton type="button" onClick={reload}>{LABELS.REFRESH}</NxButton>
        <NxH2>{LABELS.CHECKS}</NxH2>
        <ChecksTable checks={data.checks} />

        <NxH2>{LABELS.LAST_SUCCESS}</NxH2>
        <NxP>
          {data.lastSuccessTime
              ? `${formatTime(data.lastSuccessTime)}, ${data.lastSuccessUserId}`
              : LABELS.SINCE_START}
        </NxP>

        <NxH2>{LABELS.FAILURES}</NxH2>
        <NxTable>
          <NxTableHead>
            <NxTableRow>
              <NxTableCell>{LABELS.FAILURE.TIME}</NxTableCell>
              <NxTableCell>{LABELS.FAILURE.REFERENCE}</NxTableCell>
              <NxTableCell>{LABELS.FAILURE.REASON}</NxTableCell>
              <NxTableCell>{LABELS.FAILURE.MESSAGE}</NxTableCell>
              <NxTableCell isNumeric>{LABELS.FAILURE.COUNT}</NxTableCell>
            </NxTableRow>
          </NxTableHead>
          <NxTableBody emptyMessage={LABELS.NO_FAILURES}>
            {data.failures.map(({time, reference, reason, message, count}) => (
              <NxTableRow key={reference}>
                <NxTableCell>{formatTime(time)}</NxTableCell>
                <NxTableCell>{reference}</NxTableCell>
                <NxTableCell>{reason}</NxTableCell>
                <NxTableCell>{message}</NxTableCell>
                <NxTableCell isNumeric>{count}</NxTableCell>
              </NxTableRow>
            ))}
          </NxTableBody>
        </NxTable>
      </>}
    </NxLoadWrapper>
  );
}
