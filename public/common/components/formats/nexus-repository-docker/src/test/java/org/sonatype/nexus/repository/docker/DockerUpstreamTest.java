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
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.sonatype.nexus.repository.httpclient.HttpClientFacet;
import org.sonatype.nexus.repository.httpclient.RemoteBlockedIOException;
import org.sonatype.nexus.validation.ssrf.AntiSsrfService;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.validation.ValidationException;
import org.apache.http.HttpResponse;
import org.apache.http.HttpVersion;
import org.apache.http.auth.AuthScope;
import org.apache.http.auth.UsernamePasswordCredentials;
import org.apache.http.client.CredentialsProvider;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.BasicCredentialsProvider;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.message.BasicHeader;
import org.apache.http.message.BasicHttpResponse;
import org.apache.http.util.EntityUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Talks to a registry, and to a second host where that keeps its content.
 */
class DockerUpstreamTest
{
  private final List<String> requests = new CopyOnWriteArrayList<>();

  private final HttpClientFacet http = mock(HttpClientFacet.class);

  private final AntiSsrfService antiSsrf = mock(AntiSsrfService.class);

  private final CloseableHttpClient client = HttpClients.createDefault();

  private HttpServer registry;

  private HttpServer storage;

  private DockerUpstream upstream;

  private int lifetime = 300;

  @BeforeEach
  void setUp() throws Exception {
    registry = start();
    storage = start();
    registry.createContext("/v2/", exchange -> {
      if ("Bearer good".equals(record("registry", exchange))) {
        if (exchange.getRequestURI().getPath().contains("/blobs/")) {
          exchange.getResponseHeaders().set("Location", address(storage) + "/content?signature=a%2Fb");
          reply(exchange, 307, "");
        }
        else {
          reply(exchange, 200, "manifest");
        }
      }
      else {
        exchange.getResponseHeaders()
            .set("WWW-Authenticate", "Bearer realm=\"" + address(registry) + "/token\",service=\"registry, inc\"");
        reply(exchange, 401, "");
      }
    });
    registry.createContext("/token", exchange -> {
      record("token", exchange);
      reply(exchange, 200, "{\"token\":\"good\",\"expires_in\":" + lifetime + "}");
    });
    storage.createContext("/", exchange -> {
      record("storage", exchange);
      reply(exchange, 200, "layer");
    });
    when(http.getHttpClient()).thenReturn(client);
    when(http.createBasicAuthHeader()).thenReturn(new BasicHeader("Authorization", "Basic secret"));
    upstream = new DockerUpstream(http, URI.create(address(registry) + "/"), antiSsrf);
  }

  @AfterEach
  void tearDown() throws Exception {
    registry.stop(0);
    storage.stop(0);
    client.close();
  }

  @Test
  void getsATokenAndUsesItAgain() throws Exception {
    assertThat(get("/v2/app/manifests/1")).isEqualTo("manifest");
    assertThat(get("/v2/app/manifests/2")).isEqualTo("manifest");

    assertThat(requests).containsExactly(
        "registry /v2/app/manifests/1 null",
        "token /token?service=registry%2C+inc&scope=repository%3Aapp%3Apull Basic secret",
        "registry /v2/app/manifests/1 Bearer good",
        "registry /v2/app/manifests/2 Bearer good");
  }

  @Test
  void doesNotUseExpiredTokens() throws Exception {
    lifetime = 5;
    get("/v2/app/manifests/1");
    get("/v2/app/manifests/2");

    assertThat(requests).filteredOn(request -> request.startsWith("token")).hasSize(2);
  }

  @Test
  void keepsTokenAndPasswordFromOtherHosts() throws Exception {
    assertThat(get("/v2/app/blobs/x")).isEqualTo("layer");

    assertThat(requests).last().isEqualTo("storage /content?signature=a%2Fb null");
  }

