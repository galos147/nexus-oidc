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
package org.sonatype.nexus.repository.docker.rest;

import java.util.Map;

import org.sonatype.nexus.common.collect.NestedAttributesMap;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.config.Configuration;
import org.sonatype.nexus.repository.docker.DockerConnectorFacet;
import org.sonatype.nexus.repository.docker.DockerFormat;
import org.sonatype.nexus.repository.rest.api.SimpleApiRepositoryAdapter;
import org.sonatype.nexus.repository.rest.api.model.AbstractApiRepository;
import org.sonatype.nexus.repository.rest.api.model.DockerHostedStorageAttributes;
import org.sonatype.nexus.repository.rest.api.model.HostedStorageAttributes;
import org.sonatype.nexus.repository.routing.RoutingRuleStore;
import org.sonatype.nexus.repository.types.GroupType;
import org.sonatype.nexus.repository.types.HostedType;
import org.sonatype.nexus.repository.types.ProxyType;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static org.sonatype.nexus.repository.config.ConfigurationConstants.LATEST_POLICY;
import static org.sonatype.nexus.repository.config.ConfigurationConstants.STORAGE;

/**
 * Describes Docker repositories in the REST API.
 */
@Component
@Qualifier(DockerFormat.NAME)
public class DockerRepositoryAdapter
    extends SimpleApiRepositoryAdapter
{
  @Autowired
  public DockerRepositoryAdapter(final RoutingRuleStore routingRuleStore) {
    super(routingRuleStore);
  }

  @Override
  public AbstractApiRepository adapt(final Repository repository) {
    String name = repository.getName();
    String url = repository.getUrl();
    boolean online = repository.getConfiguration().isOnline();
    DockerAttributes docker = dockerAttributes(repository.getConfiguration());
    return switch (repository.getType().toString()) {
      case HostedType.NAME -> new DockerHostedApiRepository(name, url, online,
          hostedStorage(repository),
          getCleanupPolicyAttributes(repository),
          getComponentAttributes(repository),
          docker);
      case ProxyType.NAME -> new DockerProxyApiRepository(name, url, online,
          getStorageAttributes(repository),
          getCleanupPolicyAttributes(repository),
          getProxyAttributes(repository),
          getNegativeCacheAttributes(repository),
          getHttpClientAttributes(repository),
          getRoutingRuleName(repository),
          getReplicationAttributes(repository),
          docker,
          dockerProxyAttributes(repository.getConfiguration()));
      case GroupType.NAME -> new DockerGroupApiRepository(name, url, online,
          getStorageAttributes(repository),
          getGroupAttributes(repository),
          docker);
      default -> throw new IllegalArgumentException("Unsupported repository type: " + repository.getType());
    };
  }

  private DockerHostedStorageAttributes hostedStorage(final Repository repository) {
    HostedStorageAttributes storage = getHostedStorageAttributes(repository);
    return new DockerHostedStorageAttributes(
        storage.getBlobStoreName(),
        storage.getStrictContentTypeValidation(),
        storage.getGlobalDistribution(),
        storage.getWritePolicy(),
        repository.getConfiguration().attributes(STORAGE).get(LATEST_POLICY, Boolean.class, false));
  }

  private static DockerAttributes dockerAttributes(final Configuration configuration) {
    // the forms store numbers as they come
    Map<String, Integer> ports = DockerConnectorFacet.ports(configuration);
    Object forceBasicAuth = configuration.attributes(DockerFormat.NAME).get("forceBasicAuth");
    return new DockerAttributes(
        Boolean.TRUE.equals(forceBasicAuth), ports.get("httpPort"), ports.get("httpsPort"), false, null);
  }

  private static DockerProxyAttributes dockerProxyAttributes(final Configuration configuration) {
    NestedAttributesMap attributes = configuration.attributes("dockerProxy");
    return new DockerProxyAttributes(
        attributes.get("indexType", String.class), attributes.get("indexUrl", String.class), false);
  }

  static void set(final Configuration configuration, final DockerAttributes docker) {
    NestedAttributesMap attributes = configuration.attributes(DockerFormat.NAME);
    attributes.set("forceBasicAuth", docker.getForceBasicAuth());
    attributes.set("httpPort", docker.getHttpPort());
    attributes.set("httpsPort", docker.getHttpsPort());
    attributes.set("v1Enabled", false);
  }
}
