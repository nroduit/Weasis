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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(ReplaceUnderscores.class)
class MontageTest {

  private static final String[] TEN_TWENTY = {
    "Fp1", "Fp2", "F7", "F3", "Fz", "F4", "F8", "T3", "C3", "Cz", "C4", "T4", "T5", "P3", "Pz",
    "P4", "T6", "O1", "O2", "A1", "A2"
  };

  /** A channel of 0.5 µV per stored unit; differential when a second electrode is given. */
  static ChannelDefinition channel(String name, int position, ChannelType type, String second) {
    Attributes dcm = new Attributes();
    Attributes source = new Attributes();
    source.setString(Tag.CodeValue, VR.SH, "7:" + position);
    source.setString(Tag.CodingSchemeDesignator, VR.SH, "MDC");
    source.setString(Tag.CodeMeaning, VR.LO, name);
    dcm.newSequence(Tag.ChannelSourceSequence, 1).add(source);
    if (second != null) {
      Attributes differential = new Attributes();
      differential.setString(Tag.CodeValue, VR.SH, "109006");
      differential.setString(Tag.CodingSchemeDesignator, VR.SH, "DCM");
      dcm.newSequence(Tag.ChannelSourceModifiersSequence, 2).add(differential);
    }
    dcm.setString(Tag.ChannelLabel, VR.SH, name);
    dcm.setDouble(Tag.ChannelSensitivity, VR.DS, 0.5);
    Attributes unit = new Attributes();
    unit.setString(Tag.CodeValue, VR.SH, "uV");
    dcm.newSequence(Tag.ChannelSensitivityUnitsSequence, 1).add(unit);
    ChannelDefinition channel = new ChannelDefinition(dcm, position, name);
    channel.setMicrovolts(true);
    channel.setType(type);
    return channel;
  }

  static List<ChannelDefinition> recording(String... names) {
    List<ChannelDefinition> channels = new ArrayList<>();
    for (String name : names) {
      channels.add(channel(name, channels.size(), ChannelType.EEG, null));
    }
    return channels;
  }

  /** A recording whose channel {@code c} holds the constant stored value {@code 100 * (c + 1)}. */
  static WaveDataReadable constant(int channels, int samples) {
    return new WaveDataReadable() {
      @Override
      public double getSample(int index, ChannelDefinition channel) {
        return channel.toAbsolute(getRawSample(index, channel));
      }

      @Override
      public int getRawSample(int index, ChannelDefinition channel) {
        return 100 * (channel.getPosition() + 1) + (index % 2);
      }

      @Override
      public void rawMinMax(int start, int count, ChannelDefinition channel, int[] out) {
        out[0] = 100 * (channel.getPosition() + 1);
        out[1] = out[0] + 1;
      }

      @Override
      public int getNbOfChannels() {
        return channels;
      }

      @Override
      public int getNbSamplesPerChannel() {
        return samples;
      }
    };
  }

  @Test
  void electrode_names_match_whatever_their_case_prefix_and_generation() {
    assertEquals("FP1", Montage.electrode("Fp1"));
    assertEquals("FP1", Montage.electrode("EEG Fp1-Ref"));
    assertEquals("T7", Montage.electrode("T3"));
    assertEquals("T7", Montage.electrode("t7"));
    assertEquals("P8", Montage.electrode("T6"));
    assertEquals("M1", Montage.electrode("A1"));
    assertEquals("", Montage.electrode(null));
  }

