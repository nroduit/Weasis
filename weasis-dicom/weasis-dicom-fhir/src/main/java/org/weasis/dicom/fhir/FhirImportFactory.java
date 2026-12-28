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

import java.util.Map;
import org.pf4j.Extension;
import org.weasis.dicom.explorer.TransferKind;
import org.weasis.dicom.explorer.imp.DicomImportFactory;
import org.weasis.dicom.explorer.imp.ImportDicom;
import org.weasis.plugin.SingletonExtension;

/** The FHIR page of the retrieve tool, offered once a FHIR server is set in the preferences. */
@Extension
@SingletonExtension
public class FhirImportFactory implements DicomImportFactory {

  @Override
  public ImportDicom createDicomImportPage(Map<String, Object> properties) {
    return new FhirImportView();
  }

  @Override
  public boolean isAvailable() {
    return !FhirNodes.usable().isEmpty();
  }

  @Override
  public TransferKind getKind() {
    return TransferKind.NETWORK;
  }
}
