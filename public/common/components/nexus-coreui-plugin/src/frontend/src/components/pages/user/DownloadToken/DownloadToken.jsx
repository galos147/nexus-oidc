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
import Axios from 'axios';
import {
  NxButton,
  NxButtonBar,
  NxCopyToClipboard,
  NxErrorAlert,
  NxFooter,
  NxH2,
  NxLoadWrapper,
  NxModal,
  NxP,
  NxWarningAlert
} from '@sonatype/react-shared-components';
import {ContentBody, ExtJS, Page, PageHeader, PageTitle, Section} from '@sonatype/nexus-ui-plugin';

import UIStrings from '../../../../constants/UIStrings';
import ConfirmModal from '../../admin/SingleSignOn/ConfirmModal';
import {formatTime, problemOf, useLoaded} from '../../admin/SingleSignOn/ssoApi';

import '../../admin/SingleSignOn/SingleSignOn.scss';

const {DOWNLOAD_TOKEN: LABELS} = UIStrings;
const URL = '/service/rest/internal/ui/sso-token';

function NewToken({username, token, onClose}) {
  const maven = `<server>
  <id>nexus</id>
  <username>${username}</username>
  <password>${token}</password>
</server>`;
  // without the token, which would end up in the history of the shell
  const curl = `curl -u ${username} -O ${ExtJS.absolutePath('repository/{repository name}/{path}')}`;

  return (
    <NxModal onCancel={onClose} aria-labelledby="sso-token-title">
      <NxModal.Header>
        <NxH2 id="sso-token-title">{LABELS.NEW}</NxH2>
      </NxModal.Header>
      <NxModal.Content>
        <NxWarningAlert>{LABELS.ONCE}</NxWarningAlert>
        <NxCopyToClipboard label={LABELS.USERNAME} content={username} inputProps={{inputAttributes: {rows: 1}}} />
        <NxCopyToClipboard label={LABELS.TOKEN} content={token} inputProps={{inputAttributes: {rows: 2}}} />
        <NxCopyToClipboard label={LABELS.MAVEN} content={maven} inputProps={{inputAttributes: {rows: 5}}} />
        <NxCopyToClipboard label={LABELS.CURL} content={curl} inputProps={{inputAttributes: {rows: 2}}} />
      </NxModal.Content>
      <NxFooter>
        <NxButtonBar>
          <NxButton type="button" variant="primary" onClick={onClose}>{LABELS.CLOSE}</NxButton>
        </NxButtonBar>
      </NxFooter>
    </NxModal>
  );
}

export default function DownloadToken() {
  const fetchToken = useCallback(() => Axios.get(URL).then((response) => response.data), []);
  const {isLoading, data, error, reload} = useLoaded(fetchToken);
  const [created, setCreated] = useState(null);
  const [pending, setPending] = useState(null);
  const [problem, setProblem] = useState(null);

  const run = (request, onDone) => {
    setProblem(null);
    setPending(null);
    request.then((response) => {
      onDone(response.data);
      reload();
    }, (e) => setProblem(problemOf(e)));
  };
  const create = () => run(Axios.post(URL), setCreated);
  const revoke = () => run(Axios.delete(URL), () => setCreated(null));

  return (
    <Page className="nxrm-sso">
      <PageHeader>
        <PageTitle icon={LABELS.MENU.icon} text={LABELS.MENU.text} description={LABELS.MENU.description} />
      </PageHeader>
      <ContentBody>
        <Section>
          <NxLoadWrapper loading={isLoading} error={error} retryHandler={reload}>
            {() => !data.allowed ? <NxP>{LABELS.NOT_ALLOWED}</NxP> : <>
              <NxP>{LABELS.INSTRUCTIONS}</NxP>
              <NxP>
                {data.created ? LABELS.VALID(formatTime(data.created), formatTime(data.expires)) : LABELS.NONE}
              </NxP>
              {problem && <NxErrorAlert>{problem}</NxErrorAlert>}
              <NxButtonBar>
                {data.created ? <>
                  <NxButton
                      type="button"
                      onClick={() => setPending({
                        title: LABELS.REVOKE,
                        warning: LABELS.REVOKE_WARNING,
                        confirm: LABELS.CONFIRM_REVOKE,
                        run: revoke
                      })}
                  >
                    {LABELS.REVOKE}
                  </NxButton>
                  <NxButton
                      type="button"
                      variant="primary"
                      onClick={() => setPending({
                        title: LABELS.REPLACE,
                        warning: LABELS.REPLACE_WARNING,
                        confirm: LABELS.CONFIRM_REPLACE,
                        run: create
                      })}
                  >
                    {LABELS.REPLACE}
                  </NxButton>
                </> : <NxButton type="button" variant="primary" onClick={create}>{LABELS.CREATE}</NxButton>}
              </NxButtonBar>
            </>}
          </NxLoadWrapper>
          {created && <NewToken {...created} onClose={() => setCreated(null)} />}
          {pending &&
            <ConfirmModal
                title={pending.title}
                warning={pending.warning}
                confirm={pending.confirm}
                cancel={LABELS.CANCEL}
                onConfirm={pending.run}
                onCancel={() => setPending(null)}
            />
          }
        </Section>
      </ContentBody>
    </Page>
  );
}