  @Test
  void keepsThePasswordFromOtherHostsIfTheRegistryAsksForItDirectly() throws Exception {
    CredentialsProvider credentials = new BasicCredentialsProvider();
    credentials.setCredentials(AuthScope.ANY, new UsernamePasswordCredentials("user", "secret"));
    try (CloseableHttpClient withPassword =
        HttpClients.custom().setDefaultCredentialsProvider(credentials).build()) {
      when(http.getHttpClient()).thenReturn(withPassword);
      registry.createContext("/v2/basic/", exchange -> {
        if (record("registry", exchange) == null) {
          exchange.getResponseHeaders().set("WWW-Authenticate", "Basic realm=\"registry\"");
          reply(exchange, 401, "");
        }
        else {
          exchange.getResponseHeaders().set("Location", address(storage) + "/content");
          reply(exchange, 307, "");
        }
      });

      assertThat(get("/v2/basic/blobs/x")).isEqualTo("layer");
    }
    assertThat(requests).anyMatch(request -> request.startsWith("registry /v2/basic/blobs/x Basic "));
    assertThat(requests).last().isEqualTo("storage /content null");
  }

  @Test
  void sendsRequestsToTheRegistryOnly() {
    assertThatThrownBy(() -> execute(address(storage) + "/v2/app/manifests/1")).isInstanceOf(IOException.class);
    assertThat(requests).isEmpty();
  }

  @Test
  void usesTheTokenOfTheConfiguration() throws Exception {
    when(http.getBearerToken()).thenReturn("good");
    get("/v2/app/manifests/1");

    assertThat(requests).containsExactly("registry /v2/app/manifests/1 Bearer good");
  }

  @Test
  void doesNotLeaveEncryptedConnections() {
    DockerUpstream secure = new DockerUpstream(http, URI.create("https://registry.example.com/"), antiSsrf);

    for (String address : new String[]{"http://registry.example.com/token", "ftp://registry.example.com/", "file:/x"}) {
      assertThatThrownBy(() -> secure.resolve(URI.create("https://registry.example.com/"), address))
          .isInstanceOf(IOException.class)
          .hasMessageContaining("not safe");
    }
  }

  @Test
  void doesNotFollowToForbiddenHosts() {
    doThrow(new ValidationException("private")).when(antiSsrf).validateHost(anyString());

    assertThatThrownBy(() -> get("/v2/app/manifests/1")).isInstanceOf(RemoteBlockedIOException.class);
    assertThat(requests).isEmpty();
  }

  @Test
  void readsChallenges() {
    HttpResponse response = new BasicHttpResponse(HttpVersion.HTTP_1_1, 401, "");
    assertThat(DockerUpstream.challenge(response)).isEmpty();
    response.addHeader("WWW-Authenticate", "Basic realm=\"x\"");
    assertThat(DockerUpstream.challenge(response)).isEmpty();
    response.addHeader("WWW-Authenticate", "bearer realm=\"https://a/b?c=d\", service=x,scope=\"a:b:pull,push\"");
    assertThat(DockerUpstream.challenge(response).orElseThrow())
        .containsOnly(entry("realm", "https://a/b?c=d"), entry("service", "x"), entry("scope", "a:b:pull,push"));
  }

  @Test
  void onlyDockerHubHasShortNames() {
    URI hub = URI.create("https://registry-1.docker.io/");
    assertThat(DockerProxyFacet.upstreamName(hub, "busybox")).isEqualTo("library/busybox");
    assertThat(DockerProxyFacet.upstreamName(hub, "grafana/loki")).isEqualTo("grafana/loki");
    assertThat(DockerProxyFacet.upstreamName(URI.create("https://quay.io/"), "busybox")).isEqualTo("busybox");
    assertThat(DockerProxyFacet.upstreamName(URI.create("https://evildocker.io/"), "busybox")).isEqualTo("busybox");
  }

  private HttpResponse execute(final String address) throws IOException {
    return upstream.execute(new HttpGet(address), "app");
  }

  private String get(final String path) throws IOException {
    HttpResponse response = execute(address(registry) + path);
    return EntityUtils.toString(response.getEntity());
  }

  private String record(final String server, final HttpExchange exchange) {
    String authorization = exchange.getRequestHeaders().getFirst("Authorization");
    requests.add(server + ' ' + exchange.getRequestURI() + ' ' + authorization);
    return authorization;
  }

  private static HttpServer start() throws IOException {
    HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.start();
    return server;
  }

  private static String address(final HttpServer server) {
    return "http://localhost:" + server.getAddress().getPort();
  }

  private static void reply(final HttpExchange exchange, final int status, final String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
    if (bytes.length > 0) {
      exchange.getResponseBody().write(bytes);
    }
    exchange.close();
  }
}
