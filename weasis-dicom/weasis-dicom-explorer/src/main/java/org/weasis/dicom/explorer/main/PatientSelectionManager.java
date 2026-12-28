/*
 * Copyright (c) 2025 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import java.util.Objects;
import java.util.Optional;
import org.weasis.core.api.media.data.MediaSeriesGroup;

/** The patient the explorer shows. */
public class PatientSelectionManager {

  private MediaSeriesGroup currentPatient;

  public void setCurrentPatient(MediaSeriesGroup patient) {
    this.currentPatient = patient;
  }

  public void clearCurrentPatient() {
    this.currentPatient = null;
  }

  /** The current patient, or empty if no patient is selected. */
  public Optional<MediaSeriesGroup> getCurrentPatient() {
    return Optional.ofNullable(currentPatient);
  }

  public boolean isCurrentPatient(MediaSeriesGroup patient) {
    return Objects.equals(currentPatient, patient);
  }
}
