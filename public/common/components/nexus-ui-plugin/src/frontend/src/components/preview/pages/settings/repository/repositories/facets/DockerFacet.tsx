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

import React, { useCallback, useEffect } from 'react';
import { Text } from '@radix-ui/themes';

import {
  SettingsFormSection,
  SettingsTextInput,
  SettingsCheckbox,
} from '../../../../../shared/form';
import { restClient, ENDPOINTS } from '../../../../../../../interface/api';

import {
  RepositoryFormData,
  RepositoryFormErrors,
} from '../types';

import UIStrings from '../../../../../../../constants/pages/admin/repository/RepositoriesStrings';

import './DockerFacet.scss';

interface DockerFacetProps {
  formData: RepositoryFormData;
  onNestedChange: <K extends keyof RepositoryFormData>(
    key: K,
    updates: Partial<RepositoryFormData[K]>
  ) => void;
  errors?: RepositoryFormErrors;
  isCloud?: boolean;
}

/**
 * DockerFacet - Docker-specific repository configuration
 *
 * Every repository is reachable through its name in the path. In addition, it can have ports of its own.
 *
 * Note: In cloud (isCloud=true), there are no ports.
 */
export function DockerFacet({
  formData,
  onNestedChange,
  errors,
  isCloud = false,
}: DockerFacetProps) {
  // In cloud environments, path-based routing is required. Automatically set
  // pathEnabled=true and clear connector-only fields when isCloud changes.
  useEffect(() => {
    if (isCloud && !formData.docker?.pathEnabled) {
      onNestedChange('docker', {
        pathEnabled: true,
        httpPort: null,
        httpsPort: null,
        subdomain: null,
      });
    }
  }, [isCloud, formData.docker?.pathEnabled, onNestedChange]); 

  const handleSuggestPort = useCallback(async (field: 'httpPort' | 'httpsPort') => {
    try {
      const otherPort = field === 'httpPort'
        ? formData.docker?.httpsPort
        : formData.docker?.httpPort;
      const url = otherPort
        ? `${ENDPOINTS.DOCKER_SUGGEST_PORT}?exclude=${otherPort}`
        : ENDPOINTS.DOCKER_SUGGEST_PORT;
      const suggested = await restClient.get<number>(url);
      onNestedChange('docker', { [field]: suggested });
    } catch (e: unknown) {
      // Non-blocking: suggest-port failure should never prevent repo creation.
      // User can enter a port manually.
      const status = (e as {response?: {status?: number}})?.response?.status;
      const message = (e as {message?: string})?.message;
      console.warn('Could not suggest Docker connector port:', status ?? message);
    }
  }, [formData.docker, onNestedChange]);

  return (
    <>
      <SettingsFormSection
        title={UIStrings.DOCKER.REGISTRY.title}
        description={UIStrings.DOCKER.REGISTRY.description}
      >
        {!isCloud && (
          <>
            <SettingsTextInput
              name="docker-httpPort"
              label={UIStrings.DOCKER.HTTP_CONNECTOR.label}
              value={formData.docker?.httpPort?.toString() || ''}
              onChange={(value) => onNestedChange('docker', {
                httpPort: value ? parseInt(value, 10) : null,
              })}
              helpText={UIStrings.DOCKER.HTTP_CONNECTOR.helpText}
              placeholder={UIStrings.DOCKER.HTTP_CONNECTOR.placeholder}
              type="number"
              error={errors?.['docker.httpPort'] || ''}
            />
            <Text as="p" size="1" className="settings-text-input__help">
              <button
                type="button"
                className="docker-facet-suggest-link"
                onClick={() => handleSuggestPort('httpPort')}
              >
                {UIStrings.DOCKER.HTTP_CONNECTOR.suggestPort}
              </button>
            </Text>

            <SettingsTextInput
              name="docker-httpsPort"
              label={UIStrings.DOCKER.HTTPS_CONNECTOR.label}
              value={formData.docker?.httpsPort?.toString() || ''}
              onChange={(value) => onNestedChange('docker', {
                httpsPort: value ? parseInt(value, 10) : null,
              })}
              helpText={UIStrings.DOCKER.HTTPS_CONNECTOR.helpText}
              placeholder={UIStrings.DOCKER.HTTPS_CONNECTOR.placeholder}
              type="number"
              error={errors?.['docker.httpsPort'] || ''}
            />
            <Text as="p" size="1" className="settings-text-input__help">
              <button
                type="button"
                className="docker-facet-suggest-link"
                onClick={() => handleSuggestPort('httpsPort')}
              >
                {UIStrings.DOCKER.HTTPS_CONNECTOR.suggestPort}
              </button>
            </Text>
          </>
        )}

        <SettingsCheckbox
          name="docker-forceBasicAuth"
          label={UIStrings.DOCKER.FORCE_BASIC_AUTH.label}
          checked={formData.docker?.forceBasicAuth ?? false}
          onChange={(checked) => onNestedChange('docker', { forceBasicAuth: checked })}
          description={UIStrings.DOCKER.FORCE_BASIC_AUTH.description}
        />
      </SettingsFormSection>
    </>
  );
}

export default DockerFacet;
