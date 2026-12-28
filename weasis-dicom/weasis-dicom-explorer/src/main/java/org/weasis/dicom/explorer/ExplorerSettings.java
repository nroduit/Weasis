/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer;

import org.weasis.core.api.setting.Setting;
import org.weasis.core.api.setting.SettingType;

/** The typed settings of the DICOM explorer, declared in the catalog by the plugin. */
public final class ExplorerSettings {

  /** Which patients get a viewer when data is loaded, and whether they are shown together. */
  public enum PatientOpening {
    /** The first patients of a load open, the others are only listed. */
    AUTO(3),
    /** Every patient of a load opens in its own viewer. */
    ALL(Integer.MAX_VALUE),
    /** The viewers show one patient: opening another one closes the viewers of the first. */
    ONE(1);

    private final int maxPerLoad;

    PatientOpening(int maxPerLoad) {
      this.maxPerLoad = maxPerLoad;
    }

    /** The number of patients one load opens by itself. */
    public int maxPerLoad() {
      return maxPerLoad;
    }
  }

  public static final Setting<PatientOpening> PATIENT_OPENING =
      Setting.builder(
              SettingType.of(PatientOpening.class),
              "weasis-dicom-explorer", // NON-NLS
              "weasis.dicom.explorer.patients.open", // NON-NLS
              PatientOpening.AUTO)
          .since("5.0") // NON-NLS
          .description(
              "Patients opened by a load: AUTO opens the first three and lists the others, ALL "
                  + "opens every patient, ONE never shows two patients at the same time (opening a "
                  + "patient closes the viewers of the other one)")
          .declare();

  /** Whether the tiles of a slide of a DICOMweb server are read on demand, not downloaded. */
  public static final Setting<Boolean> STREAM_SLIDES =
      Setting.builder(
              SettingType.BOOLEAN,
              "weasis-dicom-explorer", // NON-NLS
              "weasis.dicom.slides.stream", // NON-NLS
              true)
          .since("5.0") // NON-NLS
          .description(
              "Read the tiles of a whole slide from its DICOMweb server while it is shown, instead"
                  + " of downloading the slide")
          .declare();

  /** Whether a video of a DICOMweb server is read while it plays, not downloaded. */
  public static final Setting<Boolean> STREAM_VIDEOS =
      Setting.builder(
              SettingType.BOOLEAN,
              "weasis-dicom-explorer", // NON-NLS
              "weasis.dicom.video.stream", // NON-NLS
              true)
          .since("5.0") // NON-NLS
          .description(
              "Read a video from its DICOMweb server by pieces while it plays, instead of"
                  + " downloading it, when the server answers range requests")
          .declare();

  /** The storage node a send goes to when the user names none. */
  public static final Setting<String> SEND_DEFAULT_NODE =
      Setting.builder(
              SettingType.STRING,
              "weasis-dicom-explorer", // NON-NLS
              "weasis.send.default.node", // NON-NLS
              "")
          .since("5.0") // NON-NLS
          .description(
              "Default destination of a send: the id, the description or the AE title of a DICOM"
                  + " or DICOMweb storage node. With it, Send new objects stores the new objects"
                  + " without showing the send tool; empty, the send tool opens for the user to"
                  + " choose")
          .declare();

  private ExplorerSettings() {}
}
