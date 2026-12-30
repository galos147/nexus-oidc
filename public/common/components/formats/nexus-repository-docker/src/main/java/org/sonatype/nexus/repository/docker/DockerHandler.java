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
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;

import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.docker.DockerUploads.Target;
import org.sonatype.nexus.repository.docker.DockerUploads.Upload;
import org.sonatype.nexus.repository.view.Context;
import org.sonatype.nexus.repository.view.Handler;
import org.sonatype.nexus.repository.view.Payload;
import org.sonatype.nexus.repository.view.Request;
import org.sonatype.nexus.repository.view.Response;
import org.sonatype.nexus.repository.view.Status;

import org.apache.shiro.SecurityUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.repository.docker.DockerException.Code.BLOB_UNKNOWN;
import static org.sonatype.nexus.repository.docker.DockerException.Code.DIGEST_INVALID;
import static org.sonatype.nexus.repository.docker.DockerException.Code.MANIFEST_INVALID;
import static org.sonatype.nexus.repository.docker.DockerException.Code.MANIFEST_UNKNOWN;
import static org.sonatype.nexus.repository.docker.DockerException.Code.NAME_UNKNOWN;
import static org.sonatype.nexus.repository.docker.DockerException.Code.SIZE_INVALID;
import static org.sonatype.nexus.repository.docker.DockerException.Code.UNSUPPORTED;
import static org.sonatype.nexus.repository.http.HttpMethods.DELETE;
import static org.sonatype.nexus.repository.http.HttpMethods.GET;
import static org.sonatype.nexus.repository.http.HttpMethods.HEAD;
import static org.sonatype.nexus.repository.http.HttpMethods.PATCH;
import static org.sonatype.nexus.repository.http.HttpMethods.POST;
import static org.sonatype.nexus.repository.http.HttpMethods.PUT;

/**
 * Answers the requests of the registry protocol for hosted repositories.
 */
