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

import java.time.Duration;
import java.util.Optional;
import java.util.function.LongSupplier;

import javax.annotation.Nullable;

import com.google.common.base.Ticker;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.nimbusds.oauth2.sdk.id.Identifier;
import com.nimbusds.oauth2.sdk.id.State;

/**
 * Pending logins by random handle. The browser only ever holds the handle; removing the entry on first use makes the
 * cookie single-use. In memory, so a login must finish on the node that started it.
 */
class PendingLoginStore
{
  static final Duration LIFETIME = Duration.ofMinutes(5);

  private static final int MAXIMUM_PENDING = 10_000;

  private final Cache<String, PendingLogin> pending;

  PendingLoginStore(final LongSupplier nanos) {
    this.pending = CacheBuilder.newBuilder()
        .expireAfterWrite(LIFETIME)
        .maximumSize(MAXIMUM_PENDING)
        .ticker(new Ticker()
        {
          @Override
          public long read() {
            return nanos.getAsLong();
          }
        })
        .build();
  }

  String add(final PendingLogin login) {
    Identifier handle = new State(32);
    pending.put(handle.getValue(), login);
    return handle.getValue();
  }

  Optional<PendingLogin> consume(@Nullable final String handle) {
    return handle == null ? Optional.empty() : Optional.ofNullable(pending.asMap().remove(handle));
  }
}
