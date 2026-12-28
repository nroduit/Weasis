/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wave;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Objects;
import java.util.Set;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.img.util.DicomUtils;
import org.weasis.dicom.macro.Code;

/**
 * One channel of a multiplex group: its lead, its position in the multiplexed samples and the
 * conversion of stored values. Voltage channels are kept in microvolts and displayed in millivolts;
 * any other unit (mmHg, ...) is kept and displayed as such, with a grid cell value of its own. A
 * recording displayed as traces (EEG, EMG, EOG) shows its voltages in microvolts instead, and a
 * channel of enumerated values (body position) carries the labels of its values.
 */
public class ChannelDefinition {

  private final Double baseline;
  private final Unit amplitudeUnit;
  private final boolean voltage;

  /** Whether the object gives a Channel Sensitivity: stored values are physical quantities. */
  private final boolean calibrated;

  private boolean microvolts;
  private String[] valueLabels;

  /** Added to a raw sample for the stored value, see {@link WaveDataReadable#rawOffset()}. */
  private double rawOffset;

  private ChannelType type = ChannelType.OTHER;

  /** Whether the channel was recorded between two electrodes (Channel Source Modifiers). */
  private final boolean differential;

  /** Position among the channels of its multiplex group, whatever the row it is displayed on. */
  private final int recordedPosition;

  /** Index of its multiplex group in the Waveform Sequence. */
  private int group;

  /** The recorded channels a derived row is computed from, or null for a recorded channel. */
  private java.util.List<ChannelDefinition> sources;

  private java.awt.Color color;

  private final int position;
  private final Lead lead;
  private Double minValue;
  private Double maxValue;
  private final Integer storedMinimum;
  private final Integer storedMaximum;

  /** Offset in channel units removed from the displayed values (DC-coupled channels). */
  private double displayOffset;

  /** Display units per grid cell: 1 mV for a voltage channel, a round value otherwise. */
  private double cellValue = 1.0;

  /**
   * @see <a
   *     href="http://dicom.nema.org/medical/dicom/current/output/chtml/part03/sect_C.10.9.html">Waveform
   *     Module</a>
   */
  public ChannelDefinition(Attributes dcm, int position) {
    this(dcm, position, null);
  }

  /**
   * @param title the name of the channel, or null for the lead of its Channel Source (matched with
   *     the leads of the 12-lead ECG)
   */
  public ChannelDefinition(Attributes dcm, int position, String title) {
    this.position = position;
    this.recordedPosition = position;
    this.differential = isDifferential(dcm);
    if (title == null) {
      Attributes channelSourceSequence =
          Objects.requireNonNull(
              dcm.getNestedDataset(Tag.ChannelSourceSequence), "no ChannelSourceSequence");
      this.lead = Lead.buildLead(new Code(channelSourceSequence));
    } else {
      this.lead = Lead.of(title);
    }
    Double chSensisvity = DicomUtils.getDoubleFromDicomElement(dcm, Tag.ChannelSensitivity, null);
    this.calibrated = chSensisvity != null;
    if (chSensisvity == null) {
      this.baseline = 0.0;
      // No sensitivity: the stored values have no unit, they are displayed as they are
      this.amplitudeUnit = new Unit("", "", 1.0);
      this.voltage = true;
    } else {
      this.baseline = DicomUtils.getDoubleFromDicomElement(dcm, Tag.ChannelBaseline, 0.0);
      Double sCorrectionFactor =
          DicomUtils.getDoubleFromDicomElement(dcm, Tag.ChannelSensitivityCorrectionFactor, 1.0);
      Attributes chs = dcm.getNestedDataset(Tag.ChannelSensitivityUnitsSequence);
      String unit = chs == null ? "uV" : chs.getString(Tag.CodeValue, "uV"); // NON-NLS
      String unitDesc =
          chs == null ? "microvolt" : chs.getString(Tag.CodeMeaning, "microvolt"); // NON-NLS
      double factorUnit = voltageFactor(unit);
      this.voltage = factorUnit > 0;
      this.amplitudeUnit =
          new Unit(
              unitDesc,
              voltage ? "mV" : unit, // NON-NLS
              chSensisvity * sCorrectionFactor * (voltage ? factorUnit : 1));
    }

    this.maxValue = 0.0;
    this.minValue = 0.0;
    this.storedMinimum = storedValue(dcm, Tag.ChannelMinimumValue);
    this.storedMaximum = storedValue(dcm, Tag.ChannelMaximumValue);
  }

