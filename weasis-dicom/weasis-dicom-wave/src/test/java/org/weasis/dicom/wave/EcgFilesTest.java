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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.io.DicomInputStream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.waveform.WaveformReaders;
import org.weasis.opencv.natives.NativeLibrary;

/**
 * Reads real ECG, hemodynamic and electrophysiology objects the way the viewer does: profile,
 * leads, samples, heart rate. The folder is given by the system property {@code
 * weasis.test.waveform.ecg}; with {@code weasis.test.waveform.t261}, the folder of their T.261
 * copies, the lossless copies are compared sample by sample with their sources. Both tests are
 * skipped without their folder, the objects not being in the repository.
 */
@DisplayNameGeneration(ReplaceUnderscores.class)
class EcgFilesTest {

  /** A waveform object read whole, with the transfer syntax of its file. */
  record Loaded(Path file, Attributes dataset, String transferSyntax) {}

  private static Path root;
  private static List<Path> files;

  @BeforeAll
  static void setUp() throws IOException {
    String dir = System.getProperty("weasis.test.waveform.ecg"); // NON-NLS
    Assumptions.assumeTrue(dir != null && Files.isDirectory(Path.of(dir)), "no ECG folder");
    root = Path.of(dir);
    files = dicomFiles(root);
    Assumptions.assumeFalse(files.isEmpty(), "no file");
    loadOpenCV();
  }

  private static List<Path> dicomFiles(Path folder) throws IOException {
    try (Stream<Path> s = Files.walk(folder)) {
      return s.filter(Files::isRegularFile)
          .filter(p -> p.toString().toLowerCase().endsWith(".dcm")) // NON-NLS
          .sorted()
          .toList();
    }
  }

  private static void loadOpenCV() {
    try {
      NativeLibrary.loadLibraryFromLibraryName();
      return;
    } catch (UnsatisfiedLinkError e) {
      // fall through to the sibling module
    }
    String arch = System.getProperty("os.arch");
    String cpu = "amd64".equals(arch) ? "x86-64" : "aarch64".equals(arch) ? "aarch64" : null;
    Path lib =
        cpu == null
            ? null
            : Path.of("..", "..", "weasis-opencv", "weasis-opencv-core-linux-" + cpu)
                .resolve(Path.of("target", "classes", "natives", "libopencv_java.so"));
    Assumptions.assumeTrue(
        lib != null && Files.isRegularFile(lib), "OpenCV native library not available");
    NativeLibrary.loadLibraryFromAbsolutePath(lib);
  }

  /** The object of a file, or null when the file is not a DICOM waveform. */
  private static Loaded read(Path file) {
    try (DicomInputStream in = new DicomInputStream(file.toFile())) {
      Attributes dataset = in.readDataset();
      if (!dataset.contains(Tag.WaveformSequence)) {
        return null;
      }
      String syntax = in.getTransferSyntax();
      return new Loaded(file, dataset, syntax == null ? UID.ExplicitVRLittleEndian : syntax);
    } catch (IOException | RuntimeException e) {
      return null;
    }
  }

  private static int[][] samples(Attributes group, String transferSyntax) throws Exception {
    Sequence definitions = group.getSequence(Tag.ChannelDefinitionSequence);
    try (WaveformWindowData data =
        new WaveformWindowData(WaveformReaders.open(group, transferSyntax))) {
      int channels = data.getNbOfChannels();
      int count = data.getNbSamplesPerChannel();
      int[][] all = new int[channels][count];
      for (int i = 0; i < channels; i++) {
        ChannelDefinition channel = new ChannelDefinition(definitions.get(i), i);
        channel.setRawOffset(data.rawOffset());
        data.readRaw(0, count, channel, all[i]);
      }
      return all;
    }
  }

