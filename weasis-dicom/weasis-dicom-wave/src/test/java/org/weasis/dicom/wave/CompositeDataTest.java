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

import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

/** Several multiplex groups on a common time axis. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class CompositeDataTest {

  /** A group whose channel {@code c} holds the stored value {@code 1000 * (c + 1) + index}. */
  private static WaveDataReadable ramp(int channels, int samples) {
    return new WaveDataReadable() {
      @Override
      public double getSample(int index, ChannelDefinition channel) {
        return channel.toAbsolute(getRawSample(index, channel));
      }

      @Override
      public int getRawSample(int index, ChannelDefinition channel) {
        return index < 0 || index >= samples ? 0 : 1000 * (channel.getPosition() + 1) + index;
      }

      @Override
      public void rawMinMax(int start, int count, ChannelDefinition channel, int[] out) {
        int first = Math.max(0, start);
        int last = Math.min(samples - 1, start + count - 1);
        out[0] = getRawSample(first, channel);
        out[1] = getRawSample(last, channel);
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

  private static CompositeData sleep() {
    // 10 s of EEG at 256 Hz (two channels), EOG at 128 Hz, EMG at 512 Hz
    List<ChannelDefinition> eeg =
        List.of(
            MontageTest.channel("C3-A2", 0, ChannelType.EEG, "A2"),
            MontageTest.channel("C4-A1", 1, ChannelType.EEG, "A1"));
    List<ChannelDefinition> eog = List.of(MontageTest.channel("E1", 0, ChannelType.EOG, null));
    List<ChannelDefinition> emg = List.of(MontageTest.channel("Chin", 0, ChannelType.EMG, null));
    eog.get(0).setGroup(1);
    emg.get(0).setGroup(2);
    return new CompositeData(
        List.of(
            new CompositeData.Part(ramp(2, 2560), 256, 0, eeg),
            new CompositeData.Part(ramp(1, 1280), 128, 0, eog),
            new CompositeData.Part(ramp(1, 5120), 512, 0, emg)));
  }

  @Test
  void the_groups_share_the_fastest_time_axis() {
    CompositeData data = sleep();
    assertEquals(512, data.getSamplingFrequency());
    assertEquals(5120, data.getNbSamplesPerChannel());
    assertEquals(4, data.getNbOfChannels());
    List<ChannelDefinition> channels = data.getChannels();
    assertEquals(
        List.of("C3-A2", "C4-A1", "E1", "Chin"),
        channels.stream().map(ChannelDefinition::getTitle).toList());
    // rows are numbered over the groups; each channel remembers its group and its place in it
    assertEquals(2, channels.get(2).getPosition());
    assertEquals(0, channels.get(2).getRecordedPosition());
    assertEquals(1, channels.get(2).getGroup());
    assertEquals(1, channels.get(1).getRecordedPosition());
    assertEquals(ChannelType.EMG, channels.get(3).getType());
  }

  @Test
  void a_slower_group_gives_its_stored_samples_held_until_the_next_one() {
    CompositeData data = sleep();
    List<ChannelDefinition> c = data.getChannels();
    // the fastest group is read as it is
    assertEquals(1000 + 777, data.getRawSample(777, c.get(3)));
    // 256 Hz on a 512 Hz axis: each sample twice; 128 Hz: four times
    assertEquals(2000 + 5, data.getRawSample(10, c.get(1)));
    assertEquals(2000 + 5, data.getRawSample(11, c.get(1)));
    assertEquals(2000 + 6, data.getRawSample(12, c.get(1)));
    int[] out = new int[9];
    data.readRaw(8, 9, c.get(2), out);
    assertArrayEquals(new int[] {1002, 1002, 1002, 1002, 1003, 1003, 1003, 1003, 1004}, out);
    // beyond the recording: 0, as for a single group
    data.readRaw(5118, 4, c.get(2), out);
    assertArrayEquals(new int[] {1000 + 1279, 1000 + 1279, 0, 0}, java.util.Arrays.copyOf(out, 4));
    assertEquals(0, data.getRawSample(5120, c.get(0)));
  }

  @Test
  void ranges_are_measured_on_the_samples_of_the_group() {
    CompositeData data = sleep();
    ChannelDefinition eog = data.getChannels().get(2);
    int[] range = new int[2];
    // one second from 2 s on the common axis: samples 256 to 383 of the 128 Hz group
    data.rawMinMax(1024, 512, eog, range);
    assertArrayEquals(new int[] {1256, 1383}, range);
    data.rawMinMax(6000, 10, eog, range);
    assertArrayEquals(new int[] {0, 0}, range);
    assertEquals(0, data.summaryBlock(0, 5120), "no summary in these groups");
  }

  @Test
  void a_group_that_starts_later_is_shifted_on_the_axis() {
    List<ChannelDefinition> a = List.of(MontageTest.channel("A", 0, ChannelType.EEG, null));
    List<ChannelDefinition> b = List.of(MontageTest.channel("B", 0, ChannelType.EEG, null));
    CompositeData data =
        new CompositeData(
            List.of(
                new CompositeData.Part(ramp(1, 1000), 100, 0, a),
                new CompositeData.Part(ramp(1, 1000), 100, 2.5, b)));
    assertEquals(1250, data.getNbSamplesPerChannel(), "10 s from 2.5 s");
    ChannelDefinition late = data.getChannels().get(1);
    assertEquals(1000, data.getRawSample(100, late), "before its start: its first sample");
    assertEquals(1000, data.getRawSample(250, late));
    assertEquals(1000 + 50, data.getRawSample(300, late));
    assertEquals(1000 + 999, data.getRawSample(1249, late));
  }

  @Test
  void pages_and_epochs_are_numbered_from_one() {
    assertArrayEquals(new int[] {1, 120}, WaveView.pageOf(0, 30, 3600));
    assertArrayEquals(new int[] {2, 120}, WaveView.pageOf(30, 30, 3600));
    assertArrayEquals(new int[] {2, 120}, WaveView.pageOf(59.9, 30, 3600));
    assertArrayEquals(new int[] {120, 120}, WaveView.pageOf(3599, 30, 3600));
    assertArrayEquals(new int[] {7, 7}, WaveView.pageOf(65, 10, 61), "a last short page");
    assertEquals("0:02.1", WaveEvent.clock(2.1));
    assertEquals("1:00:30.0", WaveEvent.clock(3630));
  }
}
