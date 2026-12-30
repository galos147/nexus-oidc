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

import org.sonatype.nexus.repository.Format;
import org.sonatype.nexus.repository.RecipeSupport;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.Type;
import org.sonatype.nexus.repository.content.browse.BrowseFacet;
import org.sonatype.nexus.repository.content.search.SearchFacet;
import org.sonatype.nexus.repository.http.PartialFetchHandler;
import org.sonatype.nexus.repository.security.SecurityHandler;
import org.sonatype.nexus.repository.view.ConfigurableViewFacet;
import org.sonatype.nexus.repository.view.Handler;
import org.sonatype.nexus.repository.view.Route;
import org.sonatype.nexus.repository.view.Router;
import org.sonatype.nexus.repository.view.ViewFacet;
import org.sonatype.nexus.repository.view.handlers.ContentHeadersHandler;
import org.sonatype.nexus.repository.view.handlers.ExceptionHandler;
import org.sonatype.nexus.repository.view.handlers.HandlerContributor;
import org.sonatype.nexus.repository.view.handlers.LastDownloadedHandler;
import org.sonatype.nexus.repository.view.handlers.TimingHandler;
import org.sonatype.nexus.repository.view.matchers.AlwaysMatcher;

import jakarta.inject.Provider;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * What the recipes for all types of repositories have in common.
 */
abstract class DockerRecipeSupport
    extends RecipeSupport
{
  @Autowired
  private Provider<DockerSecurityFacet> securityFacet;

  @Autowired
  private Provider<DockerConnectorFacet> connectorFacet;

  @Autowired
  private Provider<ConfigurableViewFacet> viewFacet;

  @Autowired
  private Provider<DockerContentFacet> contentFacet;

  @Autowired
  private Provider<DockerMaintenanceFacet> maintenanceFacet;

  @Autowired
  private Provider<SearchFacet> searchFacet;

  @Autowired
  private Provider<BrowseFacet> browseFacet;

  @Autowired
  private TimingHandler timingHandler;

  @Autowired
  private SecurityHandler securityHandler;

  @Autowired
  private ExceptionHandler exceptionHandler;

  @Autowired
  private DockerErrorHandler errorHandler;

  @Autowired
  private HandlerContributor handlerContributor;

  @Autowired
  private PartialFetchHandler partialFetchHandler;

  @Autowired
  private ContentHeadersHandler contentHeadersHandler;

  @Autowired
  private LastDownloadedHandler lastDownloadedHandler;

  DockerRecipeSupport(final Type type, final Format format) {
    super(type, format);
  }

  /** Attaches the facets that every repository has. */
  final void attachCommon(final Repository repository, final Handler... handlers) throws Exception {
    repository.attach(securityFacet.get());
    repository.attach(view(handlers));
    repository.attach(contentFacet.get());
    repository.attach(browseFacet.get());
    repository.attach(connectorFacet.get());
  }

  /** Attaches the facets of repositories with content of their own. */
  final void attachContent(final Repository repository) throws Exception {
    repository.attach(maintenanceFacet.get());
    repository.attach(searchFacet.get());
  }

  private ViewFacet view(final Handler... handlers) {
    Route.Builder route = new Route.Builder()
        .matcher(new AlwaysMatcher())
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(exceptionHandler)
        .handler(errorHandler)
        .handler(handlerContributor)
        .handler(partialFetchHandler)
        .handler(contentHeadersHandler)
        .handler(lastDownloadedHandler);
    for (Handler handler : handlers) {
      route.handler(handler);
    }
    ConfigurableViewFacet facet = viewFacet.get();
    facet.configure(new Router.Builder()
        .route(route.create())
        .defaultHandlers(context -> DockerResponses.error(DockerHandler.unsupported()))
        .create());
    return facet;
  }
}
