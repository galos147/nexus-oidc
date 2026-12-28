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
package org.apache.shiro.nexus;

import java.util.Date;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.shiro.session.ExpiredSessionException;
import org.apache.shiro.session.Session;
import org.apache.shiro.session.StoppedSessionException;
import org.apache.shiro.session.mgt.SimpleSession;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that sessions of {@link NexusSessionFactory} do not expire falsely under concurrent use, as those of
 * Shiro 2.x did on ARM64. Shiro 3.0.0 fixed it.
 *
 * See NEXUS-54763 and https://github.com/apache/shiro/pull/2712
 */
class NexusSessionFactoryTest
{
  private final NexusSessionFactory factory = new NexusSessionFactory();

  /**
   * Sessions must not falsely expire despite continuous real touch() activity well within the configured timeout.
   */
  @Test
  void nexusSession_remainsValidWithContinuousActivity_REGRESSION() throws Exception {
    Session session = factory.createSession(null);
    session.setTimeout(300L);
    long start = System.currentTimeMillis();
    while (System.currentTimeMillis() - start < 1000) {
      session.touch();
      ((SimpleSession) session).validate();
      Thread.sleep(50);
    }
    assertFalse(
        ((SimpleSession) session).isExpired(),
        "Session must not be marked expired after continuous touch() activity (NEXUS-54763)");
  }

  /**
   * A new session has its timestamps and timeout.
   */
  @Test
  void nexusSession_isPopulatedAfterConstruction() throws Exception {
    Session session = factory.createSession(null);

    assertTrue(
        ((SimpleSession) session).getLastAccessTime() != null,
        "lastAccessTime must be populated immediately after construction (NEXUS-54763)");
    assertTrue(
        ((SimpleSession) session).getTimeout() > 0,
        "timeout must be populated immediately after construction (NEXUS-54763)");
    assertFalse(
        ((SimpleSession) session).isExpired(),
        "expired must default to false immediately after construction (NEXUS-54763)");
  }

  /**
   * Reproduces the actual ARM64 failure mode: one thread repeatedly calling touch() while
   * a second thread concurrently calls validate() on the SAME session instance, matching
   * how Shiro's storeByValue(false) session cache shares one object across request threads.
   * This is a genuine cross-thread test — not a reflection-based staleness simulation —
   * and is the test category flagged as missing in PR #17642 review (Prashant Shekhar).
   */
  @Test
  void nexusSession_survivesConcurrentTouchAndValidate() throws Exception {
    Session session = factory.createSession(null);
    session.setTimeout(2000L);

    AtomicBoolean stop = new AtomicBoolean(false);
    AtomicReference<Exception> failure = new AtomicReference<>();

    Thread toucher = new Thread(() -> {
      while (!stop.get() && failure.get() == null) {
        session.touch();
      }
    });

    Thread validator = new Thread(() -> {
      while (!stop.get() && failure.get() == null) {
        try {
          ((SimpleSession) session).validate();
        }
        catch (Exception e) {
          failure.set(e);
        }
      }
    });

    toucher.start();
    validator.start();
    Thread.sleep(1000);
    stop.set(true);
    toucher.join(2000);
    validator.join(2000);

    if (failure.get() != null) {
      throw failure.get();
    }
  }

  /**
   * stop() sets the timestamp once, and a stopped session throws StoppedSessionException on validate().
   */
  @Test
  void nexusSession_stopIsIdempotent() throws Exception {
    Session session = factory.createSession(null);

    session.stop();
    Date firstStopTimestamp = ((SimpleSession) session).getStopTimestamp();
    assertTrue(firstStopTimestamp != null, "getStopTimestamp() must be populated after stop() (NEXUS-54763)");

    // Second stop() call must not overwrite the first timestamp (idempotency contract)
    session.stop();
    assertTrue(
        firstStopTimestamp.equals(((SimpleSession) session).getStopTimestamp()),
        "A second stop() call must not change stopTimestamp — stop() must remain idempotent (NEXUS-54763)");

    assertThrows(
        StoppedSessionException.class,
        () -> ((SimpleSession) session).validate(),
        "A stopped session must throw StoppedSessionException on validate() (NEXUS-54763)");
  }

  /**
   * A session past its timeout throws ExpiredSessionException on validate(), and is expired and stopped afterwards.
   */
  @Test
  void nexusSession_expireSetsExpiredAndStopTimestamp() throws Exception {
    Session session = factory.createSession(null);
    session.setTimeout(50L);
    session.touch();
    Thread.sleep(100);

    assertThrows(
        ExpiredSessionException.class,
        () -> ((SimpleSession) session).validate(),
        "A session past its timeout must throw ExpiredSessionException on validate() (NEXUS-54763)");

    assertTrue(
        ((SimpleSession) session).isExpired(),
        "isExpired() must be true after expire() runs during validate() (NEXUS-54763)");
    assertTrue(
        ((SimpleSession) session).getStopTimestamp() != null,
        "getStopTimestamp() must be populated after expire() calls stop() internally (NEXUS-54763)");
  }
}
