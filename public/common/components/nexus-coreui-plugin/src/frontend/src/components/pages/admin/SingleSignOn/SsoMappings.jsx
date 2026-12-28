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
import React, {useEffect, useState} from 'react';
import {
  NxButton,
  NxButtonBar,
  NxErrorAlert,
  NxFooter,
  NxFormGroup,
  NxH2,
  NxLoadWrapper,
  NxModal,
  NxP,
  NxStatefulTransferList,
  NxTable,
  NxTableBody,
  NxTableCell,
  NxTableHead,
  NxTableRow,
  NxTextInput,
  NxWarningAlert
} from '@sonatype/react-shared-components';

import UIStrings from '../../../../constants/UIStrings';
import {problemOf, ssoApi, useLoaded} from './ssoApi';

const {SSO: {MAPPINGS: LABELS, PRIVILEGED, CANCEL, NONE}} = UIStrings;

const load = () => Promise.all([ssoApi.mappings(), ssoApi.roles()])
    .then(([mappings, roles]) => ({mappings, roles}));

const list = (items) => items.join(', ') || NONE;

/** Runs one request at a time, and keeps what the server says is wrong. */
function useAttempt() {
  const [error, setError] = useState(null);
  const [isBusy, setBusy] = useState(false);
  const attempt = (request, onDone) => {
    setBusy(true);
    setError(null);
    request.then(onDone, (e) => setError(problemOf(e))).finally(() => setBusy(false));
  };
  return {attempt, error, isBusy};
}

/** Who gains or loses what. */
function Effect({preview}) {
  return <>
    {preview.needsConfirmation && <NxWarningAlert>{PRIVILEGED.WARNING}</NxWarningAlert>}
    {preview.affectsYou && <NxWarningAlert>{LABELS.AFFECTS_YOU}</NxWarningAlert>}
    <NxTable>
      <NxTableHead>
        <NxTableRow>
          <NxTableCell>{UIStrings.SSO.USERS.COLUMNS.USERNAME}</NxTableCell>
          <NxTableCell>{LABELS.GAINS}</NxTableCell>
          <NxTableCell>{LABELS.LOSES}</NxTableCell>
        </NxTableRow>
      </NxTableHead>
      <NxTableBody emptyMessage={LABELS.NOBODY}>
        {preview.users.map(({userId, gains, loses, losesAccess}) => (
          <NxTableRow key={userId}>
            <NxTableCell>{userId}</NxTableCell>
            <NxTableCell>{list(gains)}</NxTableCell>
            <NxTableCell>{losesAccess ? <strong>{LABELS.LOSES_ACCESS}</strong> : list(loses)}</NxTableCell>
          </NxTableRow>
        ))}
      </NxTableBody>
    </NxTable>
    <NxP>{LABELS.REVIEW_NOTE}</NxP>
  </>;
}

function RemoveModal({group, onSaved, onCancel}) {
  const [preview, setPreview] = useState(null);
  const {attempt, error, isBusy} = useAttempt();

  useEffect(() => attempt(ssoApi.previewMapping(group, []), setPreview), [group]);

  const remove = () => attempt(ssoApi.saveMapping(group, [], preview.needsConfirmation), onSaved);

  return (
    <NxModal onCancel={onCancel} aria-labelledby="sso-mapping-title">
      <NxModal.Header>
        <NxH2 id="sso-mapping-title">{LABELS.REMOVE_TITLE}</NxH2>
      </NxModal.Header>
      <NxModal.Content>
        <NxP>{LABELS.GROUP}: <strong>{group}</strong></NxP>
        {preview && <Effect preview={preview} />}
      </NxModal.Content>
      <NxFooter>
        {error && <NxErrorAlert>{error}</NxErrorAlert>}
        <NxButtonBar>
          <NxButton type="button" onClick={onCancel}>{CANCEL}</NxButton>
          <NxButton type="button" variant="error" disabled={isBusy || !preview} onClick={remove}>
            {LABELS.REMOVE_BUTTON}
          </NxButton>
        </NxButtonBar>
      </NxFooter>
    </NxModal>
  );
}

