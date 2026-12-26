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
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PendingLoginStoreTest
{
  private final AtomicLong nanos = new AtomicLong();

  private final PendingLoginStore store = new PendingLoginStore(nanos::get);

  @Test
  void returnsAPendingLoginExactlyOnce() {
    PendingLogin login = PendingLogin.create(null, "#browse");
    String handle = store.add(login);

    assertThat(store.consume(handle)).contains(login);
    assertThat(store.consume(handle)).isEmpty();
  }

  @Test
  void forgetsAPendingLoginAfterItsLifetime() {
    String handle = store.add(PendingLogin.create(null, ""));

    nanos.addAndGet(PendingLoginStore.LIFETIME.plus(Duration.ofSeconds(1)).toNanos());

    assertThat(store.consume(handle)).isEmpty();
  }

  @Test
  void rejectsMissingAndUnknownHandles() {
    assertThat(store.consume(null)).isEmpty();
    assertThat(store.consume("unknown")).isEmpty();
  }

  @Test
  void usesFreshUnpredictableValuesForEveryLogin() {
    PendingLogin a = PendingLogin.create(null, "");
    PendingLogin b = PendingLogin.create(null, "");

    assertThat(a.state()).isNotEqualTo(b.state());
    assertThat(a.nonce()).isNotEqualTo(b.nonce());
    assertThat(a.verifier().getValue()).isNotEqualTo(b.verifier().getValue());
    assertThat(store.add(a)).hasSizeGreaterThanOrEqualTo(43).isNotEqualTo(a.state().getValue());
  }

  @Test
  void neverPrintsItsSecrets() {
    PendingLogin login = PendingLogin.create(null, "");

    assertThat(login.toString())
        .doesNotContain(login.state().getValue(), login.nonce().getValue(), login.verifier().getValue());
  }
}
