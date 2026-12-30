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
import { render, screen, fireEvent } from '@testing-library/react';
import { Theme } from '@radix-ui/themes';
import { DockerFacet } from '../DockerFacet';
import { RepositoryFormData } from '../../types';

const CONNECTOR_FORM_DATA: RepositoryFormData = {
  name: 'test-docker',
  format: 'docker',
  type: 'hosted',
  online: true,
  storage: { blobStoreName: 'default', strictContentTypeValidation: true },
  docker: { forceBasicAuth: false, v1Enabled: false, pathEnabled: false },
};

const PATH_BASED_FORM_DATA: RepositoryFormData = {
  name: 'test-docker',
  format: 'docker',
  type: 'hosted',
  online: true,
  storage: { blobStoreName: 'default', strictContentTypeValidation: true },
  docker: { forceBasicAuth: false, v1Enabled: false, pathEnabled: true },
};

const DEFAULT_FORM_DATA: RepositoryFormData = {
  name: 'test-docker',
  format: 'docker',
  type: 'hosted',
  online: true,
  storage: { blobStoreName: 'default', strictContentTypeValidation: true },
  docker: { forceBasicAuth: false, v1Enabled: false },
};

const PROXY_FORM_DATA: RepositoryFormData = {
  ...CONNECTOR_FORM_DATA,
  type: 'proxy',
  dockerProxy: { indexType: 'HUB', cacheForeignLayers: false, foreignLayerUrlWhitelist: [] },
};

function renderFacet(props: Partial<React.ComponentProps<typeof DockerFacet>> = {}) {
  const defaultProps = {
    formData: CONNECTOR_FORM_DATA,
    onNestedChange: jest.fn(),
    errors: {},
  };
  return render(
    <Theme>
      <DockerFacet {...defaultProps} {...props} />
    </Theme>
  );
}

describe('DockerFacet', () => {
  it('renders Docker Registry API Support section', () => {
    renderFacet();
    expect(screen.getByText('Docker Registry API Support')).toBeInTheDocument();
  });

  it.each([
    ['connector', CONNECTOR_FORM_DATA],
    ['path-based', PATH_BASED_FORM_DATA],
    ['proxy', PROXY_FORM_DATA],
  ])('shows ports and authentication, but nothing unsupported, for %s data', (_, formData) => {
    renderFacet({ formData });
    expect(screen.getByText('HTTP Connector')).toBeInTheDocument();
    expect(screen.getByText('HTTPS Connector')).toBeInTheDocument();
    expect(screen.getByText('Force Basic Authentication')).toBeInTheDocument();
    for (const unsupported of ['Routing Mode', 'Subdomain', 'Enable Docker V1 API', 'Docker Index', /foreign layers/i]) {
      expect(screen.queryByText(unsupported)).not.toBeInTheDocument();
    }
  });

  it('calls onNestedChange when force auth is toggled', () => {
    const onNestedChange = jest.fn();
    renderFacet({ onNestedChange });

    const checkbox = screen.getByRole('checkbox', { name: /force basic/i });
    fireEvent.click(checkbox);

    expect(onNestedChange).toHaveBeenCalledWith('docker', { forceBasicAuth: true });
  });

  it('displays port validation error when provided', () => {
    const errors = { 'docker.httpPort': 'Port must be between 1 and 65535' };
    renderFacet({ errors });
    expect(screen.getByText('Port must be between 1 and 65535')).toBeInTheDocument();
  });

  describe('cloud environment (isCloud=true)', () => {
    it('hides HTTP Connector field in cloud', () => {
      renderFacet({ isCloud: true, formData: CONNECTOR_FORM_DATA });
      expect(screen.queryByText('HTTP Connector')).not.toBeInTheDocument();
    });

    it('hides HTTPS Connector field in cloud', () => {
      renderFacet({ isCloud: true, formData: CONNECTOR_FORM_DATA });
      expect(screen.queryByText('HTTPS Connector')).not.toBeInTheDocument();
    });

    it('still shows Force Basic Authentication in cloud', () => {
      renderFacet({ isCloud: true });
      expect(screen.getByText('Force Basic Authentication')).toBeInTheDocument();
    });

    it('calls onNestedChange to set pathEnabled=true when isCloud=true and pathEnabled is false', () => {
      const onNestedChange = jest.fn();
      renderFacet({ isCloud: true, formData: CONNECTOR_FORM_DATA, onNestedChange });
      expect(onNestedChange).toHaveBeenCalledWith('docker', {
        pathEnabled: true,
        httpPort: null,
        httpsPort: null,
        subdomain: null,
      });
    });

    it('does not call onNestedChange when isCloud=true and pathEnabled is already true', () => {
      const onNestedChange = jest.fn();
      renderFacet({ isCloud: true, formData: PATH_BASED_FORM_DATA, onNestedChange });
      expect(onNestedChange).not.toHaveBeenCalled();
    });
  });
});
