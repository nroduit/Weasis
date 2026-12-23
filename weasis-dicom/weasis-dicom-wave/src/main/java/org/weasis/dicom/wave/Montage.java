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
import java.util.Set;

/**
 * A montage: the rows of an EEG display, each the signal of an electrode against a reference. The
 * recording must be referential (every channel against the same reference): the difference of two
 * channels is then the potential between their electrodes, whatever the recording reference was.
 *
 * @param name the name shown in the list of montages
 * @param rows the rows from top to bottom
 */
public record Montage(String name, List<Row> rows) {

  /** The reference of a row: the average of the EEG channels that are not marked bad. */
  public static final String AVERAGE = "AVG"; // NON-NLS

  /**
   * @param label the name of the row, or null for "active-reference"
   * @param active the electrode of the row, by the name of its channel
   * @param reference the electrode subtracted, {@link #AVERAGE}, or null for the channel as
   *     recorded
   * @param type the kind of signal, or null for the type of the active channel
   * @param color the color of the trace as #RRGGBB, or null
   */
  public record Row(String label, String active, String reference, ChannelType type, String color) {

    public Row(String active, String reference) {
      this(null, active, reference, null, null);
    }

    /** The name shown in front of the row. */
    public String title() {
      if (label != null && !label.isBlank()) {
        return label;
      }
      return reference == null ? active : active + "-" + reference;
    }
  }

  public Montage {
    rows = List.copyOf(rows);
  }

  @Override
  public String toString() {
    return name;
  }

  // ---- electrode names ----------------------------------------------------------------------

  /** The names of the temporal electrodes changed in the 10-10 system, old to new. */
  private static final Map<String, String> ALIASES =
      Map.of("T3", "T7", "T4", "T8", "T5", "P7", "T6", "P8", "A1", "M1", "A2", "M2"); // NON-NLS

  /**
   * The electrode a channel name stands for, for matching: upper case, without the "EEG " prefix
   * and the "-REF" / "-LE" / "-AR" suffix some recorders add, the old temporal names (T3, T4, T5,
   * T6, A1, A2) mapped to the 10-10 ones (T7, T8, P7, P8, M1, M2).
   */
  public static String electrode(String channelName) {
    if (channelName == null) {
      return "";
    }
    String name = channelName.trim().toUpperCase(Locale.ROOT);
    if (name.startsWith("EEG ")) { // NON-NLS
      name = name.substring(4).trim();
    }
    for (String suffix : new String[] {"-REF", "-LE", "-AR"}) { // NON-NLS
      if (name.endsWith(suffix)) {
        name = name.substring(0, name.length() - suffix.length());
      }
    }
    return ALIASES.getOrDefault(name, name);
  }

  // ---- built-in montages --------------------------------------------------------------------

  /** Longitudinal bipolar chains, left temporal to right temporal ("double banana"). */
  static final String[][] DOUBLE_BANANA = {
    {"Fp1", "F7", "T3", "T5", "O1"}, // NON-NLS
    {"Fp1", "F3", "C3", "P3", "O1"}, // NON-NLS
    {"Fz", "Cz", "Pz"}, // NON-NLS
    {"Fp2", "F4", "C4", "P4", "O2"}, // NON-NLS
    {"Fp2", "F8", "T4", "T6", "O2"} // NON-NLS
  };

  /** Transverse bipolar chains, front to back. */
  static final String[][] TRANSVERSE = {
    {"F7", "Fp1", "Fp2", "F8"}, // NON-NLS
    {"F7", "F3", "Fz", "F4", "F8"}, // NON-NLS
    {"A1", "T3", "C3", "Cz", "C4", "T4", "A2"}, // NON-NLS
    {"T5", "P3", "Pz", "P4", "T6"}, // NON-NLS
    {"T5", "O1", "O2", "T6"} // NON-NLS
  };

  /** Every EEG channel against the average of the EEG channels; the others as recorded. */
  public static Montage average(String name, List<ChannelDefinition> channels) {
    List<Row> rows = new ArrayList<>();
    for (ChannelDefinition c : channels) {
      rows.add(new Row(c.getTitle(), isEeg(c) ? AVERAGE : null));
    }
    return new Montage(name, rows);
  }

