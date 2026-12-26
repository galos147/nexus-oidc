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

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import javax.annotation.Nullable;

import org.sonatype.nexus.audit.AuditData;
import org.sonatype.nexus.audit.AuditorSupport;
import org.sonatype.nexus.audit.InitiatorProvider;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Records who did what about single sign-on, in the audit log of Nexus and, per account, for the user page. The
 * database copy that Nexus itself keeps of its audit log is a preview feature and normally switched off.
 */
@Component
@ConditionalOnOidcAvailable
class OidcAudit
    extends AuditorSupport
{
  static final String DOMAIN = "security.sso";

  private static final int MAXIMUM_DETAIL_LENGTH = 500;

  private final OidcEventStore store;

  private final InitiatorProvider initiatorProvider;

  @Autowired
  OidcAudit(final OidcEventStore store, final InitiatorProvider initiatorProvider) {
    this.store = requireNonNull(store);
    this.initiatorProvider = requireNonNull(initiatorProvider);
  }

  /** Something that concerns single sign-on as a whole. Never pass a secret or token. */
  void system(final String type, final Map<String, ?> attributes) {
    audit(type, SYSTEM_CONTEXT, attributes);
  }

  /** Something that concerns one account. Never pass a secret or token. */
  void user(final String type, final String userId, final Map<String, ?> attributes) {
    audit(type, userId, attributes);
    try {
      OidcEventData event = new OidcEventData();
      event.setUserId(userId);
      event.setOccurred(OffsetDateTime.now(ZoneOffset.UTC));
      event.setType(type);
      event.setInitiator(initiatorProvider.get());
      event.setDetail(describe(attributes));
      store.add(event);
    }
    catch (RuntimeException e) {
      // it is in the audit log; failing to show it on a page must not undo what has been done
      log.warn("Could not store event {} of {}", type, userId, e);
    }
  }

  List<OidcEventData> of(final String userId) {
    return store.browse(userId);
  }

  private void audit(final String type, final String context, final Map<String, ?> attributes) {
    if (isRecording()) {
      AuditData data = new AuditData();
      data.setDomain(DOMAIN);
      data.setType(type);
      data.setContext(context);
      attributes.forEach((name, value) -> data.getAttributes().put(name, String.valueOf(value)));
      record(data);
    }
  }

  @Nullable
  private static String describe(final Map<String, ?> attributes) {
    String detail = attributes.entrySet()
        .stream()
        .map(entry -> entry.getKey() + ": " + entry.getValue())
        .sorted()
        .collect(Collectors.joining("; "));
    return detail.isEmpty() ? null : detail.substring(0, Math.min(detail.length(), MAXIMUM_DETAIL_LENGTH));
  }
}
