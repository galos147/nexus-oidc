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
package org.sonatype.nexus.repository.docker;

import javax.annotation.Nullable;

import org.sonatype.nexus.repository.Facet;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.security.ContentPermissionChecker;
import org.sonatype.nexus.repository.security.SecurityFacetSupport;
import org.sonatype.nexus.repository.security.SelectorEvaluationCache;
import org.sonatype.nexus.repository.security.VariableResolverAdapter;
import org.sonatype.nexus.repository.view.Request;

import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.AuthorizationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.security.BreadActions.READ;

/**
 * Checks permissions for images.
 */
@Component
@Facet.Exposed
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class DockerSecurityFacet
    extends SecurityFacetSupport
{
  private final VariableResolverAdapter variableResolver;

  private final ContentPermissionChecker permissionChecker;

  @Autowired
  DockerSecurityFacet(
      final DockerSecurityContributor securityContributor,
      @Qualifier("simple") final VariableResolverAdapter variableResolver,
      final ContentPermissionChecker permissionChecker)
  {
    super(securityContributor, variableResolver, permissionChecker);
    this.variableResolver = requireNonNull(variableResolver);
    this.permissionChecker = requireNonNull(permissionChecker);
  }

  /** Checks this here as well, because repositories also have the address {@code /repository/<name>}. */
  @Override
  public void ensurePermitted(final Request request, @Nullable final SelectorEvaluationCache selectorCache) {
    if (isLoginRequired(getRepository()) && !DockerServlet.isUser(SecurityUtils.getSubject())) {
      throw new AuthorizationException("This repository requires a login");
    }
    super.ensurePermitted(request, selectorCache);
  }

  static boolean isLoginRequired(final Repository repository) {
    return Boolean.TRUE.equals(repository.getConfiguration().attributes(DockerFormat.NAME).get("forceBasicAuth"));
  }

  /** Whether the user may read what is at this path, whichever path was requested. */
  boolean mayRead(final String path) {
    return permissionChecker.isPermitted(getRepository().getName(), DockerFormat.NAME, READ,
        variableResolver.fromPath(path, DockerFormat.NAME));
  }
}