  @Test
  void the_double_banana_takes_the_pairs_the_recording_holds() {
    List<ChannelDefinition> channels = recording(TEN_TWENTY);
    Montage banana = Montage.bipolar("banana", Montage.DOUBLE_BANANA, channels);
    assertNotNull(banana);
    assertEquals(18, banana.rows().size());
    assertEquals("Fp1-F7", banana.rows().get(0).title());
    assertEquals("T6-O2", banana.rows().get(17).title());
    // the 10-10 names of the temporal electrodes serve as well
    String[] modern = TEN_TWENTY.clone();
    for (int i = 0; i < modern.length; i++) {
      modern[i] = modern[i].replace("T3", "T7").replace("T4", "T8").replace("T5", "P7");
    }
    Montage renamed = Montage.bipolar("banana", Montage.DOUBLE_BANANA, recording(modern));
    assertEquals(18, renamed.rows().size());
    assertEquals("F7-T7", renamed.rows().get(1).title());
    // too few of the electrodes: no such montage; the channels that are not EEG stay as recorded
    assertNull(Montage.bipolar("banana", Montage.DOUBLE_BANANA, recording("Fp1", "F7", "Cz")));
    channels.add(channel("ECG", channels.size(), ChannelType.ECG, null));
    Montage withEcg = Montage.bipolar("banana", Montage.DOUBLE_BANANA, channels);
    assertEquals(19, withEcg.rows().size());
    assertNull(withEcg.rows().get(18).reference());
    assertEquals(20, Montage.bipolar("t", Montage.TRANSVERSE, recording(TEN_TWENTY)).rows().size());
  }

  @Test
  void montages_apply_to_referential_recordings_only() {
    assertTrue(Montage.isReferential(recording("Fp1", "F7", "Cz")));
    assertFalse(Montage.isReferential(recording("Fp1")));
    List<ChannelDefinition> bipolar = new ArrayList<>();
    bipolar.add(channel("Fp1-F7", 0, ChannelType.EEG, "F7"));
    bipolar.add(channel("F7-T3", 1, ChannelType.EEG, "T3"));
    assertFalse(Montage.isReferential(bipolar));
    assertTrue(bipolar.get(0).isDifferential());
  }

  @Test
  void a_bipolar_row_is_the_difference_of_its_two_channels_in_microvolts() {
    List<ChannelDefinition> channels = recording("Fp1", "F7", "T3");
    // stored 100, 200, 300 at 0.5 µV: 50, 100, 150 µV
    WaveDataReadable base = constant(3, 1000);
    Montage montage =
        new Montage(
            "m",
            List.of(
                new Montage.Row("F7", "Fp1"),
                new Montage.Row("T3", null),
                new Montage.Row("x", "missing"),
                new Montage.Row("Fp1", "Fp1")));
    List<Montage.Resolved> rows = montage.resolve(channels, Set.of());
    assertEquals(2, rows.size(), "rows of unknown electrodes and null rows are skipped");
    MontageData data = new MontageData(base, rows);
    List<ChannelDefinition> shown = data.getChannels();
    assertEquals("F7-Fp1", shown.get(0).getTitle());
    assertEquals("T3", shown.get(1).getTitle());
    assertEquals(1000, data.getNbSamplesPerChannel());
    assertEquals(2, data.getNbOfChannels());
    // F7 - Fp1 = 100 - 50 = 50 µV at even samples
    assertEquals(
        50,
        shown.get(0).toDisplay(shown.get(0).toPhysical(data.getRawSample(0, shown.get(0)))),
        1e-9);
    assertEquals("µV", shown.get(0).getDisplayUnit());
    assertTrue(shown.get(0).isDifferential());
    assertEquals(2, shown.get(0).getSources().size());
    // the recorded channel keeps its samples and its recorded position on its new row
    assertEquals(300, data.getRawSample(0, shown.get(1)));
    assertEquals(2, shown.get(1).getRecordedPosition());
    assertEquals(1, shown.get(1).getPosition());
    int[] range = new int[2];
    data.rawMinMax(0, 1000, shown.get(0), range);
    assertEquals(range[0], range[1], "the alternation of both channels cancels");
    data.rawMinMax(0, 1000, shown.get(1), range);
    assertEquals(300, range[0]);
    assertEquals(50 / MontageData.MICROVOLTS_PER_RAW, data.rawMean(0, 1000, shown.get(0)), 1e-6);
  }