  /**
   * The name of a channel outside the ECG: its Channel Label, which names both electrodes of a
   * differential channel ("Fp1-F7") when the Channel Source names the first one only, otherwise the
   * meaning or the value of its Channel Source code; null when the channel has none of them.
   */
  public static String title(Attributes dcm) {
    String label = dcm.getString(Tag.ChannelLabel);
    if (label != null && !label.isBlank()) {
      return label.trim();
    }
    Attributes source = dcm.getNestedDataset(Tag.ChannelSourceSequence);
    if (source == null) {
      return null;
    }
    String meaning = source.getString(Tag.CodeMeaning);
    return meaning != null && !meaning.isBlank() ? meaning.trim() : source.getString(Tag.CodeValue);
  }

  /** The title, numbered when the titles hold it already (whatever the case), and added to them. */
  static String uniqueTitle(String title, Set<String> titles) {
    String unique = title;
    for (int n = 2; !titles.add(unique.toUpperCase()); n++) {
      unique = title + " (" + n + ")";
    }
    return unique;
  }

  /** The name the leads view gives to a channel ("V4"), null when the channel has none. */
  public static String leadName(Attributes dcm) {
    Attributes source = dcm.getNestedDataset(Tag.ChannelSourceSequence);
    return source == null ? title(dcm) : Lead.buildLead(new Code(source)).toString();
  }

  /** The leads of the 12-lead ECG in their usual order, then the other names. */
  public static final Comparator<String> LEAD_ORDER =
      Comparator.<String>comparingInt(
              name -> {
                int index = Arrays.asList(Lead.DEFAULT_12LEAD).indexOf(Lead.of(name));
                return index < 0 ? Integer.MAX_VALUE : index;
              })
          .thenComparing(Comparator.naturalOrder());

  /** Microvolts per unit for a voltage unit code (UCUM), 0 for any other unit. */
  private static double voltageFactor(String unit) {
    return switch (unit) {
      case "uV", "µV", "μV" -> 1; // NON-NLS
      case "mV" -> 1000; // NON-NLS
      case "V" -> 1_000_000; // NON-NLS
      default -> 0;
    };
  }