  @Test
  void every_object_gets_a_cardiac_profile_named_leads_and_samples() throws Exception {
    Set<WaveProfile> seen = new HashSet<>();
    int objects = 0;
    int twelveLead = 0;
    for (Path file : files) {
      Loaded loaded = read(file);
      if (loaded == null) {
        continue;
      }
      Attributes dcm = loaded.dataset();
      String where = root.relativize(file).toString();
      WaveProfile profile = WaveProfile.of(dcm);
      String modality = dcm.getString(Tag.Modality);
      if (!List.of("ECG", "HD", "EPS").contains(modality)) { // NON-NLS
        continue;
      }
      assertTrue(profile.hasEcgTools(), where + ": " + profile);
      assertEquals(WaveProfile.Layout.PAPER, profile.getLayout(), where);
      seen.add(profile);
      objects++;
      for (Attributes group : dcm.getSequence(Tag.WaveformSequence)) {
        Sequence definitions = group.getSequence(Tag.ChannelDefinitionSequence);
        assertNotNull(definitions, where);
        double frequency = group.getDouble(Tag.SamplingFrequency, 0);
        assertTrue(frequency > 0, where);
        try (WaveformWindowData data =
            new WaveformWindowData(WaveformReaders.open(group, loaded.transferSyntax()))) {
          assertEquals(
              group.getInt(Tag.NumberOfWaveformSamples, 0), data.getNbSamplesPerChannel(), where);
          int channels = Math.min(definitions.size(), data.getNbOfChannels());
          assertTrue(channels > 0, where);
          Set<Lead> leads = new HashSet<>();
          ChannelDefinition leadII = null;
          int[] range = new int[2];
          for (int i = 0; i < channels; i++) {
            ChannelDefinition channel = new ChannelDefinition(definitions.get(i), i);
            channel.setRawOffset(data.rawOffset());
            assertNotNull(channel.getLead(), where);
            assertTrue(!channel.getTitle().isBlank(), where + ": channel " + i + " has no name");
            leads.add(channel.getLead());
            if (Lead.II.equals(channel.getLead())) {
              leadII = channel;
            }
            data.rawMinMax(0, data.getNbSamplesPerChannel(), channel, range);
            assertTrue(range[1] >= range[0], where);
            if (channel.isCalibratedVoltage()) {
              // an ECG lead stays within a few tens of millivolts around its level
              double span =
                  channel.toDisplay(channel.toAbsolute(range[1]))
                      - channel.toDisplay(channel.toAbsolute(range[0]));
              assertTrue(span >= 0 && span < 200, where + " " + channel.getTitle() + ": " + span);
            }
          }
          if (UID.TwelveLeadECGWaveformStorage.equals(dcm.getString(Tag.SOPClassUID))
              && channels == 12) {
            // The twelve leads are recognized whatever the coding scheme, so the formats apply
            if (leads.containsAll(List.of(Lead.DEFAULT_12LEAD))) {
              twelveLead++;
            }
          }
          int count = data.getNbSamplesPerChannel();
          if (leadII != null && leadII.isVoltage() && frequency >= 50 && count >= 5 * frequency) {
            int n = (int) Math.min(count, 60 * frequency);
            int[] raw = new int[n];
            data.readRaw(0, n, leadII, raw);
            double[] signal = new double[n];
            for (int i = 0; i < n; i++) {
              signal[i] = leadII.toPhysical(raw[i]);
            }
            int fs = (int) Math.round(frequency);
            new SignalFilter(true, 40, 0).apply(signal, n, fs);
            Double rate = HeartRate.estimate(signal, fs);
            assertTrue(rate == null || (rate >= 20 && rate <= 300), where + ": " + rate);
          }
        }
      }
    }
    assertTrue(objects > 0, "no cardiac waveform under " + root);
    assertTrue(seen.contains(WaveProfile.ECG), seen.toString());
    assertTrue(twelveLead > 0, "no 12-lead ECG with its twelve leads recognized");
  }

  @Test
  void a_lossless_t261_copy_reads_as_its_source() throws Exception {
    String dir = System.getProperty("weasis.test.waveform.t261"); // NON-NLS
    Assumptions.assumeTrue(dir != null && Files.isDirectory(Path.of(dir)), "no T.261 folder");
    // The sources by SOP Instance UID
    Map<String, Loaded> sources = new HashMap<>();
    for (Path file : files) {
      Loaded loaded = read(file);
      if (loaded != null && loaded.dataset().getString(Tag.SOPInstanceUID) != null) {
        sources.putIfAbsent(loaded.dataset().getString(Tag.SOPInstanceUID), loaded);
      }
    }
    List<String> compared = new ArrayList<>();
    for (Path file : dicomFiles(Path.of(dir))) {
      if (!file.getFileName().toString().contains("lossless")) { // NON-NLS
        continue;
      }
      Loaded copy = read(file);
      if (copy == null) {
        continue;
      }
      Loaded source = sources.get(copy.dataset().getString(Tag.SOPInstanceUID));
      if (source == null || source.transferSyntax().equals(copy.transferSyntax())) {
        continue;
      }
      Sequence a = source.dataset().getSequence(Tag.WaveformSequence);
      Sequence b = copy.dataset().getSequence(Tag.WaveformSequence);
      assertEquals(a.size(), b.size(), file.toString());
      for (int g = 0; g < a.size(); g++) {
        int[][] native0 = samples(a.get(g), source.transferSyntax());
        int[][] decoded = samples(b.get(g), copy.transferSyntax());
        assertEquals(native0.length, decoded.length, file.toString());
        for (int c = 0; c < native0.length; c++) {
          assertArrayEquals(native0[c], decoded[c], file + " group " + g + " channel " + c);
        }
      }
      compared.add(file.getFileName().toString());
    }
    assertTrue(!compared.isEmpty(), "no lossless copy matched a source by SOP Instance UID");
  }
}
