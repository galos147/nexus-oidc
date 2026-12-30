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

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.sonatype.nexus.repository.Facet;
import org.sonatype.nexus.repository.cache.CacheController;
import org.sonatype.nexus.repository.cache.CacheInfo;
import org.sonatype.nexus.repository.config.Configuration;
import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.content.facet.ContentProxyFacetSupport;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.docker.DockerPath.Kind;
import org.sonatype.nexus.repository.httpclient.HttpClientFacet;
import org.sonatype.nexus.repository.proxy.ProxyServiceException;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.Context;
import org.sonatype.nexus.repository.view.Payload;
import org.sonatype.nexus.repository.view.payloads.HeaderOnlyPayload;
import org.sonatype.nexus.validation.ssrf.AntiSsrfService;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.util.concurrent.UncheckedExecutionException;
import org.apache.http.Header;
import org.apache.http.HttpHeaders;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpHead;
import org.apache.http.client.methods.HttpRequestBase;
import org.apache.http.client.utils.HttpClientUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Gets images from another registry and keeps them. Tags are checked again after a while, but what is named by its
 * digest never changes.
 */
@Component
@Facet.Exposed
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class DockerProxyFacet
    extends ContentProxyFacetSupport
{
  private static final String ACCEPTED = String.join(", ", DockerManifest.OCI_INDEX, DockerManifest.OCI_MANIFEST,
      DockerManifest.DOCKER_LIST, DockerManifest.DOCKER_MANIFEST);

  private static final Pattern NEXT = Pattern.compile("<([^>]*)>\\s*;\\s*rel=\"?next\"?");

  private static final int MAX_PAGES = 1000;

  /** Limits for all pages of a list of tags together, as another registry may send whatever it wants. */
  private static final int MAX_LIST = 16 * 1024 * 1024;

  private static final int MAX_TAGS = 200_000;

  private static final Duration MAX_LIST_TIME = Duration.ofSeconds(30);

  private static final CacheController FOREVER = new CacheController(-1, null);

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final AntiSsrfService antiSsrf;

  /** For a short time only, as clients ask for one page after the other. */
  private final Cache<String, List<String>> tagLists =
      CacheBuilder.newBuilder()
          .concurrencyLevel(1)
          .maximumWeight(2L * MAX_TAGS)
          .weigher((String image, List<String> tags) -> tags.size() + 1)
          .expireAfterWrite(Duration.ofMinutes(1))
          .build();

  private DockerUpstream upstream;

  @Autowired
  DockerProxyFacet(final AntiSsrfService antiSsrf) {
    this.antiSsrf = requireNonNull(antiSsrf);
  }

  @Override
  protected void doConfigure(final Configuration configuration) throws Exception {
    super.doConfigure(configuration);
    upstream = new DockerUpstream(facet(HttpClientFacet.class), getRemoteUrl(), antiSsrf);
    tagLists.invalidateAll();
  }

  /** On Docker Hub, {@code busybox} is short for {@code library/busybox}; the docker client alone knows that. */
  static String upstreamName(final URI registry, final String image) {
    String host = String.valueOf(registry.getHost()).toLowerCase();
    boolean hub = host.equals("docker.io") || host.endsWith(".docker.io");
    return hub && image.indexOf('/') < 0 ? "library/" + image : image;
  }

  private String upstreamName(final String image) {
    return upstreamName(getRemoteUrl(), image);
  }

  private static DockerPath path(final Context context) {
    return DockerPath.parse(context.getRequest().getPath());
  }

  @Override
  protected String getUrl(@Nonnull final Context context) {
    DockerPath path = path(context);
    return url(path.image(), (path.kind() == Kind.BLOB ? "blobs/" : "manifests/") + path.reference());
  }

  private String url(final String image, final String rest) {
    return "v2/" + upstreamName(image) + '/' + rest;
  }

  @Nonnull
  @Override
  protected CacheController getCacheController(@Nonnull final Context context) {
    return DockerDigest.isDigest(path(context).reference())
        ? FOREVER
        : cacheControllerHolder.getMetadataCacheController();
  }

  @Nullable
  @Override
  protected Content getCachedContent(final Context context) {
    DockerPath path = path(context);
    Optional<FluentAsset> asset = path.kind() == Kind.BLOB
        ? content().blob(path.image(), path.reference())
        : content().manifest(path.image(), path.reference());
    return asset.map(FluentAsset::download).orElse(null);
  }

  @Override
  protected Content store(final Context context, final Content remote) throws IOException {
    DockerPath path = path(context);
    try {
      if (path.kind() == Kind.BLOB) {
        return content().storeBlob(path.image(), DockerDigest.parse(path.reference()), remote);
      }
      byte[] manifest = readManifest(remote);
      verifyAnnounced(context.getAttribute(HTTP_RESPONSE, HttpResponse.class), manifest);
      return content().storeManifest(path.image(), path.reference(), manifest, remote);
    }
    catch (DockerException e) {
      // the fault is not the client's; what was cached before is still good
      throw new IOException("The registry sent something that cannot be used. " + e.getMessage(), e);
    }
  }

  private static byte[] readManifest(final Payload payload) throws IOException {
    try (InputStream in = payload.openInputStream()) {
      byte[] manifest = in.readNBytes(DockerManifest.MAX_SIZE + 1);
      if (manifest.length > DockerManifest.MAX_SIZE) {
        throw new IOException("The registry sent a manifest that is too large");
      }
      return manifest;
    }
  }

  /** A tag does not tell which content to expect, but the registry usually does. */
  private static void verifyAnnounced(@Nullable final HttpResponse response, final byte[] manifest) {
    String announced = response == null ? null : digest(response);
    if (announced != null) {
      DockerDigest expected = DockerDigest.parse(announced);
      if (!expected.equals(DockerDigest.of(expected.algorithm(), manifest))) {
        throw new DockerException(DockerException.Code.DIGEST_INVALID, "The manifest does not match its digest");
      }
    }
  }

  @Nullable
  private static String digest(final HttpResponse response) {
    Header header = response.getFirstHeader(DockerResponses.DIGEST_HEADER);
    return header == null ? null : header.getValue();
  }

  /**
   * Asks with HEAD whether a tag has changed, as Docker Hub limits the number of manifests that are downloaded.
   */
  @Nullable
  @Override
  protected Content fetch(final Context context, @Nullable final Content stale) throws IOException {
    Asset known = stale == null ? null : stale.getAttributes().get(Asset.class);
    if (known != null) {
      HttpHead request = new HttpHead(getRemoteUrl().resolve(getUrl(context)));
      request.setHeader(HttpHeaders.ACCEPT, ACCEPTED);
      HttpResponse response = upstream.execute(request, upstreamName(path(context).image()));
      HttpClientUtils.closeQuietly(response);
      mayThrowProxyServiceException(response);
      if (response.getStatusLine().getStatusCode() == 200
          && DockerContentFacet.digestOf(known).equals(digest(response))) {
        indicateVerified(context, stale, getCacheController(context).current());
        return null;
      }
    }
    return super.fetch(context, stale);
  }

  /** Always with GET, because the answer to HEAD for a manifest is worth keeping as well. */
  @Override
  protected HttpRequestBase buildFetchHttpRequest(final URI uri, final Context context) {
    HttpGet request = new HttpGet(uri);
    if (path(context).kind() == Kind.MANIFEST) {
      request.setHeader(HttpHeaders.ACCEPT, ACCEPTED);
    }
    return request;
  }

  @Override
  protected boolean shouldSkipStoreForHead() {
    return false;
  }

  @Override
  protected HttpResponse execute(final Context context, final HttpClient client, final HttpRequestBase request)
      throws IOException
  {
    return upstream.execute(request, upstreamName(path(context).image()));
  }

  /** The general rule also looks at the date, but a tag may well be set back to an older image. */
  @Override
  protected boolean isNotModified(final HttpResponse response, @Nullable final Content stale) {
    return response.getStatusLine().getStatusCode() == 304;
  }

  /** Otherwise "not now" and "not for you" would be taken for "not there", and remembered. */
  @Override
  protected void mayThrowProxyServiceException(final HttpResponse response) {
    int status = response.getStatusLine().getStatusCode();
    if (status == 403 || status == 429) {
      throw new ProxyServiceException(response);
    }
    super.mayThrowProxyServiceException(response);
  }

  /** The protocol does not know responses that offer several addresses, which could be anywhere. */
  @Nullable
  @Override
  protected Content handle300MultipleChoicesError(
      final Context context,
      final Content stale,
      final URI uri,
      final HttpResponse response)
  {
    return null;
  }

  /** Answers HEAD for a blob that is not cached, without downloading it. */
  Optional<Content> describeBlob(final Context context) throws IOException {
    DockerPath path = path(context);
    Content cached = getCachedContent(context);
    if (cached != null) {
      return Optional.of(cached);
    }
    HttpHead request = new HttpHead(getRemoteUrl().resolve(getUrl(context)));
    HttpResponse response = upstream.execute(request, upstreamName(path.image()));
    try {
      mayThrowProxyServiceException(response);
      if (response.getStatusLine().getStatusCode() != 200) {
        return Optional.empty();
      }
      if (content().isStored(path.reference())) {
        content().confirmBlob(path.image(), path.reference());
      }
      return Optional.of(new Content(new HeaderOnlyPayload(response)));
    }
    finally {
      HttpClientUtils.closeQuietly(response);
    }
  }

  /** Gets a blob. If another image has it already, it is enough to ask whether this one has it too. */
  @Nullable
  Content getBlob(final Context context) throws IOException {
    DockerPath path = path(context);
    if (content().isStored(path.reference()) && describeBlob(context).isEmpty()) {
      return null;
    }
    return get(context);
  }

  /** @return all tags that the registry has, or those in the cache if it cannot be asked */
  List<String> tags(final String image) {
    try {
      // whoever asks for the same list meanwhile waits for it
      return tagLists.get(image, () -> fetchTags(image));
    }
    catch (ExecutionException | UncheckedExecutionException e) {
      if (!(e.getCause() instanceof IOException) && !(e.getCause() instanceof ProxyServiceException)) {
        throw new IllegalStateException(e.getCause());
      }
      log.debug("Cannot get the tags of {} for {}", image, getRepository().getName(), e.getCause());
      return content().tags(image);
    }
  }

  private List<String> fetchTags(final String image) throws IOException {
    TreeSet<String> tags = new TreeSet<>();
    URI uri = getRemoteUrl().resolve(url(image, "tags/list?n=1000"));
    int bytesLeft = MAX_LIST;
    long end = System.nanoTime() + MAX_LIST_TIME.toNanos();
    int page = 0;
    for (; uri != null && page < MAX_PAGES && tags.size() < MAX_TAGS && System.nanoTime() - end < 0; page++) {
      HttpResponse response = upstream.execute(new HttpGet(uri), upstreamName(image));
      try {
        mayThrowProxyServiceException(response);
        if (response.getStatusLine().getStatusCode() != 200 || response.getEntity() == null) {
          uri = null;
          break;
        }
        byte[] list;
        try (InputStream in = response.getEntity().getContent()) {
          list = read(in, bytesLeft, end);
          if (list == null && response instanceof Closeable connection) {
            connection.close(); // otherwise closing the stream would read the rest
          }
        }
        if (list == null) {
          break;
        }
        bytesLeft -= list.length;
        MAPPER.readTree(list).path("tags").forEach(tag -> {
          if (tags.size() < MAX_TAGS && DockerPath.isTag(tag.asText())) {
            tags.add(tag.asText());
          }
        });
        uri = next(uri, response);
      }
      finally {
        HttpClientUtils.closeQuietly(response);
      }
    }
    if (uri != null) {
      log.warn("The list of tags of {} in {} is incomplete, because it is too long", image, getRepository().getName());
    }
    return List.copyOf(tags);
  }

  /** @return everything, or null if it is too much or takes too long */
  @Nullable
  private static byte[] read(final InputStream in, final int limit, final long end) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buffer = new byte[8192];
    for (int length = in.read(buffer); length >= 0; length = in.read(buffer)) {
      if (out.size() + length > limit || System.nanoTime() - end >= 0) {
        return null;
      }
      out.write(buffer, 0, length);
    }
    return out.toByteArray();
  }

  @Nullable
  private URI next(final URI current, final HttpResponse response) {
    Header link = response.getFirstHeader("Link");
    Matcher matcher = link == null ? null : NEXT.matcher(link.getValue());
    if (matcher == null || !matcher.find()) {
      return null;
    }
    URI next = current.resolve(matcher.group(1));
    return upstream.isRegistry(next) && !next.equals(current) ? next : null;
  }

  private DockerContentFacet content() {
    return facet(DockerContentFacet.class);
  }
}
