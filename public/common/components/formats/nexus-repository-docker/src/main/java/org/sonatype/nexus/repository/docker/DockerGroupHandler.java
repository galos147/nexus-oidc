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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.group.GroupFacet;
import org.sonatype.nexus.repository.routing.RoutingRuleHelper;
import org.sonatype.nexus.repository.view.Context;
import org.sonatype.nexus.repository.view.Handler;
import org.sonatype.nexus.repository.view.Response;
import org.sonatype.nexus.repository.view.ViewFacet;

import org.apache.shiro.SecurityUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.repository.docker.DockerException.Code.NAME_UNKNOWN;
import static org.sonatype.nexus.repository.http.HttpMethods.GET;
import static org.sonatype.nexus.repository.http.HttpMethods.HEAD;
import static org.sonatype.nexus.repository.http.HttpStatus.NOT_FOUND;

/**
 * Answers the requests of the registry protocol for groups: the first member that has the content wins, and lists
 * have the entries of all members.
 */
@Component
class DockerGroupHandler
    implements Handler
{
  private final RoutingRuleHelper routingRules;

  @Autowired
  DockerGroupHandler(final RoutingRuleHelper routingRules) {
    this.routingRules = requireNonNull(routingRules);
  }

  @Override
  public Response handle(final Context context) throws Exception {
    String action = context.getRequest().getAction();
    if (!GET.equals(action) && !HEAD.equals(action)) {
      throw DockerHandler.unsupported();
    }
    DockerPath path = DockerPath.parse(context.getRequest().getPath());
    return switch (path.kind()) {
      case CATALOG -> {
        TreeSet<String> images = new TreeSet<>();
        members(context).forEach(member -> images.addAll(member.facet(DockerContentFacet.class).images()));
        yield DockerHandler.list(context, "repositories", List.copyOf(images), Map.of());
      }
      case TAGS -> {
        TreeSet<String> tags = new TreeSet<>();
        members(context).stream()
            .filter(member -> routingRules.isAllowed(member, context.getRequest().getPath()))
            .forEach(member -> tags.addAll(tags(member, path.image())));
        yield tags.isEmpty()
            ? DockerResponses.error(NAME_UNKNOWN, 404, "There is no such image")
            : DockerHandler.list(context, "tags", List.copyOf(tags), Map.of("name", path.image()));
      }
      case MANIFEST, BLOB -> first(context, path);
      case UPLOAD -> throw DockerHandler.unsupported();
    };
  }

  /** All members other than groups, without those that are offline or that this user must log in for. */
  private static List<Repository> members(final Context context) {
    boolean user = DockerServlet.isUser(SecurityUtils.getSubject());
    return context.getRepository()
        .facet(GroupFacet.class)
        .leafMembers()
        .stream()
        .filter(member -> member.getConfiguration().isOnline())
        .filter(member -> user || !DockerSecurityFacet.isLoginRequired(member))
        .toList();
  }

  private static List<String> tags(final Repository member, final String image) {
    return member.optionalFacet(DockerProxyFacet.class)
        .map(proxy -> proxy.tags(image))
        .orElseGet(() -> member.facet(DockerContentFacet.class).tags(image));
  }

  private static Response first(final Context context, final DockerPath path) throws Exception {
    List<Repository> members = new ArrayList<>(members(context));
    if (DockerDigest.isDigest(path.reference())) {
      // the content is the same everywhere, so there is no need to ask other registries for what is here
      members.sort(Comparator.comparing(member -> !has(member, path)));
    }
    Response failure = null;
    for (Repository member : members) {
      Response response = member.facet(ViewFacet.class).dispatch(context.getRequest(), context);
      if (response.getStatus().isSuccessful()) {
        return response;
      }
      if (failure == null || failure.getStatus().getCode() == NOT_FOUND) {
        failure = response; // tells more than that the last member does not have it
      }
    }
    return failure != null ? failure : DockerResponses.error(NAME_UNKNOWN, 404, "There is no such image");
  }

  private static boolean has(final Repository member, final DockerPath path) {
    DockerContentFacet content = member.facet(DockerContentFacet.class);
    return (path.kind() == DockerPath.Kind.BLOB
        ? content.blob(path.image(), path.reference())
        : content.manifest(path.image(), path.reference())).isPresent();
  }
}
