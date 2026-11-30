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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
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
 * Reads a folder of neurophysiology and respiratory waveform objects (EEG, EMG, EOG, respiration,
 * body position) the way the viewer does: profile, channels, samples. The folder is given by the
 * system property {@code weasis.test.waveform.physio}; the test is skipped without it, the objects
 * being too large for the repository.
 */
@DisplayNameGeneration(ReplaceUnderscores.class)
class PhysioFilesTest {

  private static List<Path> files;

  @BeforeAll
  static void setUp() throws IOException {
    String dir = System.getProperty("weasis.test.waveform.physio"); // NON-NLS
    Assumptions.assumeTrue(dir != null && Files.isDirectory(Path.of(dir)), "no waveform folder");
    try (Stream<Path> s = Files.walk(Path.of(dir))) {
      files = s.filter(p -> p.toString().endsWith(".dcm")).sorted().toList(); // NON-NLS
    }
    Assumptions.assumeFalse(files.isEmpty(), "no waveform object");
    loadOpenCV();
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

  private static Attributes read(Path file) throws IOException {
    try (DicomInputStream in = new DicomInputStream(file.toFile())) {
      Attributes dataset = in.readDataset();
      // bulk data read in memory: the reader takes the samples from the dataset
      return dataset;
    }
  }

  @Test
  void every_object_is_routed_and_displayed_as_traces() throws IOException {
    Set<String> routed = new HashSet<>(Arrays.asList(new WaveElementFactory().getModalities()));
    Set<WaveProfile> seen = new HashSet<>();
    for (Path file : files) {
      Attributes dcm = read(file);
      if (!dcm.contains(Tag.WaveformSequence)) {
        continue; // an annotation report of the set
      }
      String modality = dcm.getString(Tag.Modality);
      assertTrue(routed.contains(modality), file + ": " + modality);
      WaveProfile profile = WaveProfile.of(dcm);
      // the profile comes from the SOP Class, and agrees with the Modality
      assertNotEquals(WaveProfile.ECG, profile, file.toString());
      assertEquals(WaveProfile.Layout.TRACE, profile.getLayout(), file.toString());
      assertFalse(profile.hasEcgTools(), file.toString());
      WaveProfile byModality = WaveProfile.of(null, modality);
      assertTrue(
          profile == byModality
              || profile == WaveProfile.SLEEP_EEG && byModality == WaveProfile.ROUTINE_EEG,
          file.toString());
      seen.add(profile);
    }
    assertTrue(seen.size() >= 5, "several kinds of recordings: " + seen);
  }

  @Test
  void every_multiplex_group_gives_named_channels_and_samples_in_their_range() throws Exception {
    for (Path file : files) {
      Attributes dcm = read(file);
      if (!dcm.contains(Tag.WaveformSequence)) {
        continue; // an annotation report of the set
      }
      WaveProfile profile = WaveProfile.of(dcm);
      Sequence groups = dcm.getSequence(Tag.WaveformSequence);
      assertNotNull(groups, file.toString());
      for (Attributes group : groups) {
        String where =
            file.getParent().getFileName() + " " + group.getString(Tag.MultiplexGroupLabel);
        Sequence definitions = group.getSequence(Tag.ChannelDefinitionSequence);
        int declared = group.getInt(Tag.NumberOfWaveformChannels, 0);
        assertEquals(declared, definitions.size(), where);
        try (WaveformWindowData data =
            new WaveformWindowData(WaveformReaders.open(group, UID.ExplicitVRLittleEndian))) {
          assertEquals(declared, data.getNbOfChannels(), where);
          assertEquals(
              group.getInt(Tag.NumberOfWaveformSamples, 0), data.getNbSamplesPerChannel(), where);
          Set<String> names = new HashSet<>();
          int[] range = new int[2];
          for (int i = 0; i < declared; i++) {
            Attributes definition = definitions.get(i);
            String title = ChannelDefinition.title(definition);
            assertNotNull(title, where);
            assertTrue(names.add(title), where + ": duplicate name " + title);
            ChannelDefinition channel = new ChannelDefinition(definition, i, title);
            channel.setMicrovolts(true);
            channel.setRawOffset(data.rawOffset());
            int count = Math.min(data.getNbSamplesPerChannel(), 200_000);
            data.rawMinMax(0, count, channel, range);
            double min = channel.toDisplay(channel.toAbsolute(range[0]));
            double max = channel.toDisplay(channel.toAbsolute(range[1]));
            assertTrue(max > min, where + " " + title + ": flat channel");
            if (channel.isCalibratedVoltage()) {
              assertEquals("µV", channel.getDisplayUnit(), where + " " + title);
              // scalp, eye and muscle potentials: microvolts to a few millivolts
              assertTrue(
                  max - min > 1 && max - min < 20_000, where + " " + title + ": " + (max - min));
            } else if (!channel.isCalibrated()) {
              assertEquals(WaveProfile.BODY_POSITION, profile, where + " " + title);
              assertTrue(range[0] >= 0 && range[1] <= 255, where + " " + title);
            }
          }
        }
      }
    }
  }
}
