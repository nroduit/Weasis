/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d;

import org.weasis.core.api.setting.Setting;
import org.weasis.core.api.setting.SettingType;

/** The settings of the DICOM 2D viewer a site or a user can set. */
public final class ViewerSettings {

  /**
   * The modalities whose images are shown with their most recent presentation state, whatever the
   * general preference {@link PRManager#PR_APPLY} says. Photographs (XC) get their rotation and
   * their annotations as a state when they are imported.
   */
  public static final Setting<String> PR_APPLY_MODALITIES =
      Setting.builder(
              SettingType.STRING,
              "weasis-dicom-viewer2d", // NON-NLS
              "weasis.apply.latest.pr.modalities", // NON-NLS
              "XC") // NON-NLS
          .since("5.0") // NON-NLS
          .description(
              "Modalities (separated by commas) whose images always open with their most recent"
                  + " Presentation State, also when weasis.apply.latest.pr is false; empty for"
                  + " none")
          .declare();

  private ViewerSettings() {}
}
