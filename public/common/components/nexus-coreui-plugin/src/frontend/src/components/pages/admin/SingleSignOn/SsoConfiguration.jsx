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
  NxAccordion,
  NxButton,
  NxCheckbox,
  NxErrorAlert,
  NxFieldset,
  NxFormGroup,
  NxH2,
  NxInfoAlert,
  NxStatefulForm,
  NxSuccessAlert,
  NxTextInput
} from '@sonatype/react-shared-components';
import {FormUtils} from '@sonatype/nexus-ui-plugin';

import UIStrings from '../../../../constants/UIStrings';
import SsoConfigurationMachine from './SsoConfigurationMachine';
import {problemOf, ssoApi} from './ssoApi';

const {SSO: {CONFIGURATION: LABELS, CHECKS}, SETTINGS} = UIStrings;
const ADVANCED = ['scopes', 'allowedAlgorithms'];

/** One answer, and what is wrong if there is something. */
function TestResult({checks, error}) {
  const problems = error
      ? [error]
      : checks.filter(({ok}) => !ok).map(({name, message}) => `${CHECKS[name] || name}: ${message}`);
  if (problems.length === 0) {
    return <NxSuccessAlert>{LABELS.TEST_PASSED}</NxSuccessAlert>;
  }
  return (
    <NxErrorAlert>
      <strong>{LABELS.TEST_FAILED}</strong>
      {problems.map((problem) => <div key={problem}>{problem}</div>)}
    </NxErrorAlert>
  );
}

export default function SsoConfiguration() {
  const [state, send] = useMachine(SsoConfigurationMachine, {devTools: true});
  const [test, setTest] = useState({});
  const [isAdvancedOpen, setAdvancedOpen] = useState(false);
  const {data, isPristine} = state.context;
  const hasAdvancedProblem = ADVANCED.some((name) => FormUtils.fieldProps(name, state).validationErrors);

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
        (checks) => setTest({data, checks}),
        (error) => setTest({data, error: problemOf(error)})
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

        <NxH2>{LABELS.PROVIDER}</NxH2>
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

        <NxH2>{LABELS.CLAIMS}</NxH2>
        {text('usernameClaim', LABELS.USERNAME_CLAIM)}
        {text('emailClaim', LABELS.EMAIL_CLAIM)}
        {text('groupsClaim', LABELS.GROUPS_CLAIM)}

        <NxH2>{LABELS.LIFETIMES}</NxH2>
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

        <NxAccordion open={isAdvancedOpen || hasAdvancedProblem} onToggle={setAdvancedOpen}>
          <NxAccordion.Header>
            <NxAccordion.Title>{LABELS.ADVANCED}</NxAccordion.Title>
          </NxAccordion.Header>
          {text('scopes', LABELS.SCOPES)}
          {text('allowedAlgorithms', LABELS.ALGORITHMS)}
        </NxAccordion>

        {/* it says nothing about settings that were changed since */}
        {test.data && test.data === data && <TestResult checks={test.checks} error={test.error} />}
      </>}
    </NxStatefulForm>
  );
}