  /** Channel Minimum / Maximum Value (5400,0110 / 0112): a stored sample value, OB or OW. */
  private static Integer storedValue(Attributes dcm, int tag) {
    try {
      byte[] bytes = dcm.getBytes(tag);
      if (bytes == null || bytes.length == 0) {
        return null;
      }
      ByteBuffer buf =
          ByteBuffer.wrap(bytes)
              .order(dcm.bigEndian() ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
      return switch (bytes.length) {
        case 1 -> (int) buf.get();
        case 2 -> (int) buf.getShort();
        case 4 -> buf.getInt();
        default -> null;
      };
    } catch (Exception e) {
      return null;
    }
  }

  public ChannelDefinition(ChannelDefinition channelDefinition, String title) {
    Objects.requireNonNull(channelDefinition);
    this.lead = Lead.buildLead(title);
    this.position = channelDefinition.position;
    this.recordedPosition = channelDefinition.recordedPosition;
    this.differential = channelDefinition.differential;
    this.group = channelDefinition.group;
    this.sources = channelDefinition.sources;
    this.color = channelDefinition.color;
    this.baseline = channelDefinition.baseline;
    this.amplitudeUnit = channelDefinition.amplitudeUnit;
    this.voltage = channelDefinition.voltage;
    this.calibrated = channelDefinition.calibrated;
    this.microvolts = channelDefinition.microvolts;
    this.valueLabels = channelDefinition.valueLabels;
    this.rawOffset = channelDefinition.rawOffset;
    this.type = channelDefinition.type;
    this.maxValue = channelDefinition.maxValue;
    this.minValue = channelDefinition.minValue;
    this.storedMinimum = channelDefinition.storedMinimum;
    this.storedMaximum = channelDefinition.storedMaximum;
    this.displayOffset = channelDefinition.displayOffset;
    this.cellValue = channelDefinition.cellValue;
  }

  /** A recorded channel placed on another row: same samples, another position and name. */
  private ChannelDefinition(ChannelDefinition base, int position, String title) {
    this.lead = Lead.of(title);
    this.position = position;
    this.recordedPosition = base.recordedPosition;
    this.differential = base.differential;
    this.group = base.group;
    this.sources = base.sources;
    this.color = base.color;
    this.baseline = base.baseline;
    this.amplitudeUnit = base.amplitudeUnit;
    this.voltage = base.voltage;
    this.calibrated = base.calibrated;
    this.microvolts = base.microvolts;
    this.valueLabels = base.valueLabels;
    this.rawOffset = base.rawOffset;
    this.type = base.type;
    this.maxValue = base.maxValue;
    this.minValue = base.minValue;
    this.storedMinimum = base.storedMinimum;
    this.storedMaximum = base.storedMaximum;
    this.displayOffset = base.displayOffset;
    this.cellValue = base.cellValue;
  }

  /** A row computed from recorded channels: a voltage in microvolts with its own raw unit. */
  private ChannelDefinition(
      String title, int position, double microvoltsPerRaw, java.util.List<ChannelDefinition> from) {
    this.lead = Lead.of(title);
    this.position = position;
    this.recordedPosition = position;
    this.differential = true;
    this.sources = java.util.List.copyOf(from);
    this.group = from.isEmpty() ? 0 : from.get(0).group;
    this.baseline = 0.0;
    this.amplitudeUnit = new Unit("microvolt", "mV", microvoltsPerRaw); // NON-NLS
    this.voltage = true;
    this.calibrated = true;
    this.microvolts = true;
    this.maxValue = 0.0;
    this.minValue = 0.0;
    this.storedMinimum = null;
    this.storedMaximum = null;
  }

  /** The same recorded channel on the row {@code position}, named {@code title}. */
  public ChannelDefinition at(int position, String title) {
    return new ChannelDefinition(this, position, title);
  }

  /**
   * A row computed from recorded channels (a montage derivation), in microvolts.
   *
   * @param microvoltsPerRaw the microvolts of one raw unit of the computed samples
   * @param from the recorded channels it is computed from
   */
  public static ChannelDefinition derived(
      String title, int position, double microvoltsPerRaw, java.util.List<ChannelDefinition> from) {
    return new ChannelDefinition(title, position, microvoltsPerRaw, from);
  }

  /** Channel Source Modifiers holding (109006, DCM, "Differential signal"). */
  private static boolean isDifferential(Attributes dcm) {
    org.dcm4che3.data.Sequence modifiers = dcm.getSequence(Tag.ChannelSourceModifiersSequence);
    if (modifiers != null) {
      for (Attributes item : modifiers) {
        if ("109006".equals(item.getString(Tag.CodeValue))) { // NON-NLS
          return true;
        }
      }
    }
    return false;
  }

  /** Whether the channel is a difference of two electrodes, recorded so or computed. */
  public boolean isDifferential() {
    return differential;
  }

  /** Position among the channels of its multiplex group as recorded (0-based). */
  public int getRecordedPosition() {
    return recordedPosition;
  }

  /** Index of the multiplex group of the channel in the Waveform Sequence. */
  public int getGroup() {
    return group;
  }

  public void setGroup(int group) {
    this.group = group;
  }

  /** The recorded channels the row shows or is computed from: itself for a recorded channel. */
  public java.util.List<ChannelDefinition> getSources() {
    return sources == null ? java.util.List.of(this) : sources;
  }

  /** The color of the trace, or null for the default one. */
  public java.awt.Color getColor() {
    return color;
  }

  public void setColor(java.awt.Color color) {
    this.color = color;
  }

  public String getTitle() {
    return lead.toString();
  }

  public double getBaseline() {
    return baseline;
  }

  /** The minimum displayed value (display unit, offset removed). */
  public Double getMinValue() {
    return minValue;
  }

  public void setMinValue(Double minValue) {
    this.minValue = minValue;
  }

  /** The maximum displayed value (display unit, offset removed). */
  public Double getMaxValue() {
    return maxValue;
  }

  public void setMaxValue(Double maxValue) {
    this.maxValue = maxValue;
  }

  /** The Channel Minimum Value of the object, or null when absent. */
  public Integer getStoredMinimum() {
    return storedMinimum;
  }

  /** The Channel Maximum Value of the object, or null when absent. */
  public Integer getStoredMaximum() {
    return storedMaximum;
  }

  public Unit getAmplitudeUnit() {
    return amplitudeUnit;
  }

  /** Physical units (microvolts for a voltage channel) per stored unit. */
  public double getAmplitudeUnitScalingFactor() {
    return amplitudeUnit.scalingFactor();
  }

  /** Whether the channel is a voltage, displayed in millivolts on the millimetre grid. */
  public boolean isVoltage() {
    return voltage;
  }

  /** Whether the object gives the sensitivity of the channel: its values are quantities. */
  public boolean isCalibrated() {
    return calibrated;
  }

  /** Whether the channel is a voltage whose sensitivity the object gives. */
  public boolean isCalibratedVoltage() {
    return voltage && calibrated;
  }

  /** Whether the voltage is displayed in microvolts instead of millivolts. */
  public boolean isMicrovolts() {
    return microvolts;
  }

  /** Displays the values of a voltage channel in microvolts (EEG, EMG, EOG traces). */
  public void setMicrovolts(boolean microvolts) {
    this.microvolts = microvolts && isCalibratedVoltage();
  }

  /** The kind of signal, which picks the display filters of a trace. */
  public ChannelType getType() {
    return type;
  }

  public void setType(ChannelType type) {
    this.type = type == null ? ChannelType.OTHER : type;
  }

  /** Whether the stored values are codes with a label each, not a quantity. */
  public boolean isEnumerated() {
    return valueLabels != null;
  }

  /** The label of a stored value of an enumerated channel, or null when the value has none. */
  public String getValueLabel(int raw) {
    return valueLabels != null && raw >= 0 && raw < valueLabels.length ? valueLabels[raw] : null;
  }

  /** The number of labelled values of an enumerated channel (values from 0), else 0. */
  public int getValueLabelCount() {
    return valueLabels == null ? 0 : valueLabels.length;
  }

  /** Makes the channel an enumerated one: the labels of the stored values 0, 1, 2... */
  public void setValueLabels(String[] valueLabels) {
    this.valueLabels = valueLabels;
  }

  /** The unit of the displayed values: mV or µV for a voltage, the channel unit otherwise. */
  public String getDisplayUnit() {
    return microvolts ? "µV" : amplitudeUnit.abbreviation(); // NON-NLS
  }

  /**
   * The constant offset removed from the displayed values, in physical units: 0 for an ordinary
   * ECG, the DC level of a DC-coupled channel whose offset dwarfs the signal.
   */
  public double getDisplayOffset() {
    return displayOffset;
  }

  public void setDisplayOffset(double displayOffset) {
    this.displayOffset = displayOffset;
  }

  /** Display units per grid cell: 1 mV for a voltage channel. */
  public double getCellValue() {
    return cellValue;
  }

  public void setCellValue(double cellValue) {
    this.cellValue = cellValue > 0 ? cellValue : 1.0;
  }

  /**
   * The physical value of a stored sample (microvolts for a voltage), the display offset removed.
   */
  public double toPhysical(int raw) {
    return toAbsolute(raw) - displayOffset;
  }

  /**
   * The physical value of a raw sample, or of a mean of raw samples, the display offset kept:
   * sensitivity and baseline applied to the stored value.
   */
  public double toAbsolute(double raw) {
    return (raw + rawOffset) * amplitudeUnit.scalingFactor() + baseline;
  }

  /** Sets what the reader subtracts from the stored values (unsigned 32-bit samples). */
  public void setRawOffset(double rawOffset) {
    this.rawOffset = rawOffset;
  }

  /**
   * The Channel Minimum or Maximum Value as a raw sample of the reader: shifted like the samples
   * when they are unsigned 32-bit values.
   */
  int storedToRaw(int stored) {
    return rawOffset == 0 ? stored : stored ^ Integer.MIN_VALUE;
  }

  /**
   * The displayed value of a physical value: millivolts for a voltage whose sensitivity is known
   * (microvolts when asked), unchanged otherwise.
   */
  public double toDisplay(double physical) {
    return voltage && calibrated && !microvolts ? physical / 1000 : physical;
  }

  public int getPosition() {
    return position;
  }

  public Lead getLead() {
    return lead;
  }
}