  /**
   * A bipolar montage from chains of electrodes: one row per pair of neighbors present in the
   * recording, then the channels that are not EEG as recorded. Null when the recording holds fewer
   * than half the pairs.
   */
  public static Montage bipolar(String name, String[][] chains, List<ChannelDefinition> channels) {
    Map<String, String> byElectrode = new LinkedHashMap<>();
    for (ChannelDefinition c : channels) {
      if (isEeg(c)) {
        byElectrode.putIfAbsent(electrode(c.getTitle()), c.getTitle());
      }
    }
    List<Row> rows = new ArrayList<>();
    int pairs = 0;
    for (String[] chain : chains) {
      for (int i = 0; i + 1 < chain.length; i++) {
        pairs++;
        String a = byElectrode.get(electrode(chain[i]));
        String b = byElectrode.get(electrode(chain[i + 1]));
        if (a != null && b != null) {
          rows.add(new Row(a, b));
        }
      }
    }
    if (rows.size() * 2 < pairs) {
      return null;
    }
    for (ChannelDefinition c : channels) {
      if (!isEeg(c)) {
        rows.add(new Row(c.getTitle(), null));
      }
    }
    return new Montage(name, rows);
  }

  private static boolean isEeg(ChannelDefinition c) {
    return c.isCalibratedVoltage()
        && (c.getType() == ChannelType.EEG || c.getType() == ChannelType.SEEG);
  }

  /**
   * Whether montages apply to a recording: at least two EEG channels, none of them recorded as a
   * difference of two electrodes.
   */
  public static boolean isReferential(List<ChannelDefinition> channels) {
    int eeg = 0;
    for (ChannelDefinition c : channels) {
      if (isEeg(c)) {
        if (c.isDifferential()) {
          return false;
        }
        eeg++;
      }
    }
    return eeg >= 2;
  }

  // ---- resolution against a recording -------------------------------------------------------

  /**
   * A row resolved against a recording: the recorded channels and their weights.
   *
   * @param row the row of the montage
   * @param channels the recorded channels of the sum
   * @param weights the weight of each channel
   * @param bad whether the row uses a channel marked bad
   */
  public record Resolved( // NOSONAR a carrier, never compared
      Row row, List<ChannelDefinition> channels, double[] weights, boolean bad) {

    /** Whether the row is one channel as recorded. */
    public boolean isRecorded() {
      return channels.size() == 1 && weights[0] == 1;
    }
  }

  /**
   * Resolves the rows against the channels of a recording, skipping the rows whose electrodes it
   * does not hold. The average is taken over the EEG channels that are not in {@code bad}.
   *
   * @param bad the names of the channels marked bad (as {@link #electrode} gives them)
   */
  public List<Resolved> resolve(List<ChannelDefinition> channels, Set<String> bad) {
    Map<String, ChannelDefinition> byElectrode = new LinkedHashMap<>();
    List<ChannelDefinition> good = new ArrayList<>();
    for (ChannelDefinition c : channels) {
      String key = electrode(c.getTitle());
      byElectrode.putIfAbsent(key, c);
      if (isEeg(c) && !bad.contains(key)) {
        good.add(c);
      }
    }
    List<Resolved> resolved = new ArrayList<>();
    for (Row row : rows) {
      ChannelDefinition active = byElectrode.get(electrode(row.active()));
      if (active == null) {
        continue;
      }
      boolean isBad = bad.contains(electrode(row.active()));
      Map<ChannelDefinition, Double> sum = new LinkedHashMap<>();
      sum.put(active, 1.0);
      if (AVERAGE.equalsIgnoreCase(row.reference())) {
        for (ChannelDefinition c : good) {
          sum.merge(c, -1.0 / good.size(), Double::sum);
        }
      } else if (row.reference() != null && !row.reference().isBlank()) {
        ChannelDefinition reference = byElectrode.get(electrode(row.reference()));
        if (reference == null) {
          continue;
        }
        isBad |= bad.contains(electrode(row.reference()));
        sum.merge(reference, -1.0, Double::sum);
      }
      sum.values().removeIf(w -> Math.abs(w) < 1e-12);
      if (sum.isEmpty()) {
        continue; // an electrode against itself
      }
      double[] weights = sum.values().stream().mapToDouble(Double::doubleValue).toArray();
      resolved.add(new Resolved(row, new ArrayList<>(sum.keySet()), weights, isBad));
    }
    return resolved;
  }

  // ---- AnyWave montage files ----------------------------------------------------------------

  /** The colors AnyWave names in its files, as #RRGGBB; black and white are its default. */
  private static final Map<String, String> NAMED_COLORS = new LinkedHashMap<>();