  @Test
  void the_average_reference_leaves_out_the_bad_channels() {
    List<ChannelDefinition> channels = recording("Fp1", "F7", "T3", "Cz");
    channels.add(channel("ECG", 4, ChannelType.ECG, null));
    WaveDataReadable base = constant(5, 100); // 50, 100, 150, 200 µV and the ECG
    Montage average = Montage.average("avg", channels);
    assertEquals(5, average.rows().size());
    MontageData all = new MontageData(base, average.resolve(channels, Set.of()));
    ChannelDefinition fp1 = all.getChannels().get(0);
    // mean of the four EEG channels: 125 µV
    assertEquals(50 - 125, fp1.toDisplay(fp1.toPhysical(all.getRawSample(0, fp1))), 1e-9);
    assertEquals("Fp1-AVG", fp1.getTitle());
    // the ECG is not referenced to the EEG average
    assertEquals(500, all.getRawSample(0, all.getChannels().get(4)));
    // Cz marked bad: mean of 50, 100, 150 = 100 µV, and the row of Cz is flagged
    List<Montage.Resolved> rows = average.resolve(channels, Set.of("CZ"));
    MontageData good = new MontageData(base, rows);
    fp1 = good.getChannels().get(0);
    assertEquals(50 - 100, fp1.toDisplay(fp1.toPhysical(good.getRawSample(0, fp1))), 1e-9);
    assertTrue(rows.get(3).bad());
    assertFalse(rows.get(0).bad());
  }

  @Test
  void a_row_may_set_the_type_of_its_channel() {
    List<ChannelDefinition> channels = recording("Fp1", "F7");
    Montage montage =
        new Montage("m", List.of(new Montage.Row("eye", "Fp1", "F7", ChannelType.EOG, "#C81E1E")));
    MontageData data = new MontageData(constant(2, 10), montage.resolve(channels, Set.of()));
    assertEquals(ChannelType.EOG, data.getChannels().get(0).getType());
    assertEquals("eye", data.getChannels().get(0).getTitle());
  }

  @Test
  void montages_are_kept_as_json() {
    Montage montage =
        new Montage(
            "My montage",
            List.of(
                new Montage.Row("eye", "Fp1", "F7", ChannelType.EOG, "#C81E1E"),
                new Montage.Row("Cz", Montage.AVERAGE),
                new Montage.Row("O1", null)));
    String json = MontageStore.toJson(List.of(montage));
    List<Montage> read = MontageStore.fromJson(json);
    assertEquals(List.of(montage), read);
    assertTrue(json.contains("\"reference\": \"AVG\"") || json.contains("\"reference\":\"AVG\""));
  }

  @Test
  void cartool_montage_files_are_read_and_written() {
    String text = "MT01\nFp1\tF7\nF7 T3 mid\nCz\n\nA B C D\n";
    Montage montage = Montage.fromCartool("file", text);
    assertEquals(3, montage.rows().size(), "empty lines and lines of four fields are ignored");
    assertEquals(new Montage.Row("Fp1", "F7"), montage.rows().get(0));
    assertEquals("mid", montage.rows().get(1).title());
    assertNull(montage.rows().get(2).reference());
    assertEquals("MT01\nFp1\tF7\nF7\tT3\tmid\nCz\n", montage.toCartool());
    assertThrows(IllegalArgumentException.class, () -> Montage.fromCartool("x", "Fp1 F7\n"));
    // no average reference in a Cartool file: the electrode alone
    Montage average = new Montage("a", List.of(new Montage.Row("Cz", Montage.AVERAGE)));
    assertEquals("MT01\nCz\n", average.toCartool());
  }

