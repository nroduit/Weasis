/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.display;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.dcm4che3.img.lut.PresetWindowLevel;
import org.weasis.core.api.util.BuiltInNames;
import org.weasis.dicom.codec.Messages;

/**
 * The names of the window presets of an image. The presets that the DICOM library derives from the
 * image are named in English, which also identifies them; a configured preset already carries the
 * name in the language of the interface.
 */
public final class PresetNames {

  private static final String AUTO_LEVEL = "Auto Level [Image]"; // NON-NLS
  private static final Pattern UNNAMED = Pattern.compile("Default (\\d+) \\[DICOM]"); // NON-NLS

  private PresetNames() {}

  /** The name to show in a list. */
  public static String displayName(Object preset) {
    String name = preset.toString();
    if (AUTO_LEVEL.equals(name)) {
      return Messages.getString("PresetNames.auto_level");
    }
    Matcher unnamed = UNNAMED.matcher(name);
    return unnamed.matches() ? Messages.format("PresetNames.unnamed", unnamed.group(1)) : name;
  }

  /** The name in English, whatever the language of the interface: the one a command answers. */
  public static String englishName(Object preset) {
    return preset instanceof PresetWindowLevel p
        ? BuiltInNames.source(BuiltInNames.WINDOW_PRESET, p.getId(), p.getName())
        : preset.toString();
  }
}
