/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wave;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Depth electrodes found from the channel names: a shaft is a letter or a few (with an apostrophe
 * for the left side, as in A') followed by the number of the contact, A1, A2, A3... The names of a
 * scalp recording look alike (F3, F4, C3), so a recording is taken as depth electrodes only when it
 * holds no midline or polar scalp electrode (Fz, Cz, Pz, Oz, Fp1, Fp2...) and at least two shafts
 * of three consecutive contacts. A guess from names: the recording does not say what it is.
 */
public final class Seeg {

  private static final Pattern CONTACT = Pattern.compile("^([A-Z]{1,3}'?)(\\d{1,2})$");
  private static final Pattern SCALP_ONLY = Pattern.compile("^(FP\\d|[A-Z]{1,3}Z)$"); // NON-NLS

  private Seeg() {}

  /**
   * The shafts of a recording: for each one, by its name, the channel names of its contacts in the
   * order of their numbers. Empty when the names are not those of depth electrodes.
   */
  public static Map<String, List<String>> shafts(List<String> channelNames) {
    Map<String, TreeMap<Integer, String>> byPrefix = new LinkedHashMap<>();
    for (String name : channelNames) {
      String key = name == null ? "" : name.trim().toUpperCase(Locale.ROOT);
      if (SCALP_ONLY.matcher(Montage.electrode(key)).matches()) {
        return Map.of();
      }
      Matcher matcher = CONTACT.matcher(key);
      if (matcher.matches()) {
        byPrefix
            .computeIfAbsent(matcher.group(1), k -> new TreeMap<>())
            .putIfAbsent(Integer.parseInt(matcher.group(2)), name);
      }
    }
    Map<String, List<String>> shafts = new LinkedHashMap<>();
    for (Map.Entry<String, TreeMap<Integer, String>> entry : byPrefix.entrySet()) {
      if (longestRun(entry.getValue()) >= 3) {
        shafts.put(entry.getKey(), new ArrayList<>(entry.getValue().values()));
      }
    }
    return shafts.size() >= 2 ? shafts : Map.of();
  }

  private static int longestRun(TreeMap<Integer, String> contacts) {
    int best = 0;
    int run = 0;
    Integer previous = null;
    for (Integer number : contacts.keySet()) {
      run = previous != null && number == previous + 1 ? run + 1 : 1;
      best = Math.max(best, run);
      previous = number;
    }
    return best;
  }

  /**
   * The bipolar montage of depth electrodes: each contact against the next one of its shaft, the
   * channels outside the shafts as recorded.
   */
  public static Montage bipolar(String name, List<String> channelNames) {
    Map<String, List<String>> shafts = shafts(channelNames);
    if (shafts.isEmpty()) {
      return null;
    }
    List<Montage.Row> rows = new ArrayList<>();
    List<String> used = new ArrayList<>();
    for (List<String> contacts : shafts.values()) {
      for (int i = 0; i + 1 < contacts.size(); i++) {
        rows.add(new Montage.Row(contacts.get(i), contacts.get(i + 1)));
      }
      used.addAll(contacts);
    }
    for (String channel : channelNames) {
      if (!used.contains(channel)) {
        rows.add(new Montage.Row(channel, null));
      }
    }
    return new Montage(name, rows);
  }
}