  static {
    String[][] colors = {
      {"darkblue", "#00008B"}, {"blue", "#0000FF"}, {"brown", "#A52A2A"}, // NON-NLS
      {"red", "#FF0000"}, {"darkred", "#8B0000"}, {"green", "#008000"}, // NON-NLS
      {"darkgreen", "#006400"}, {"orange", "#FFA500"}, {"purple", "#800080"}, // NON-NLS
      {"magenta", "#FF00FF"}, {"cyan", "#00FFFF"}, {"gray", "#808080"}, // NON-NLS
      {"grey", "#808080"}, {"darkgray", "#A9A9A9"}, {"yellow", "#FFFF00"} // NON-NLS
    };
    for (String[] color : colors) {
      NAMED_COLORS.put(color[0], color[1]);
    }
  }

  /** Whether a montage text is an AnyWave file (XML) and not a Cartool one (plain text). */
  public static boolean isAnyWave(String text) {
    return text != null && text.stripLeading().startsWith("<");
  }

  /** Reads a montage file, AnyWave or Cartool, told apart by its content. */
  public static Montage fromFile(String name, String text) {
    return isAnyWave(text) ? fromAnyWave(name, text) : fromCartool(name, text);
  }

  /**
   * Reads an AnyWave montage (.mtg): a {@code Montage} root holding one {@code Channel} element per
   * row, in display order, named by its {@code name} attribute, with the children {@code type}
   * (EEG, SEEG, anything else read as other), {@code reference} (a channel name, empty for the
   * channel as recorded) and {@code color} (a color name; black and white are the default). The
   * {@code filters} of a row are not read: the viewer filters by channel type.
   *
   * @throws IllegalArgumentException when the text is not such a document
   */
  public static Montage fromAnyWave(String name, String xml) {
    org.w3c.dom.Document document;
    try {
      javax.xml.parsers.DocumentBuilderFactory factory =
          javax.xml.parsers.DocumentBuilderFactory.newInstance();
      // The file starts with a DOCTYPE without a DTD: nothing external is ever fetched
      factory.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setFeature("http://xml.org/sax/features/external-general-entities", false); // NON-NLS
      factory.setFeature(
          "http://xml.org/sax/features/external-parameter-entities", false); // NON-NLS
      factory.setFeature(
          "http://apache.org/xml/features/nonvalidating/load-external-dtd", false); // NON-NLS
      factory.setXIncludeAware(false);
      factory.setExpandEntityReferences(false);
      javax.xml.parsers.DocumentBuilder builder = factory.newDocumentBuilder();
      builder.setErrorHandler(null);
      document = builder.parse(new org.xml.sax.InputSource(new java.io.StringReader(xml)));
    } catch (Exception e) {
      throw new IllegalArgumentException("Not an AnyWave montage: " + e.getMessage(), e);
    }
    org.w3c.dom.Element root = document.getDocumentElement();
    if (root == null || !"Montage".equals(root.getTagName())) { // NON-NLS
      throw new IllegalArgumentException("Not an AnyWave montage (no Montage root)");
    }
    List<Row> rows = new ArrayList<>();
    org.w3c.dom.NodeList channels = root.getElementsByTagName("Channel"); // NON-NLS
    for (int i = 0; i < channels.getLength(); i++) {
      org.w3c.dom.Element channel = (org.w3c.dom.Element) channels.item(i);
      String active = channel.getAttribute("name").trim(); // NON-NLS
      if (active.isEmpty()) {
        throw new IllegalArgumentException("AnyWave montage: a Channel without a name");
      }
      String reference = childText(channel, "reference"); // NON-NLS
      rows.add(
          new Row(
              null,
              active,
              reference.isEmpty() ? null : reference,
              anyWaveType(childText(channel, "type")), // NON-NLS
              anyWaveColor(childText(channel, "color")))); // NON-NLS
    }
    return new Montage(name, rows);
  }

  private static String childText(org.w3c.dom.Element parent, String tag) {
    org.w3c.dom.NodeList list = parent.getElementsByTagName(tag);
    return list.getLength() == 0 ? "" : list.item(0).getTextContent().trim();
  }

  private static ChannelType anyWaveType(String text) {
    if (text.isEmpty()) {
      return null;
    }
    for (ChannelType type : ChannelType.values()) {
      if (type != ChannelType.OTHER && type.name().equalsIgnoreCase(text)) {
        return type;
      }
    }
    return ChannelType.OTHER;
  }

  private static String anyWaveColor(String text) {
    String key = text.toLowerCase(Locale.ROOT);
    if (key.matches("#[0-9a-f]{6}")) {
      return key.toUpperCase(Locale.ROOT);
    }
    return NAMED_COLORS.get(key); // black, white and unknown names: the default color
  }

