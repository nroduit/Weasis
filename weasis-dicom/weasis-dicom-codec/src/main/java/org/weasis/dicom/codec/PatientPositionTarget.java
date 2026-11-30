/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec;

/**
 * A viewer that can show a point of the patient: asked by another viewer (the waveform viewer for
 * an electrode) to bring a position of the patient coordinate system into view, a viewer of volumes
 * moves its crosshair there.
 */
public interface PatientPositionTarget {

  /**
   * Shows a position given in the DICOM patient coordinate system (LPS, millimeters).
   *
   * @param patientPseudoUID the patient the position belongs to, or null when unknown; a viewer
   *     showing another patient ignores the request
   * @return true when the viewer shows this patient and the position lies in what it displays
   */
  boolean showPatientPosition(String patientPseudoUID, double x, double y, double z);
}
