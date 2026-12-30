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
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.sonatype.nexus.blobstore.api.Blob;
import org.sonatype.nexus.blobstore.api.BlobStore;
import org.sonatype.nexus.common.entity.Continuations;
import org.sonatype.nexus.common.hash.HashAlgorithm;
import org.sonatype.nexus.repository.Facet;
import org.sonatype.nexus.repository.config.Configuration;
import org.sonatype.nexus.repository.config.WritePolicy;
import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.content.facet.ContentFacetSupport;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.content.maintenance.ContentMaintenanceFacet;
import org.sonatype.nexus.repository.content.store.FormatStoreManager;
import org.sonatype.nexus.repository.types.ProxyType;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.ContentTypes;
import org.sonatype.nexus.repository.view.Payload;
import org.sonatype.nexus.repository.view.payloads.BytesPayload;
import org.sonatype.nexus.repository.view.payloads.TempBlob;
import org.sonatype.nexus.scheduling.CancelableHelper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import static org.sonatype.nexus.common.hash.HashAlgorithm.SHA1;
import static org.sonatype.nexus.common.hash.HashAlgorithm.SHA256;
import static org.sonatype.nexus.common.hash.HashAlgorithm.SHA512;
import static org.sonatype.nexus.repository.config.ConfigurationConstants.LATEST_POLICY;
import static org.sonatype.nexus.repository.config.ConfigurationConstants.STORAGE;
import static org.sonatype.nexus.repository.docker.DockerException.Code.DENIED;
import static org.sonatype.nexus.repository.docker.DockerException.Code.DIGEST_INVALID;
import static org.sonatype.nexus.repository.docker.DockerException.Code.MANIFEST_BLOB_UNKNOWN;

/**
 * Stores images. Each tag is a component, whose asset is a copy of the manifest. The manifest is stored once more under
 * its digest, as clients also ask for it that way and other tags may take over. Blobs are stored once for the whole
 * repository, but an image only gives access to those it refers to.
 */
