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
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nullable;

import org.sonatype.nexus.repository.httpclient.HttpClientFacet;
import org.sonatype.nexus.repository.httpclient.OutboundRequestMetricRecorder;
import org.sonatype.nexus.repository.httpclient.RemoteBlockedIOException;
import org.sonatype.nexus.repository.types.ProxyType;
import org.sonatype.nexus.validation.ssrf.AntiSsrfService;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import jakarta.validation.ValidationException;
import org.apache.http.Header;
import org.apache.http.HttpHeaders;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.Configurable;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.client.methods.RequestBuilder;
import org.apache.http.client.protocol.HttpClientContext;
import org.apache.http.client.utils.HttpClientUtils;
import org.apache.http.client.utils.URIBuilder;
import org.apache.http.client.utils.URIUtils;
import org.apache.http.impl.client.BasicCredentialsProvider;
import org.apache.http.protocol.HttpContext;

import static java.util.Objects.requireNonNull;

/**
 * Sends requests to another registry: gets the tokens it demands, and follows redirects to where it keeps its content.
 * The HTTP client would follow them as well, but with the token or the password, which are not for that other host.
 */
class DockerUpstream
{
  private static final int MAX_REDIRECTS = 5;

  private static final int MAX_TOKEN_RESPONSE = 1024 * 1024;

  /** What the specification says if the response does not. */
  private static final int DEFAULT_LIFETIME = 60;

