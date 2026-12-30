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

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.sonatype.nexus.common.cooperation2.CooperationException;
import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.docker.DockerException.Code;
import org.sonatype.nexus.repository.docker.DockerPath.Kind;
import org.sonatype.nexus.repository.httpclient.RemoteBlockedIOException;
import org.sonatype.nexus.repository.proxy.ProxyFacetSupport;
import org.sonatype.nexus.repository.proxy.ProxyServiceException;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.Context;
import org.sonatype.nexus.repository.view.Handler;
import org.sonatype.nexus.repository.view.Response;

import org.apache.http.Header;
import org.apache.http.HttpHeaders;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import static org.sonatype.nexus.repository.docker.DockerException.Code.DENIED;
import static org.sonatype.nexus.repository.docker.DockerException.Code.TOOMANYREQUESTS;
import static org.sonatype.nexus.repository.docker.DockerException.Code.UNAVAILABLE;
import static org.sonatype.nexus.repository.http.HttpMethods.GET;
import static org.sonatype.nexus.repository.http.HttpMethods.HEAD;

/**
 * Answers the requests of the registry protocol for proxy repositories.
 */
@Component
class DockerProxyHandler
    implements Handler
{
  private static final Logger log = LoggerFactory.getLogger(DockerProxyHandler.class);

  @Override
  public Response handle(final Context context) throws Exception {
    String action = context.getRequest().getAction();
    if (!GET.equals(action) && !HEAD.equals(action)) {
      throw DockerHandler.unsupported();
    }
    DockerPath path = DockerPath.parse(context.getRequest().getPath());
    DockerProxyFacet proxy = context.getRepository().facet(DockerProxyFacet.class);
    return switch (path.kind()) {
      case CATALOG -> DockerHandler.list(context, "repositories",
          context.getRepository().facet(DockerContentFacet.class).images(), Map.of());
      case TAGS -> tags(context, proxy, path);
      case MANIFEST, BLOB -> content(context, proxy, path);
      case UPLOAD -> throw DockerHandler.unsupported();
    };
  }

  private static Response tags(final Context context, final DockerProxyFacet proxy, final DockerPath path) {
    List<String> tags = proxy.tags(path.image());
    return tags.isEmpty()
        ? DockerResponses.error(Code.NAME_UNKNOWN, 404, "There is no such image")
        : DockerHandler.list(context, "tags", tags, Map.of("name", path.image()));
  }

  private static Response content(final Context context, final DockerProxyFacet proxy, final DockerPath path) {
    Code unknown = path.kind() == Kind.BLOB ? Code.BLOB_UNKNOWN : Code.MANIFEST_UNKNOWN;
    try {
      Content content;
      if (path.kind() == Kind.MANIFEST) {
        content = proxy.get(context);
      }
      else {
        content = HEAD.equals(context.getRequest().getAction())
            ? proxy.describeBlob(context).orElse(null)
            : proxy.getBlob(context);
      }
      if (content != null) {
        return DockerResponses.ok(content, digest(content, path));
      }
      if (context.getAttributes().contains(ProxyFacetSupport.PROXY_REMOTE_FETCH_SKIP_MARKER)
          || context.getAttributes().contains(ProxyFacetSupport.PROXY_TELEMETRY_BLOCKING_MARKER)) {
        throw new DockerException(DENIED, "Nexus currently does not get anything from other registries");
      }
      // a response, which will be remembered for a while; not so the exceptions below
      return DockerResponses.error(unknown, 404, "The registry does not have this");
    }
    catch (ProxyServiceException e) {
      int status = e.getHttpResponse().getStatusLine().getStatusCode();
      if (status == 429) {
        Response response = DockerResponses.error(TOOMANYREQUESTS, 429,
            "The registry limits the number of downloads; a login in the settings of the repository may raise the limit");
        Header retryAfter = e.getHttpResponse().getFirstHeader(HttpHeaders.RETRY_AFTER);
        if (retryAfter != null) {
          response.getHeaders().set(HttpHeaders.RETRY_AFTER, retryAfter.getValue());
        }
        return response;
      }
      if (status == 401 || status == 403) {
        // Docker Hub also says this if there is no such image
        throw new DockerException(unknown, "The registry does not have this, or does not give access to it");
      }
      throw new DockerException(UNAVAILABLE, "The registry answers with status " + status);
    }
    catch (RemoteBlockedIOException | CooperationException e) {
      throw new DockerException(UNAVAILABLE, e.getMessage());
    }
    catch (IOException e) {
      log.debug("Cannot get {} for {}", path, context.getRepository().getName(), e);
      throw new DockerException(UNAVAILABLE, 502, "Cannot get this from the registry: " + e.getMessage());
    }
  }

  private static String digest(final Content content, final DockerPath path) {
    return DockerDigest.isDigest(path.reference())
        ? path.reference()
        : DockerContentFacet.digestOf(content.getAttributes().require(Asset.class));
  }
}