@Component
@Qualifier(DockerFormat.NAME)
@Facet.Exposed
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class DockerContentFacet
    extends ContentFacetSupport
{
  static final String KIND_TAG = "tag";

  static final String KIND_MANIFEST = "manifest";

  static final String KIND_BLOB = "blob";

  static final String CONTENT_DIGEST = "content_digest";

  private static final String LATEST = "latest";

  private final FormatStoreManager stores;

  /** Shared by everything that makes content used, exclusive for removing what is unused. */
  private final ReadWriteLock usage = new ReentrantReadWriteLock();

  private DockerReferenceStore references;

  private boolean latestMayChange;

  private boolean proxy;

  @Autowired
  DockerContentFacet(@Qualifier(DockerFormat.NAME) final FormatStoreManager stores) {
    super(stores);
    this.stores = stores;
  }

  @Override
  protected void doConfigure(final Configuration configuration) throws Exception {
    super.doConfigure(configuration);
    proxy = ProxyType.NAME.equals(getRepository().getType().getValue());
    references = stores.formatStore(stores().contentStoreName, DockerReferenceDAO.class);
    latestMayChange = Boolean.TRUE.equals(configuration.attributes(STORAGE).get(LATEST_POLICY));
  }

  @Override
  protected void doDelete() throws Exception {
    if (contentRepositoryId() != null) {
      references.deleteRepository(contentRepositoryId());
    }
    super.doDelete();
  }

  static Collection<HashAlgorithm> hashing(final DockerDigest digest) {
    return SHA512.equals(digest.algorithm()) ? List.of(SHA1, SHA256, SHA512) : List.of(SHA1, SHA256);
  }

  /** @param reference tag or digest */
  Optional<FluentAsset> manifest(final String image, final String reference) {
    return assets().path(DockerPath.manifest(image, reference)).find().filter(Asset::hasBlob);
  }

  /**
   * In a proxy, a manifest does not suffice as a reference: nobody here has checked whether its author has access to
   * what it names, so the other registry has to confirm it.
   *
   * @return the blob, provided that this image has a reference to it
   */
  Optional<FluentAsset> blob(final String image, final String digest) {
    boolean linked = proxy
        ? references.isGivenOutUpstream(contentRepositoryId(), image, digest)
        : references.isLinked(contentRepositoryId(), image, digest);
    return linked ? storedBlob(digest) : Optional.empty();
  }

  /** Whether the content is here, be it for this image or for others. */
  boolean isStored(final String digest) {
    return storedBlob(digest).isPresent();
  }

  /** Remembers that the other registry gives out this blob for the image. */
  void confirmBlob(final String image, final String digest) {
    references.putUpstream(contentRepositoryId(), image, digest);
  }

  private Optional<FluentAsset> storedBlob(final String digest) {
    return assets().path(DockerPath.storedBlob(digest)).find().filter(Asset::hasBlob);
  }

  /** Keeps content that a client has asked about for its next push from being removed as unused in the meantime. */
  void keepForPush(final String image, final String digest) {
    references.putUpload(contentRepositoryId(), image, digest);
  }

  void putBlob(final String image, final DockerDigest digest, final InputStream content) {
    ensureWritable();
    saveBlob(image, digest, content);
  }

  private FluentAsset saveBlob(final String image, final DockerDigest digest, final InputStream content) {
    try (TempBlob blob = blobs().ingest(content, ContentTypes.APPLICATION_OCTET_STREAM, hashing(digest))) {
      digest.verify(blob.getHashes());
      usage.readLock().lock();
      try {
        if (proxy) {
          references.putUpstream(contentRepositoryId(), image, digest.toString());
        }
        else {
          references.putUpload(contentRepositoryId(), image, digest.toString());
        }
        return storedBlob(digest.toString()).orElseGet(
            () -> assets().path(DockerPath.storedBlob(digest.toString())).kind(KIND_BLOB).blob(blob).save());
      }
      finally {
        usage.readLock().unlock();
      }
    }
  }

  /** Keeps a blob of another registry. */
  Content storeBlob(final String image, final DockerDigest digest, final Content remote) throws IOException {
    try (InputStream in = remote.openInputStream()) {
      return saveBlob(image, digest, in).markAsCached(remote).download();
    }
  }

  /**
   * Keeps a manifest of another registry. That has checked that the image is complete; what the manifest refers to
   * follows when clients ask for it.
   *
   * @param reference tag or digest
   */
  Content storeManifest(final String image, final String reference, final byte[] content, final Content remote) {
    DockerManifest manifest = DockerManifest.parse(remote.getContentType(), content);
    DockerDigest digest = digest(reference, content);
    usage.readLock().lock();
    try {
      Set<String> digests = new HashSet<>(manifest.requiredContent());
      digests.addAll(manifest.foreignBlobs());
      references.putManifest(contentRepositoryId(), image, digest.toString(), digests);
      FluentAsset asset =
          saveManifest(image, digest.toString(), KIND_MANIFEST, digest, manifest, content).markAsCached(remote);
      if (!DockerDigest.isDigest(reference)) {
        asset = saveManifest(image, reference, KIND_TAG, digest, manifest, content).markAsCached(remote);
      }
      return asset.download();
    }
    finally {
      usage.readLock().unlock();
    }
  }

  /** @return digest of the manifest, which has to match the reference if that is a digest too */
  private static DockerDigest digest(final String reference, final byte[] content) {
    if (!DockerDigest.isDigest(reference)) {
      return DockerDigest.sha256(content);
    }
    DockerDigest digest = DockerDigest.parse(reference);
    if (!digest.equals(DockerDigest.of(digest.algorithm(), content))) {
      throw new DockerException(DIGEST_INVALID, "The manifest does not match its digest");
    }
    return digest;
  }

  /** Gives an image access to a blob of another one. The caller has checked that the user may read that. */
  boolean mountBlob(final String image, final String digest, final String fromImage) {
    ensureWritable();
    usage.readLock().lock();
    try {
      if (blob(fromImage, digest).isEmpty()) {
        return false;
      }
      references.putUpload(contentRepositoryId(), image, digest);
      return true;
    }
    finally {
      usage.readLock().unlock();
    }
  }

  /** @param reference tag or digest */
  DockerDigest putManifest(
      final String image,
      final String reference,
      final String contentType,
      final byte[] content)
  {
    ensureWritable();
    DockerManifest manifest = DockerManifest.parse(contentType, content);
    boolean tagged = !DockerDigest.isDigest(reference);
    DockerDigest digest = digest(reference, content);

    usage.readLock().lock();
    try {
      ensureComplete(image, manifest);
      if (tagged) {
        Optional<FluentAsset> current = manifest(image, reference);
        if (current.isPresent()) {
          if (writePolicy(current.get()) != WritePolicy.ALLOW && digest.toString().equals(digestOf(current.get()))) {
            return digest; // the same once more, which changes nothing
          }
          checkAttachAllowed(current.get());
        }
      }
      references.putManifest(contentRepositoryId(), image, digest.toString(), references(image, manifest));
      saveManifest(image, digest.toString(), KIND_MANIFEST, digest, manifest, content);
      if (tagged) {
        saveManifest(image, reference, KIND_TAG, digest, manifest, content);
      }
      return digest;
    }
    finally {
      usage.readLock().unlock();
    }
  }

  /**
   * Foreign layers only count if the image has them already. Nobody checked that they exist, so counting all of them
   * would give access to any layer of another image by naming it here.
   */
  private Set<String> references(final String image, final DockerManifest manifest) {
    Set<String> digests = new HashSet<>(manifest.requiredContent());
    manifest.foreignBlobs().stream().filter(digest -> blob(image, digest).isPresent()).forEach(digests::add);
    return digests;
  }

  private void ensureComplete(final String image, final DockerManifest manifest) {
    for (String blob : manifest.blobs()) {
      if (blob(image, blob).isEmpty()) {
        throw new DockerException(MANIFEST_BLOB_UNKNOWN, "The manifest refers to the unknown blob " + blob);
      }
    }
    for (String child : manifest.manifests()) {
      if (manifest(image, child).isEmpty()) {
        throw new DockerException(MANIFEST_BLOB_UNKNOWN, "The index refers to the unknown manifest " + child);
      }
    }
  }

  private FluentAsset saveManifest(
      final String image,
      final String reference,
      final String kind,
      final DockerDigest digest,
      final DockerManifest manifest,
      final byte[] content)
  {
    return saveManifest(image, reference, kind, digest, new BytesPayload(content, manifest.mediaType()));
  }

  private FluentAsset saveManifest(
      final String image,
      final String reference,
      final String kind,
      final DockerDigest digest,
      final Payload content)
  {
    try (TempBlob blob = blobs().ingest(content, hashing(digest))) {
      var asset = assets().path(DockerPath.manifest(image, reference)).kind(kind).blob(blob);
      if (KIND_TAG.equals(kind)) {
        asset.component(components().name(image).version(reference).getOrCreate());
      }
      return asset.attributes(DockerFormat.NAME, Map.of(CONTENT_DIGEST, digest.toString())).save();
    }
  }

  /** @return whether the image had this blob */
  boolean deleteBlob(final String image, final String digest) {
    ensureWritable();
    return exclusively(() -> {
      if (blob(image, digest).isEmpty()) {
        return false;
      }
      if (references.isUsedByManifest(contentRepositoryId(), image, digest)) {
        throw new DockerException(DENIED, "The blob is in use by an image");
      }
      // other images may have it too, so its content is left to the clean-up
      return references.deleteUpload(contentRepositoryId(), image, digest);
    });
  }

  /**
   * Deletes a tag, or a manifest together with all of its tags.
   *
   * @param reference tag or digest
   * @return whether it existed
   */
  boolean deleteManifest(final String image, final String reference) {
    ensureWritable();
    return exclusively(() -> {
      Optional<FluentAsset> asset = manifest(image, reference);
      if (asset.isEmpty()) {
        return false;
      }
      if (DockerDigest.isDigest(reference)) {
        if (references.isUsedByManifest(contentRepositoryId(), image, reference)) {
          throw new DockerException(DENIED, "The manifest belongs to an index; delete that first");
        }
        for (String tag : tags(image)) {
          manifest(image, tag).filter(tagged -> reference.equals(digestOf(tagged))).ifPresent(this::delete);
        }
      }
      delete(asset.get());
      return true;
    });
  }

  private void delete(final FluentAsset asset) {
    repository().facet(ContentMaintenanceFacet.class).deleteAsset(asset);
  }

  /**
   * Runs an operation that takes content out of use. Meanwhile nothing can be put to use, such as the same manifest
   * by a push, which would then lack its references.
   */
  <T> T exclusively(final Supplier<T> operation) {
    usage.writeLock().lock();
    try {
      return operation.get();
    }
    finally {
      usage.writeLock().unlock();
    }
  }

  /** To be called for every manifest that is deleted, by whatever means. */
  void manifestDeleted(final String image, final String digest) {
    references.deleteManifest(contentRepositoryId(), image, digest);
  }

  void blobDeleted(final String digest) {
    references.deleteContent(contentRepositoryId(), digest);
  }

  boolean isBlobUsed(final String digest) {
    return references.isUsed(contentRepositoryId(), digest);
  }

  List<String> tags(final String image) {
    return components().versions("", image)
        .stream()
        .filter(tag -> manifest(image, tag).isPresent())
        .sorted()
        .toList();
  }

  boolean hasImage(final String image) {
    return components().existsByName("", image);
  }

  List<String> images() {
    return components().names("").stream().sorted().toList();
  }

  /**
   * Removes what no image uses any more.
   *
   * @param before only what is older, as a push sends the parts of an image before the image itself
   * @param untagged whether to remove manifests too that neither a tag nor an index refers to
   * @return how many blobs and manifests were removed
   */
  int deleteUnused(final OffsetDateTime before, final boolean untagged) {
    exclusively(() -> references.deleteUploadsBefore(contentRepositoryId(), before)
        + references.deleteOrphans(contentRepositoryId()));
    int deleted = 0;
    if (untagged) {
      // a tag that is added from now on also makes its manifest new
      Set<String> tagged = new HashSet<>();
      for (FluentAsset tag : Continuations.iterableOf(assets().byKind(KIND_TAG)::browse)) {
        tagged.add(DockerPath.manifest(DockerPath.parse(tag.path()).image(), digestOf(tag)));
      }
      int more;
      do { // once more after indexes, as these keep other manifests
        more = deleteUnused(KIND_MANIFEST, before, path -> tagged.contains(path) || isManifestUsed(path));
        deleted += more;
      }
      while (more > 0);
    }
    return deleted + deleteUnused(KIND_BLOB, before, path -> isBlobUsed(DockerPath.digestOfStoredBlob(path)));
  }

  private int deleteUnused(final String kind, final OffsetDateTime before, final Predicate<String> used) {
    int deleted = 0;
    for (FluentAsset listed : Continuations.iterableOf(assets().byKind(kind)::browse)) {
      CancelableHelper.checkCancellation();
      if (!listed.lastUpdated().isBefore(before)) {
        continue;
      }
      // locks one at a time, so that pushes can go on, and thus looks again
      deleted += exclusively(() -> {
        Optional<FluentAsset> asset = assets().path(listed.path())
            .find()
            .filter(found -> found.lastUpdated().isBefore(before))
            .filter(found -> !used.test(found.path()));
        asset.ifPresent(this::delete);
        return asset.isPresent() ? 1 : 0;
      });
    }
    return deleted;
  }

  private boolean isManifestUsed(final String path) {
    DockerPath manifest = DockerPath.parse(path);
    return references.isLinked(contentRepositoryId(), manifest.image(), manifest.reference());
  }

  /**
   * Brings back an asset whose content is still in the blob store. Foreign layers stay unreachable, see
   * {@link #references}.
   */
  void restore(final String path, final Payload content) throws IOException {
    if (DockerPath.isStoredBlob(path)) {
      DockerDigest digest = DockerDigest.parse(DockerPath.digestOfStoredBlob(path));
      try (TempBlob blob = blobs().ingest(content, hashing(digest))) {
        digest.verify(blob.getHashes());
        assets().path(path).kind(KIND_BLOB).blob(blob).save();
      }
      return;
    }
    DockerPath target = DockerPath.parse(path);
    byte[] bytes;
    try (InputStream in = content.openInputStream()) {
      bytes = in.readNBytes(DockerManifest.MAX_SIZE);
    }
    DockerManifest manifest = DockerManifest.parse(content.getContentType(), bytes);
    DockerDigest digest = digest(target.reference(), bytes);
    boolean tag = !DockerDigest.isDigest(target.reference());
    usage.readLock().lock();
    try {
      if (!tag) {
        references.putManifest(
            contentRepositoryId(), target.image(), digest.toString(), manifest.requiredContent());
      }
      saveManifest(target.image(), target.reference(), tag ? KIND_TAG : KIND_MANIFEST, digest, content);
    }
    finally {
      usage.readLock().unlock();
    }
  }

  static String digestOf(final Asset manifest) {
    return manifest.attributes(DockerFormat.NAME).get(CONTENT_DIGEST, String.class);
  }

  private void ensureWritable() {
    if (getConfiguredWritePolicy() == WritePolicy.DENY) {
      throw new DockerException(DENIED, "The repository is read-only");
    }
  }

  /** What is named by its digest never changes, so that the policy only matters for tags. */
  @Override
  protected WritePolicy writePolicy(final Asset asset) {
    WritePolicy configured = getConfiguredWritePolicy();
    if (configured != WritePolicy.ALLOW_ONCE) {
      return configured;
    }
    boolean latest = latestMayChange
        && asset.component().filter(component -> LATEST.equals(component.version())).isPresent();
    return latest || !KIND_TAG.equals(asset.kind()) ? WritePolicy.ALLOW : configured;
  }

  /** Media types have been checked while reading the manifest, and guessing them from the content gives others. */
  @Override
  protected String determineContentType(final Asset asset, final Blob blob, final boolean strictValidation) {
    return blob.getHeaders().get(BlobStore.CONTENT_TYPE_HEADER);
  }
}