  private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);

  private static final Pattern PARAMETER = Pattern.compile("(\\w+)\\s*=\\s*(?:\"([^\"]*)\"|([^\\s,\"]+))");

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final HttpClientFacet http;

  private final URI registry;

  private final AntiSsrfService antiSsrf;

  private final Cache<String, Token> tokens =
      CacheBuilder.newBuilder().maximumSize(1000).expireAfterWrite(Duration.ofHours(1)).build();

  private record Token(String value, Instant expires)
  {
  }

  DockerUpstream(final HttpClientFacet http, final URI registry, final AntiSsrfService antiSsrf) {
    this.http = requireNonNull(http);
    this.registry = requireNonNull(registry);
    this.antiSsrf = requireNonNull(antiSsrf);
  }

  /**
   * @param image name of the image at the registry, for which a token is needed
   * @return the final response, which the caller has to close
   */
  HttpResponse execute(final HttpUriRequest request, final String image) throws IOException {
    if (!isRegistry(request.getURI())) {
      throw new IOException("The address does not belong to the registry");
    }
    String fixedToken = http.getBearerToken();
    String token = fixedToken != null ? fixedToken : cachedToken(image);
    HttpResponse response = send(request, request.getURI(), token, true);
    if (response.getStatusLine().getStatusCode() == 401 && fixedToken == null) {
      Optional<Map<String, String>> challenge = challenge(response);
      if (challenge.isPresent()) {
        HttpClientUtils.closeQuietly(response);
        token = requestToken(challenge.get(), image);
        response = send(request, request.getURI(), token, true);
      }
    }
    return followRedirects(request, response, token);
  }

  private HttpResponse followRedirects(
      final HttpUriRequest request,
      final HttpResponse first,
      final String token) throws IOException
  {
    HttpResponse response = first;
    URI uri = request.getURI();
    for (int i = 0; REDIRECTS.contains(response.getStatusLine().getStatusCode()); i++) {
      Header location = response.getFirstHeader(HttpHeaders.LOCATION);
      HttpClientUtils.closeQuietly(response);
      if (location == null || i == MAX_REDIRECTS) {
        throw new IOException("The registry redirects too often, or to nowhere");
      }
      uri = resolve(uri, location.getValue());
      boolean same = isRegistry(uri);
      response = send(request, uri, same ? token : null, same);
    }
    return response;
  }

  private HttpResponse send(
      final HttpUriRequest request,
      final URI uri,
      @Nullable final String token,
      final boolean mayAuthenticate) throws IOException
  {
    RequestBuilder builder = RequestBuilder.copy(request).setUri(uri);
    if (token != null) {
      builder.setHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }
    return execute(builder, mayAuthenticate);
  }

  /** @param mayAuthenticate whether the request is for the registry itself, which is the only one to get the password */
  private HttpResponse execute(final RequestBuilder request, final boolean mayAuthenticate) throws IOException
  {
    HttpClient client = http.getHttpClient();
    RequestConfig defaults = client instanceof Configurable configurable ? configurable.getConfig() : null;
    request.setConfig(RequestConfig.copy(defaults == null ? RequestConfig.DEFAULT : defaults)
        .setRedirectsEnabled(false)
        // the client would answer every host that asks for the password
        .setAuthenticationEnabled(mayAuthenticate)
        // addresses may be signed as they are
        .setNormalizeUri(false)
        .build());
    try {
      antiSsrf.validateHost(request.getUri().getHost());
    }
    catch (ValidationException e) {
      throw new RemoteBlockedIOException("Access to " + request.getUri().getHost() + " blocked: " + e.getMessage());
    }
    return client.execute(request.build(), context(mayAuthenticate));
  }

  /** Always a new one, as the client keeps in it how it has logged in, and would do the same at the next host. */
  private static HttpContext context(final boolean mayAuthenticate) {
    HttpClientContext context = HttpClientContext.create();
    context.setAttribute(OutboundRequestMetricRecorder.CONTEXT_FORMAT, DockerFormat.NAME);
    context.setAttribute(OutboundRequestMetricRecorder.CONTEXT_REPOSITORY_TYPE, ProxyType.NAME);
    if (!mayAuthenticate) {
      context.setCredentialsProvider(new BasicCredentialsProvider());
    }
    return context;
  }

  @Nullable
  private String cachedToken(final String image) {
    Token token = tokens.getIfPresent(image);
    return token != null && token.expires().isAfter(Instant.now()) ? token.value() : null;
  }

  private String requestToken(final Map<String, String> challenge, final String image) throws IOException
  {
    URI uri = resolve(registry, challenge.getOrDefault("realm", ""));
    RequestBuilder request = RequestBuilder.get(addParameters(uri, challenge, image));
    Header password = http.createBasicAuthHeader();
    if (password != null) {
      request.setHeader(password);
    }
    HttpResponse response;
    try {
      response = execute(request, false);
    }
    catch (RemoteBlockedIOException e) {
      throw e;
    }
    catch (IOException e) {
      http.recordConnectionFailure(e, URIUtils.extractHost(registry));
      throw e;
    }
    try {
      int status = response.getStatusLine().getStatusCode();
      if (status != 200 || response.getEntity() == null) {
        throw new IOException("Cannot get a token from " + uri.getHost() + ", which answers with status " + status);
      }
      JsonNode json;
      try (InputStream in = response.getEntity().getContent()) {
        json = MAPPER.readTree(in.readNBytes(MAX_TOKEN_RESPONSE));
      }
      String token = json.path("token").asText(json.path("access_token").asText(""));
      if (token.isEmpty()) {
        throw new IOException("There is no token in the response of " + uri.getHost());
      }
      // a little earlier, for the time that requests take
      long lifetime = Math.max(0, json.path("expires_in").asLong(DEFAULT_LIFETIME) - 10);
      tokens.put(image, new Token(token, Instant.now().plusSeconds(lifetime)));
      return token;
    }
    finally {
      HttpClientUtils.closeQuietly(response);
    }
  }

  private static URI addParameters(final URI realm, final Map<String, String> challenge, final String image) {
    URIBuilder builder = new URIBuilder(realm);
    if (challenge.containsKey("service")) {
      builder.addParameter("service", challenge.get("service"));
    }
    builder.addParameter("scope", challenge.getOrDefault("scope", "repository:" + image + ":pull"));
    try {
      return builder.build();
    }
    catch (URISyntaxException e) {
      throw new IllegalArgumentException(e);
    }
  }

  static Optional<Map<String, String>> challenge(final HttpResponse response) {
    for (Header header : response.getHeaders(HttpHeaders.WWW_AUTHENTICATE)) {
      String value = header.getValue();
      if (value != null && value.regionMatches(true, 0, "Bearer ", 0, 7)) {
        Map<String, String> parameters = new HashMap<>();
        Matcher matcher = PARAMETER.matcher(value.substring(7));
        while (matcher.find()) {
          parameters.put(matcher.group(1).toLowerCase(),
              matcher.group(2) != null ? matcher.group(2) : matcher.group(3));
        }
        return Optional.of(parameters);
      }
    }
    return Optional.empty();
  }

  /** @return the address, unless it would lead from an encrypted connection to one that is not */
  URI resolve(final URI base, final String address) throws IOException {
    URI uri;
    try {
      uri = base.resolve(address);
    }
    catch (IllegalArgumentException e) {
      throw new IOException("The registry sent an address that is not valid", e);
    }
    if (uri.getHost() == null || !(isHttps(uri) || ("http".equalsIgnoreCase(uri.getScheme()) && !isHttps(registry)))) {
      throw new IOException("The registry sent an address that is not safe to use: " + uri.getHost());
    }
    return uri;
  }

  private static boolean isHttps(final URI uri) {
    return "https".equalsIgnoreCase(uri.getScheme());
  }

  boolean isRegistry(final URI uri) {
    return URIUtils.extractHost(registry).equals(URIUtils.extractHost(uri))
        && port(registry) == port(uri);
  }

  private static int port(final URI uri) {
    return uri.getPort() >= 0 ? uri.getPort() : isHttps(uri) ? 443 : 80;
  }
}