@Component
class DockerHandler
    implements Handler
{
  private final DockerUploads uploads;

  @Autowired
  DockerHandler(final DockerUploads uploads) {
    this.uploads = requireNonNull(uploads);
  }

  @Override
  public Response handle(final Context context) throws Exception {
    DockerPath path = DockerPath.parse(context.getRequest().getPath());
    DockerContentFacet content = context.getRepository().facet(DockerContentFacet.class);
    return switch (path.kind()) {
      case CATALOG -> catalog(context, content);
      case TAGS -> tags(context, content, path);
      case MANIFEST -> manifest(context, content, path);
      case BLOB -> blob(context, content, path);
      case UPLOAD -> path.reference() == null ? startUpload(context, content, path) : upload(context, content, path);
    };
  }

  private static Response catalog(final Context context, final DockerContentFacet content) {
    requireRead(context);
    return list(context, "repositories", content.images(), Map.of());
  }

  private static Response tags(final Context context, final DockerContentFacet content, final DockerPath path) {
    requireRead(context);
    List<String> tags = content.tags(path.image());
    if (tags.isEmpty() && !content.hasImage(path.image())) {
      throw new DockerException(NAME_UNKNOWN, "There is no such image");
    }
    return list(context, "tags", tags, Map.of("name", path.image()));
  }

  /** Answers with a list, or with the part of it that the client asked for and a link to the next one. */
  static Response list(
      final Context context,
      final String key,
      final List<String> all,
      final Map<String, Object> more)
  {
    String last = context.getRequest().getParameters().get("last");
    String limit = context.getRequest().getParameters().get("n");
    List<String> rest = last == null ? all : all.stream().filter(item -> item.compareTo(last) > 0).toList();
    List<String> page = rest;
    if (limit != null && limit.matches("\\d{1,9}")) {
      page = rest.subList(0, Math.min(rest.size(), Integer.parseInt(limit)));
    }
    Map<String, Object> body = new LinkedHashMap<>(more);
    body.put(key, page);
    Response.Builder response =
        new Response.Builder().status(Status.success(200)).payload(DockerResponses.jsonPayload(body));
    if (!page.isEmpty() && page.size() < rest.size()) {
      response.header("Link", "<%s?n=%s&last=%s>; rel=\"next\"".formatted(
          DockerRequests.address(context, context.getRequest().getPath()), limit,
          URLEncoder.encode(page.get(page.size() - 1), StandardCharsets.UTF_8)));
    }
    return response.build();
  }

  private static Response manifest(
      final Context context,
      final DockerContentFacet content,
      final DockerPath path) throws IOException
  {
    switch (context.getRequest().getAction()) {
      case GET, HEAD: {
        FluentAsset asset = content.manifest(path.image(), path.reference())
            .orElseThrow(() -> new DockerException(MANIFEST_UNKNOWN, "There is no such manifest"));
        if (HEAD.equals(context.getRequest().getAction()) && DockerDigest.isDigest(path.reference())) {
          content.keepForPush(path.image(), path.reference());
        }
        return DockerResponses.ok(asset.download(), DockerContentFacet.digestOf(asset));
      }
      case PUT: {
        String contentType = context.getRequest().getHeaders().get("Content-Type");
        DockerDigest digest =
            content.putManifest(path.image(), path.reference(), contentType, readManifest(context.getRequest()));
        return created(context, DockerPath.manifest(path.image(), digest.toString()), digest);
      }
      case DELETE: {
        if (!content.deleteManifest(path.image(), path.reference())) {
          throw new DockerException(MANIFEST_UNKNOWN, "There is no such manifest");
        }
        return accepted().build();
      }
      default:
        throw unsupported();
    }
  }

  private static byte[] readManifest(final Request request) throws IOException {
    Payload payload = request.getPayload();
    if (payload == null) {
      throw new DockerException(MANIFEST_INVALID, "The manifest is missing");
    }
    try (InputStream in = payload.openInputStream()) {
      byte[] content = in.readNBytes(DockerManifest.MAX_SIZE + 1);
      if (content.length > DockerManifest.MAX_SIZE) {
        throw new DockerException(SIZE_INVALID, "The manifest is too large");
      }
      return content;
    }
  }

  private static Response blob(final Context context, final DockerContentFacet content, final DockerPath path) {
    switch (context.getRequest().getAction()) {
      case GET, HEAD: {
        FluentAsset asset = content.blob(path.image(), path.reference())
            .orElseThrow(() -> new DockerException(BLOB_UNKNOWN, "There is no such blob"));
        if (HEAD.equals(context.getRequest().getAction())) {
          content.keepForPush(path.image(), path.reference());
        }
        return DockerResponses.ok(asset.download(), path.reference());
      }
      case DELETE: {
        if (!content.deleteBlob(path.image(), path.reference())) {
          throw new DockerException(BLOB_UNKNOWN, "There is no such blob");
        }
        return accepted().build();
      }
      default:
        throw unsupported();
    }
  }

  private Response startUpload(
      final Context context,
      final DockerContentFacet content,
      final DockerPath path) throws IOException
  {
    Request request = context.getRequest();
    if (!POST.equals(request.getAction())) {
      throw unsupported();
    }
    String mount = request.getParameters().get("mount");
    if (mount != null) {
      DockerDigest digest = DockerDigest.parse(mount);
      Optional<String> from = otherImage(context, request.getParameters().get("from"));
      if (from.isPresent()
          && context.getRepository()
              .facet(DockerSecurityFacet.class)
              .mayRead(DockerPath.blob(from.get(), digest))
          && content.mountBlob(path.image(), digest.toString(), from.get())) {
        return created(context, DockerPath.blob(path.image(), digest), digest);
      }
    }
    String digest = request.getParameters().get("digest");
    DockerDigest expected = digest == null ? null : DockerDigest.parse(digest);
    Upload upload = uploads.start(target(context, path));
    if (expected == null) {
      return progress(context, path, upload, 202);
    }
    try {
      append(upload, request, null);
      return finish(context, content, path, upload, expected);
    }
    catch (IOException | RuntimeException e) {
      uploads.cancel(upload); // the client does not know this upload, so cannot continue it
      throw e;
    }
  }

  /** @return the image that a client named as the source of a blob, if it is one of this repository */
  private static Optional<String> otherImage(final Context context, @Nullable final String from) {
    if (from == null) {
      return Optional.empty();
    }
    // where the repository is part of the address, clients take it for a part of the image name
    String repository = DockerRequests.prefix(context).substring(DockerPath.ROOT.length());
    if (DockerRequests.prefix(context).startsWith(DockerPath.ROOT) && !from.startsWith(repository)) {
      return Optional.empty();
    }
    String image = DockerRequests.prefix(context).startsWith(DockerPath.ROOT)
        ? from.substring(repository.length())
        : from;
    return Optional.of(image).filter(DockerPath::isName);
  }

  private Response upload(
      final Context context,
      final DockerContentFacet content,
      final DockerPath path) throws IOException
  {
    Request request = context.getRequest();
    Upload upload = uploads.find(path.reference(), target(context, path));
    switch (request.getAction()) {
      case GET:
        return progress(context, path, upload, 204);
      case PATCH:
        append(upload, request, request.getHeaders().get("Content-Range"));
        return progress(context, path, upload, 202);
      case PUT: {
        String digest = request.getParameters().get("digest");
        if (digest == null) {
          throw new DockerException(DIGEST_INVALID, "The digest is missing");
        }
        DockerDigest expected = DockerDigest.parse(digest);
        append(upload, request, request.getHeaders().get("Content-Range"));
        return finish(context, content, path, upload, expected);
      }
      case DELETE:
        uploads.cancel(upload);
        return new Response.Builder().status(Status.success(204)).build();
      default:
        throw unsupported();
    }
  }

  private void append(final Upload upload, final Request request, @Nullable final String range) throws IOException {
    Payload payload = request.getPayload();
    try (InputStream in = payload == null ? InputStream.nullInputStream() : payload.openInputStream()) {
      uploads.append(upload, range, in);
    }
  }

  private Response finish(
      final Context context,
      final DockerContentFacet content,
      final DockerPath path,
      final Upload upload,
      final DockerDigest digest) throws IOException
  {
    uploads.finish(upload, in -> content.putBlob(path.image(), digest, in));
    return created(context, DockerPath.blob(path.image(), digest), digest);
  }

  private static Target target(final Context context, final DockerPath path) {
    return new Target(context.getRepository().getName(), path.image(),
        String.valueOf(SecurityUtils.getSubject().getPrincipal()));
  }

  private static Response progress(
      final Context context,
      final DockerPath path,
      final Upload upload,
      final int status)
  {
    return new Response.Builder()
        .status(Status.success(status))
        .header("Location",
            DockerRequests.address(context, DockerPath.ROOT + path.image() + "/blobs/uploads/" + upload.id()))
        .header("Range", "0-" + Math.max(0, upload.size() - 1))
        .header("Docker-Upload-UUID", upload.id())
        .build();
  }

  private static Response created(final Context context, final String path, final DockerDigest digest) {
    return new Response.Builder()
        .status(Status.success(201))
        .header("Location", DockerRequests.address(context, path))
        .header(DockerResponses.DIGEST_HEADER, digest.toString())
        .build();
  }

  private static Response.Builder accepted() {
    return new Response.Builder().status(Status.success(202));
  }

  private static void requireRead(final Context context) {
    if (!GET.equals(context.getRequest().getAction()) && !HEAD.equals(context.getRequest().getAction())) {
      throw unsupported();
    }
  }

  static DockerException unsupported() {
    return new DockerException(UNSUPPORTED, "The repository does not support this operation");
  }
}