  @Test
  void anywave_montage_files_are_read_and_written() {
    String xml =
        "<!DOCTYPE AnyWaveMontage>\n<Montage>\n"
            + "\t<Channel name=\"FP2\">\n\t\t<type>EEG</type>\n\t\t<reference></reference>\n"
            + "\t\t<color>darkblue</color>\n\t</Channel>\n"
            + "  <Channel name=\"C3\">\n    <type>seeg</type>\n    <reference>Cz</reference>\n"
            + "    <color>black</color>\n"
            + "    <filters highPass=\"1\" lowPass=\"70\" notch=\"50\"/>\n  </Channel>\n"
            + "  <Channel name=\"Trig\"><type>Trigger</type></Channel>\n"
            + "</Montage>\n";
    assertTrue(Montage.isAnyWave(xml));
    assertFalse(Montage.isAnyWave("MT01\nFp1 F7\n"));
    Montage montage = Montage.fromFile("file", xml);
    assertEquals(3, montage.rows().size());
    assertEquals(
        new Montage.Row(null, "FP2", null, ChannelType.EEG, "#00008B"), montage.rows().get(0));
    assertEquals(new Montage.Row(null, "C3", "Cz", ChannelType.SEEG, null), montage.rows().get(1));
    assertEquals(ChannelType.OTHER, montage.rows().get(2).type());
    assertNull(montage.rows().get(2).reference());

    String written =
        montage.toAnyWave(
            row -> row.type() == ChannelType.EEG ? SignalFilter.band(0.5, 70, 50) : null);
    assertTrue(written.startsWith("<!DOCTYPE AnyWaveMontage>\n<Montage>\n"), written);
    assertTrue(written.contains("<Channel name=\"FP2\">"), written);
    assertTrue(written.contains("<reference></reference>"), written);
    assertTrue(written.contains("<color>darkblue</color>"), written);
    assertTrue(
        written.contains("<filters highPass=\"0.5\" lowPass=\"70\" notch=\"50\"/>"), written);
    assertTrue(written.contains("<filters highPass=\"-1\" lowPass=\"-1\" notch=\"0\"/>"), written);
    assertTrue(written.contains("<type>Other</type>"), written);
    // what is written is read back the same
    assertEquals(montage, Montage.fromAnyWave("file", written));
    // an average reference has no form in AnyWave: the channel as recorded; names are escaped
    Montage average = new Montage("a", List.of(new Montage.Row("A&B", Montage.AVERAGE)));
    String text = average.toAnyWave(null);
    assertTrue(text.contains("name=\"A&amp;B\""), text);
    assertNull(Montage.fromAnyWave("a", text).rows().get(0).reference());
    assertEquals("A&B", Montage.fromAnyWave("a", text).rows().get(0).active());
    assertThrows(IllegalArgumentException.class, () -> Montage.fromAnyWave("x", "<Other/>"));
    assertThrows(IllegalArgumentException.class, () -> Montage.fromAnyWave("x", "<Montage>"));
    assertThrows(
        IllegalArgumentException.class,
        () -> Montage.fromAnyWave("x", "<Montage><Channel/></Montage>"));
    // the Cartool sample of the same tools: pairs with a stray trailing tab
    Montage cartool = Montage.fromFile("c", "MT01\nFP2\tF8\nC3\tP3\t\nCz\tPz\n");
    assertEquals(3, cartool.rows().size());
    assertEquals(new Montage.Row("C3", "P3"), cartool.rows().get(1));
  }

  @Test
  void the_editor_cells_give_the_row_back() {
    Montage.Row row = new Montage.Row("eye", "Fp1", "F7", ChannelType.EOG, "#C81E1E");
    Object[] cells = MontageEditor.toCells(row, "(rec)", "(default)");
    assertEquals("red", cells[4]);
    assertEquals(row, MontageEditor.toRow(cells, "(rec)"));
    Montage.Row plain = new Montage.Row("Cz", null);
    assertEquals(plain, MontageEditor.toRow(MontageEditor.toCells(plain, "(rec)", "(d)"), "(rec)"));
    assertNull(MontageEditor.toRow(new Object[] {"", " ", "", "", ""}, "(rec)"));
    // a color of an imported file that the list does not name is kept
    Montage.Row imported = new Montage.Row(null, "Cz", null, null, "#00008B");
    assertEquals(
        imported, MontageEditor.toRow(MontageEditor.toCells(imported, "(rec)", "(d)"), "(rec)"));
  }
}
