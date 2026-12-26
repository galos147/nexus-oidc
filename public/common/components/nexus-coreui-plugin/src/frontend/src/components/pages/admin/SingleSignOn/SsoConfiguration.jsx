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
import React, {useState} from 'react';
import {useMachine} from '@xstate/react';
import {
  NxButton,
  NxCheckbox,
  NxErrorAlert,
  NxFieldset,
  NxFormGroup,
  NxInfoAlert,
  NxP,
  NxStatefulForm,
  NxTextInput
} from '@sonatype/react-shared-components';
import {FormUtils} from '@sonatype/nexus-ui-plugin';

import UIStrings from '../../../../constants/UIStrings';
import ChecksTable from './ChecksTable';
import SsoConfigurationMachine from './SsoConfigurationMachine';
import {problemOf, ssoApi} from './ssoApi';

const {SSO: {CONFIGURATION: LABELS}, SETTINGS} = UIStrings;

export default function SsoConfiguration() {
  const [state, send] = useMachine(SsoConfigurationMachine, {devTools: true});
  const [test, setTest] = useState({});
  const {data, isPristine} = state.context;

  const text = (name, {LABEL, SUBLABEL}, isRequired = false) => (
    <NxFormGroup label={LABEL} sublabel={SUBLABEL} isRequired={isRequired}>
      <NxTextInput
          className="nx-text-input--long"
          {...FormUtils.fieldProps(name, state)}
          onChange={FormUtils.handleUpdate(name, send)}
      />
    </NxFormGroup>
  );

  const runTest = () => {
    setTest({isRunning: true});
    ssoApi.test(data).then(
        (checks) => setTest({checks}),
        (error) => setTest({error: problemOf(error)})
    );
  };

  return (
    <NxStatefulForm
        {...FormUtils.formProps(state, send)}
        additionalFooterBtns={
          <>
            <NxButton type="button" onClick={runTest} disabled={!!test.isRunning}>
              {test.isRunning ? LABELS.TESTING : LABELS.TEST}
            </NxButton>
            <NxButton type="button" disabled={isPristine} onClick={() => send({type: 'RESET'})}>
              {SETTINGS.DISCARD_BUTTON_LABEL}
            </NxButton>
          </>
        }
    >
      {() => <>
        {!data.stored && data.issuer && <NxInfoAlert>{LABELS.PROPERTIES_NOTICE}</NxInfoAlert>}
        {data.problem && <NxErrorAlert>{data.problem}</NxErrorAlert>}

        <NxFieldset label={LABELS.ENABLED.LABEL} sublabel={LABELS.ENABLED.SUBLABEL}>
          <NxCheckbox
              {...FormUtils.checkboxProps('enabled', state)}
              onChange={FormUtils.handleUpdate('enabled', send)}
          >
            {LABELS.ENABLED.CHECKBOX}
          </NxCheckbox>
        </NxFieldset>
        {text('providerName', LABELS.PROVIDER_NAME)}
        {text('issuer', LABELS.ISSUER, true)}
        {text('clientId', LABELS.CLIENT_ID, true)}
        <NxFormGroup
            label={LABELS.CLIENT_SECRET.LABEL}
            sublabel={data.clientSecretSet ? LABELS.CLIENT_SECRET.KEEP : LABELS.CLIENT_SECRET.NEW}
            isRequired={!data.clientSecretSet}
        >
          <NxTextInput
              type="password"
              autoComplete="new-password"
              className="nx-text-input--long"
              {...FormUtils.fieldProps('clientSecret', state)}
              onChange={FormUtils.handleUpdate('clientSecret', send)}
          />
        </NxFormGroup>
        {text('redirectUri', LABELS.REDIRECT_URI, true)}
        {text('scopes', LABELS.SCOPES)}
        {text('usernameClaim', LABELS.USERNAME_CLAIM)}
        {text('emailClaim', LABELS.EMAIL_CLAIM)}
        {text('groupsClaim', LABELS.GROUPS_CLAIM)}
        {text('allowedAlgorithms', LABELS.ALGORITHMS)}
        {text('sessionLifetimeMinutes', LABELS.SESSION_LIFETIME)}
        {text('tokenLifetimeDays', LABELS.TOKEN_LIFETIME)}
        <NxFieldset label={LABELS.PROVIDER_LOGOUT.LABEL}>
          <NxCheckbox
              {...FormUtils.checkboxProps('providerLogout', state)}
              onChange={FormUtils.handleUpdate('providerLogout', send)}
          >
            {LABELS.PROVIDER_LOGOUT.CHECKBOX}
          </NxCheckbox>
        </NxFieldset>

        {test.error && <NxErrorAlert>{test.error}</NxErrorAlert>}
        {test.checks && <>
          <ChecksTable checks={test.checks} />
          <NxP>{LABELS.TEST_NOTE}</NxP>
        </>}
      </>}
    </NxStatefulForm>
  );
}