/** First the group and its roles, then what that would change, and only then can it be saved. */
function MappingModal({mapping, roles, onSaved, onCancel}) {
  const [group, setGroup] = useState(mapping.group);
  const [selected, setSelected] = useState(new Set(mapping.roles));
  const [preview, setPreview] = useState(null);
  const {attempt, error, isBusy} = useAttempt();

  const review = () => attempt(ssoApi.previewMapping(group.trim(), [...selected]), setPreview);
  const save = () => attempt(ssoApi.saveMapping(group.trim(), [...selected], preview.needsConfirmation), onSaved);

  return (
    <NxModal onCancel={onCancel} aria-labelledby="sso-mapping-title">
      <NxModal.Header>
        <NxH2 id="sso-mapping-title">
          {preview ? LABELS.REVIEW_TITLE : mapping.group ? LABELS.EDIT_TITLE : LABELS.ADD_TITLE}
        </NxH2>
      </NxModal.Header>
      <NxModal.Content>
        {!preview && <>
          <NxFormGroup label={LABELS.GROUP} isRequired>
            <NxTextInput value={group} isPristine={true} onChange={setGroup} disabled={!!mapping.group} />
          </NxFormGroup>
          <NxStatefulTransferList
              id="sso-mapping-roles"
              availableItemsLabel={LABELS.AVAILABLE}
              selectedItemsLabel={LABELS.SELECTED}
              allItems={roles.map(({id, name}) => ({id, displayName: name}))}
              selectedItems={selected}
              onChange={setSelected}
          />
        </>}
        {preview && <>
          <NxP>{group}: {list([...selected])}</NxP>
          {preview.replaces.length > 0 && <NxP>{LABELS.REPLACES(list(preview.replaces))}</NxP>}
          <Effect preview={preview} />
        </>}
      </NxModal.Content>
      <NxFooter>
        {error && <NxErrorAlert>{error}</NxErrorAlert>}
        <NxButtonBar>
          <NxButton type="button" onClick={onCancel}>{CANCEL}</NxButton>
          {preview
              ? <NxButton type="button" variant="primary" disabled={isBusy} onClick={save}>
                  {LABELS.SAVE}
                </NxButton>
              : <NxButton
                    type="button"
                    variant="primary"
                    disabled={isBusy || !group.trim() || selected.size === 0}
                    onClick={review}
                >
                  {LABELS.REVIEW}
                </NxButton>
          }
        </NxButtonBar>
      </NxFooter>
    </NxModal>
  );
}

export default function SsoMappings() {
  const {isLoading, data, error, reload, setData} = useLoaded(load);
  const [edited, setEdited] = useState(null);
  const [removed, setRemoved] = useState(null);

  const onSaved = (mappings) => {
    setEdited(null);
    setRemoved(null);
    setData({...data, mappings});
  };
  const describe = ({id, exists, privileged}) =>
      id + (!exists ? ` (${LABELS.DELETED_ROLE})` : privileged ? ` (${LABELS.PRIVILEGED})` : '');

  return (
    <NxLoadWrapper loading={isLoading} error={error} retryHandler={reload}>
      {() => <>
        <NxP>{LABELS.DESCRIPTION}</NxP>
        <NxButton type="button" variant="primary" onClick={() => setEdited({group: '', roles: []})}>
          {LABELS.ADD}
        </NxButton>
        <NxTable>
          <NxTableHead>
            <NxTableRow>
              <NxTableCell>{LABELS.GROUP}</NxTableCell>
              <NxTableCell>{LABELS.ROLES}</NxTableCell>
              <NxTableCell isNumeric>{LABELS.USERS}</NxTableCell>
              <NxTableCell>{LABELS.ACTIONS}</NxTableCell>
            </NxTableRow>
          </NxTableHead>
          <NxTableBody emptyMessage={LABELS.EMPTY}>
            {data.mappings.map(({group, roles, users}) => {
              const existing = roles.filter(({exists}) => exists).map(({id}) => id);
              return (
                <NxTableRow key={group}>
                  <NxTableCell>{group}</NxTableCell>
                  <NxTableCell>{roles.map(describe).join(', ')}</NxTableCell>
                  <NxTableCell isNumeric>{users}</NxTableCell>
                  <NxTableCell>
                    <NxButton
                        type="button"
                        variant="tertiary"
                        aria-label={LABELS.EDIT(group)}
                        onClick={() => setEdited({group, roles: existing})}
                    >
                      {LABELS.EDIT_BUTTON}
                    </NxButton>
                    <NxButton
                        type="button"
                        variant="tertiary"
                        aria-label={LABELS.REMOVE(group)}
                        onClick={() => setRemoved(group)}
                    >
                      {LABELS.REMOVE_BUTTON}
                    </NxButton>
                  </NxTableCell>
                </NxTableRow>
              );
            })}
          </NxTableBody>
        </NxTable>
        {edited &&
          <MappingModal mapping={edited} roles={data.roles} onSaved={onSaved} onCancel={() => setEdited(null)} />
        }
        {removed && <RemoveModal group={removed} onSaved={onSaved} onCancel={() => setRemoved(null)} />}
      </>}
    </NxLoadWrapper>
  );
}
