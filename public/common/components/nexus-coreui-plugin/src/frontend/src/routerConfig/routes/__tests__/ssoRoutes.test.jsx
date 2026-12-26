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
import {isVisible} from '@sonatype/nexus-ui-plugin';

import {adminRoutes} from '../adminRoutes';
import {previewAdminRoutes} from '../previewAdminRoutes';
import {previewUserRoutes} from '../previewUserRoutes';
import {userRoutes} from '../userRoutes';

jest.mock('swagger-ui-react', () => jest.fn().mockReturnValue(null));

const requirements = (routes, name) => routes.find((route) => route.name === name).data.visibilityRequirements;

describe('single sign-on routes', () => {
  const given = ({permissions = [], states = {}, user = {id: 'jdoe'}}) => {
    global.NX.Permissions.check = jest.fn((permission) => permissions.includes(permission));
    global.NX.State.getValue = jest.fn((key, defaultValue) => states[key] ?? defaultValue);
    global.NX.State.getUser = jest.fn(() => user);
    global.NX.Security.hasUser = jest.fn(() => !!user);
  };

  describe.each([
    ['admin.security.sso', adminRoutes],
    ['preview.admin.security.sso', previewAdminRoutes]
  ])('%s', (name, routes) => {
    const states = {ssoAdministration: true};

    it('is for administrators only', () => {
      given({permissions: ['nexus:*'], states});
      expect(isVisible(requirements(routes, name))).toBe(true);

      given({permissions: ['nexus:settings:read', 'nexus:settings:update', 'nexus:users:read'], states});
      expect(isVisible(requirements(routes, name))).toBe(false);
    });

    it('does not exist where the server has no such feature', () => {
      given({permissions: ['nexus:*']});
      expect(isVisible(requirements(routes, name))).toBe(false);
    });
  });

  it.each([
    ['user.download-token', userRoutes],
    ['preview.user.downloadtoken', previewUserRoutes]
  ])('%s is only for users whom the server lets have a token', (name, routes) => {
    given({states: {ssoDownloadToken: true}});
    expect(isVisible(requirements(routes, name))).toBe(true);

    given({states: {ssoDownloadToken: false}});
    expect(isVisible(requirements(routes, name))).toBe(false);
  });
});
