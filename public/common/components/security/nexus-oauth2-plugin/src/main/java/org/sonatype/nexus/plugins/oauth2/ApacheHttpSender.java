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
package org.sonatype.nexus.plugins.oauth2;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import com.nimbusds.oauth2.sdk.http.HTTPRequestSender;
import com.nimbusds.oauth2.sdk.http.HTTPResponse;
import com.nimbusds.oauth2.sdk.http.ReadOnlyHTTPRequest;
import com.nimbusds.oauth2.sdk.http.ReadOnlyHTTPResponse;
import org.apache.http.Header;
import org.apache.http.HttpEntity;
import org.apache.http.client.HttpClient;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.Configurable;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.client.methods.RequestBuilder;
import org.apache.http.entity.StringEntity;

import static java.util.Objects.requireNonNull;

/**
 * Sends the OIDC library's requests through a Nexus-managed HTTP client, so that proxy and trust settings apply.
 * Redirects are never followed: only the validated endpoint itself may see credentials or supply keys.
 */
class ApacheHttpSender
    implements HTTPRequestSender
{
  private static final int MAXIMUM_RESPONSE_BYTES = 1024 * 1024;

  private final HttpClient client;

  ApacheHttpSender(final HttpClient client) {
    this.client = requireNonNull(client);
  }

  @Override
  public ReadOnlyHTTPResponse send(final ReadOnlyHTTPRequest request) throws IOException {
    RequestBuilder builder = RequestBuilder.create(request.getMethod().name()).setUri(request.getURI())
        .setConfig(withoutRedirects());
    request.getHeaderMap().forEach((name, values) -> values.forEach(value -> builder.addHeader(name, value)));
    if (request.getBody() != null) {
      // the Content-Type header is already among the copied headers
      StringEntity entity = new StringEntity(request.getBody(), StandardCharsets.UTF_8);
      entity.setContentType((Header) null);
      builder.setEntity(entity);
    }
    HttpUriRequest outgoing = builder.build();

    return client.execute(outgoing, incoming -> {
      HTTPResponse response = new HTTPResponse(incoming.getStatusLine().getStatusCode());
      for (Header header : incoming.getAllHeaders()) {
        response.setHeader(header.getName(), header.getValue());
      }
      response.setBody(read(incoming.getEntity()));
      return response;
    });
  }

  private RequestConfig withoutRedirects() {
    // a request-level config replaces the client's, so start from that one to keep its timeouts and proxy
    RequestConfig defaults = client instanceof Configurable configurable ? configurable.getConfig() : null;
    return (defaults == null ? RequestConfig.custom() : RequestConfig.copy(defaults))
        .setRedirectsEnabled(false)
        .build();
  }

  private static String read(final HttpEntity entity) throws IOException {
    if (entity == null) {
      return null;
    }
    byte[] body = entity.getContent().readNBytes(MAXIMUM_RESPONSE_BYTES + 1);
    if (body.length > MAXIMUM_RESPONSE_BYTES) {
      throw new IOException("Response from the identity provider is too large");
    }
    return new String(body, StandardCharsets.UTF_8);
  }
}
