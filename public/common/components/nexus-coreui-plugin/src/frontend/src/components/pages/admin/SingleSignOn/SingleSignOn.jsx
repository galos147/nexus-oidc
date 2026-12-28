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
import {useCurrentStateAndParams, useRouter} from '@uirouter/react';
import {NxTab, NxTabList, NxTabPanel, NxTabs} from '@sonatype/react-shared-components';
import {ContentBody, Page, PageHeader, PageTitle, Section} from '@sonatype/nexus-ui-plugin';

import UIStrings from '../../../../constants/UIStrings';
import SsoConfiguration from './SsoConfiguration';
import SsoDiagnostics from './SsoDiagnostics';
import SsoMappings from './SsoMappings';
import SsoUsers from './SsoUsers';

import './SingleSignOn.scss';

const {SSO: {MENU, TABS}} = UIStrings;

// as they are in the address of the page
const TAB_IDS = ['configuration', 'users', 'mappings', 'diagnostics'];

/** Serves both user interfaces. */
export default function SingleSignOn() {
  const router = useRouter();
  const {params} = useCurrentStateAndParams();
  const tab = Math.max(0, TAB_IDS.indexOf(params.tab));
  const setTab = (index) => router.stateService.go('.', {tab: TAB_IDS[index]});

  return (
    <Page className="nxrm-sso">
      <PageHeader>
        <PageTitle icon={MENU.icon} text={MENU.text} description={MENU.description} />
      </PageHeader>
      <ContentBody>
        <Section>
          <NxTabs activeTab={tab} onTabSelect={setTab}>
            <NxTabList>
              <NxTab>{TABS.CONFIGURATION}</NxTab>
              <NxTab>{TABS.USERS}</NxTab>
              <NxTab>{TABS.MAPPINGS}</NxTab>
              <NxTab>{TABS.DIAGNOSTICS}</NxTab>
            </NxTabList>
            <NxTabPanel><SsoConfiguration /></NxTabPanel>
            <NxTabPanel><SsoUsers /></NxTabPanel>
            <NxTabPanel><SsoMappings /></NxTabPanel>
            <NxTabPanel><SsoDiagnostics /></NxTabPanel>
          </NxTabs>
        </Section>
      </ContentBody>
    </Page>
  );
}
