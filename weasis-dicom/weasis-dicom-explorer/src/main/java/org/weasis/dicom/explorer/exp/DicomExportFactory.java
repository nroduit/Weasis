/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.exp;

import java.util.Hashtable;

public interface DicomExportFactory {

  /**
   * Key of the properties given to {@link #createDicomExportPage}: set to {@code Boolean.TRUE} by
   * the dialog that exports the annotations, which the site enables on its own.
   */
  String ANNOTATIONS_EXPORT = "annotations.export"; // NON-NLS

  ExportDicom createDicomExportPage(Hashtable<String, Object> properties);
}
