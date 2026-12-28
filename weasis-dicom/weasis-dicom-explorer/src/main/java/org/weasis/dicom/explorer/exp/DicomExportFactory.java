/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.exp;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.pf4j.ExtensionPoint;
import org.weasis.dicom.explorer.TransferKind;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode;
import org.weasis.dicom.param.DicomProgress;

/**
 * Contributes an export page to the explorer side: to the {@code export} or the {@code send} tool.
 */
public interface DicomExportFactory extends ExtensionPoint {

  /**
   * Key of the page properties, with {@link Boolean#TRUE}: the page is asked by the export of the
   * annotations, which a site can enable without the send tool.
   */
  String ANNOTATIONS_EXPORT = "annotations.export"; // NON-NLS

  /** The setting that adds the export of the annotations to the File menu. */
  String ANNOTATIONS_FEATURE = "weasis.export.annotations"; // NON-NLS

  ExportDicom createDicomExportPage(Map<String, Object> properties);

  /** Whether the site enables the page; a tool with no available page gets no stripe button. */
  default boolean isAvailable() {
    return true;
  }

  /**
   * Stores files on a storage node without a page, as the page of this factory would.
   *
   * @param files the files, or the folders that hold them
   * @return what the node answered, empty when this factory does not send to such a node
   */
  default Optional<StoreResult> store(
      AbstractDicomNode node, List<String> files, DicomProgress progress) {
    return Optional.empty();
  }

  /** The destination of the page, which decides the tool that hosts it. */
  default TransferKind getKind() {
    return TransferKind.LOCAL;
  }
}
