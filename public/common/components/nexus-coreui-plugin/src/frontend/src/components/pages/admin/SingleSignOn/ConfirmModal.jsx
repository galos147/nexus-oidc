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
  NxButtonBar,
  NxErrorAlert,
  NxFooter,
  NxH2,
  NxModal,
  NxWarningAlert
} from '@sonatype/react-shared-components';

export default function ConfirmModal({title, warning, confirm, isDestructive, cancel, error, onConfirm, onCancel}) {
  return (
    <NxModal variant="narrow" onCancel={onCancel} aria-labelledby="sso-confirm-title">
      <NxModal.Header>
        <NxH2 id="sso-confirm-title">{title}</NxH2>
      </NxModal.Header>
      <NxModal.Content>
        <NxWarningAlert>{warning}</NxWarningAlert>
      </NxModal.Content>
      <NxFooter>
        {error && <NxErrorAlert>{error}</NxErrorAlert>}
        <NxButtonBar>
          <NxButton type="button" onClick={onCancel}>{cancel}</NxButton>
          <NxButton type="button" variant={isDestructive ? 'error' : 'primary'} onClick={onConfirm}>{confirm}</NxButton>
        </NxButtonBar>
      </NxFooter>
    </NxModal>
  );
}
