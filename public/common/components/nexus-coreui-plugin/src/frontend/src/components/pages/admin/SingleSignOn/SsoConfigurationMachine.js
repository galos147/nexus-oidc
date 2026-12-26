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
import {assign} from 'xstate';
import Axios from 'axios';
import {FormUtils, ValidationUtils} from '@sonatype/nexus-ui-plugin';

import {ssoApi} from './ssoApi';

// the server never sends the secret; an empty one means that the stored one is kept
const received = (event) => ({...event.data.data, clientSecret: ''});

const required = (data, field) => data.enabled ? ValidationUtils.validateNotBlank(data[field]) : null;

export default FormUtils.buildFormMachine({id: 'SsoConfigurationMachine'}).withConfig({
  actions: {
    setData: assign({
      data: (_, event) => received(event),
      pristineData: (_, event) => received(event)
    }),
    setSavedData: assign({
      data: (_, event) => received(event),
      pristineData: (_, event) => received(event),
      isTouched: () => ({})
    }),
    validate: assign({
      validationErrors: ({data}) => ({
        issuer: required(data, 'issuer'),
        clientId: required(data, 'clientId'),
        clientSecret: data.clientSecretSet ? null : required(data, 'clientSecret'),
        redirectUri: required(data, 'redirectUri')
      })
    })
  },
  services: {
    fetchData: () => Axios.get(ssoApi.SETTINGS),
    saveData: ({data}) => Axios.put(ssoApi.SETTINGS, data)
  }
});
