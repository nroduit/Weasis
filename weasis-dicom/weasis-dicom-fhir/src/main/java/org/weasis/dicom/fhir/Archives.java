/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.fhir;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.weasis.dicom.explorer.DicomWebOrigin;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode.Type;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode.UsageType;
import org.weasis.dicom.explorer.pref.node.DicomWebNode;

/**
 * Where the images of a study are read: always a DICOMweb node of the configuration. The address an
 * {@code Endpoint} gives only selects one of them; an address under no configured node is never
 * called, so neither a request nor a token of the user goes to a host a FHIR resource names.
 */
final class Archives {

  private final Supplier<? extends Collection<? extends AbstractDicomNode>> nodes;

  Archives(Supplier<? extends Collection<? extends AbstractDicomNode>> nodes) {
    this.nodes = nodes;
  }

  /** The DICOMweb nodes the user sees. */
  static Archives configured() {
    return new Archives(() -> AbstractDicomNode.loadDicomNodes(Type.WEB, UsageType.BOTH));
  }

  /** No archive at all, for tests. */
  static Archives none() {
    return new Archives(List::of);
  }

  /**
   * The origin of an endpoint address: the address itself when it is the URL of a configured node
   * or a path below it, with the authentication method of that node.
   */
  Optional<DicomWebOrigin> ofAddress(String address) {
    if (!Urls.isHttp(address)) {
      return Optional.empty();
    }
    DicomWebOrigin asked = new DicomWebOrigin(address, null, null);
    return asked
        .match(nodes.get())
        .map(node -> new DicomWebOrigin(asked.baseUrl(), node.getAuthMethodUid(), node.getId()));
  }

  /** The origin of the configured node of that id. */
  Optional<DicomWebOrigin> ofNode(String id) {
    if (id == null) {
      return Optional.empty();
    }
    for (AbstractDicomNode node : nodes.get()) {
      if (node instanceof DicomWebNode web && web.getUrl() != null && id.equals(web.getId())) {
        return Optional.of(
            new DicomWebOrigin(web.getUrl().toString(), web.getAuthMethodUid(), web.getId()));
      }
    }
    return Optional.empty();
  }
}