  /**
   * Writes the montage as an AnyWave montage (.mtg). AnyWave has no average reference: such a row
   * is written with an empty reference, like a channel as recorded. The types it does not know are
   * written as they are named here (EOG, EMG, ECG), which its readers take as "other". Each row
   * carries the filters the viewer applies to it, -1 for no high-pass or low-pass and 0 for no
   * notch.
   *
   * @param filters the display filters of a row, or null for none
   */
  public String toAnyWave(java.util.function.Function<Row, SignalFilter> filters) {
    StringBuilder xml = new StringBuilder("<!DOCTYPE AnyWaveMontage>\n<Montage>\n"); // NON-NLS
    for (Row row : rows) {
      SignalFilter filter = filters == null ? null : filters.apply(row);
      String reference =
          row.reference() == null || AVERAGE.equalsIgnoreCase(row.reference())
              ? ""
              : row.reference();
      ChannelType type = row.type() == null ? ChannelType.EEG : row.type();
      xml.append("  <Channel name=\"").append(escape(row.active())).append("\">\n"); // NON-NLS
      xml.append("    <type>") // NON-NLS
          .append(type == ChannelType.OTHER ? "Other" : type.name()) // NON-NLS
          .append("</type>\n"); // NON-NLS
      xml.append("    <reference>").append(escape(reference)).append("</reference>\n"); // NON-NLS
      xml.append("    <color>").append(colorName(row.color())).append("</color>\n"); // NON-NLS
      xml.append("    <filters highPass=\"") // NON-NLS
          .append(number(filter == null || filter.highPassHz() <= 0 ? -1 : filter.highPassHz()))
          .append("\" lowPass=\"") // NON-NLS
          .append(number(filter == null || filter.lowPassHz() <= 0 ? -1 : filter.lowPassHz()))
          .append("\" notch=\"") // NON-NLS
          .append(number(filter == null || filter.notchHz() <= 0 ? 0 : filter.notchHz()))
          .append("\"/>\n"); // NON-NLS
      xml.append("  </Channel>\n"); // NON-NLS
    }
    return xml.append("</Montage>\n").toString(); // NON-NLS
  }

  private static String number(double value) {
    return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
  }

  private static String colorName(String hex) {
    if (hex == null) {
      return "";
    }
    for (Map.Entry<String, String> entry : NAMED_COLORS.entrySet()) {
      if (entry.getValue().equalsIgnoreCase(hex)) {
        return entry.getKey();
      }
    }
    return hex;
  }

  private static String escape(String text) {
    return text.replace("&", "&amp;") // NON-NLS
        .replace("<", "&lt;") // NON-NLS
        .replace(">", "&gt;") // NON-NLS
        .replace("\"", "&quot;"); // NON-NLS
  }

  // ---- Cartool montage files ----------------------------------------------------------------

  /** First line of a Cartool montage file (.mtg). */
  public static final String CARTOOL_MAGIC = "MT01"; // NON-NLS

  /**
   * Reads a Cartool montage (.mtg): the line "MT01", then one row per line as "el" (the electrode
   * as recorded), "el1 el2" (el1 minus el2) or "el1 el2 name". Lines of another shape are ignored,
   * as Cartool does.
   *
   * @throws IllegalArgumentException when the text does not start with "MT01"
   */
  public static Montage fromCartool(String name, String text) {
    String[] lines = text.split("\\R");
    if (lines.length == 0 || !CARTOOL_MAGIC.equals(lines[0].trim())) {
      throw new IllegalArgumentException("Not a Cartool montage (MT01)");
    }
    List<Row> rows = new ArrayList<>();
    for (int i = 1; i < lines.length; i++) {
      String[] fields = lines[i].trim().split("\\s+");
      if (lines[i].isBlank() || fields.length > 3) {
        continue;
      }
      rows.add(
          new Row(
              fields.length == 3 ? fields[2] : null,
              fields[0],
              fields.length >= 2 ? fields[1] : null,
              null,
              null));
    }
    return new Montage(name, rows);
  }

  /**
   * Writes the montage as a Cartool montage (.mtg). Cartool has no average reference, type or
   * color: a row against the average is written as its electrode alone, and names lose their
   * spaces.
   */
  public String toCartool() {
    StringBuilder text = new StringBuilder(CARTOOL_MAGIC).append('\n');
    for (Row row : rows) {
      text.append(token(row.active()));
      if (row.reference() != null && !AVERAGE.equalsIgnoreCase(row.reference())) {
        text.append('\t').append(token(row.reference()));
        if (row.label() != null && !row.label().isBlank()) {
          text.append('\t').append(token(row.label()));
        }
      }
      text.append('\n');
    }
    return text.toString();
  }

  private static String token(String name) {
    return name.trim().replaceAll("[\\s\"']+", "_");
  }
}
