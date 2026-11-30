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
import java.util.List;

/**
 * Several multiplex groups of one object as one set of channels on a common time axis: the highest
 * sampling frequency of the groups. A group sampled slower is not resampled: on reading, each
 * instant of the common axis takes the last sample its group holds at that time, so every value
 * shown is a stored one. A group that starts later (Multiplex Group Time Offset) or ends earlier
 * reads as its first or last sample outside its span.
 */
public class CompositeData implements WaveDataReadable {

  /**
   * One multiplex group.
   *
   * @param data its samples, closed with the composite
   * @param frequency its sampling frequency in Hz
   * @param offsetSeconds its start after the start of the acquisition, in seconds
   * @param channels its channels, positioned within the group
   */
  public record Part(
      WaveDataReadable data,
      double frequency,
      double offsetSeconds,
      List<ChannelDefinition> channels) {}

  private final List<Part> parts;
  private final List<ChannelDefinition> channels = new ArrayList<>();
  private final List<Part> partOf = new ArrayList<>();
  private final List<ChannelDefinition> sourceOf = new ArrayList<>();
  private final double frequency;
  private final int samples;

  public CompositeData(List<Part> parts) {
    this.parts = List.copyOf(parts);
    double fs = 0;
    double duration = 0;
    for (Part part : parts) {
      fs = Math.max(fs, part.frequency());
    }
    this.frequency = fs <= 0 ? 1 : fs;
    for (Part part : parts) {
      double f = part.frequency() <= 0 ? this.frequency : part.frequency();
      duration =
          Math.max(duration, part.offsetSeconds() + part.data().getNbSamplesPerChannel() / f);
      for (ChannelDefinition c : part.channels()) {
        channels.add(c.at(channels.size(), c.getTitle()));
        partOf.add(part);
        sourceOf.add(c);
      }
    }
    this.samples = (int) Math.min(Integer.MAX_VALUE, Math.round(duration * this.frequency));
  }

  /** The channels of every group, in the order of the groups. */
  public List<ChannelDefinition> getChannels() {
    return channels;
  }

  /** The sampling frequency of the common time axis: the highest of the groups. */
  public double getSamplingFrequency() {
    return frequency;
  }

  private int index(ChannelDefinition channel) {
    int position = channel.getPosition();
    return position >= 0 && position < channels.size() ? position : -1;
  }

  /** The sample of a group read at a sample of the common axis, within the group. */
  static int sourceIndex(long index, double commonFs, Part part) {
    double f = part.frequency() <= 0 ? commonFs : part.frequency();
    // 1e-9: an instant that falls on a sample of the group must not round below it
    long source = (long) Math.floor((index / commonFs - part.offsetSeconds()) * f + 1e-9);
    int last = part.data().getNbSamplesPerChannel() - 1;
    return (int) Math.max(0, Math.min(last, source));
  }

  private static boolean sameAxis(Part part, double commonFs) {
    return part.offsetSeconds() == 0 && (part.frequency() <= 0 || part.frequency() == commonFs);
  }

  @Override
  public int getNbOfChannels() {
    return channels.size();
  }

  @Override
  public int getNbSamplesPerChannel() {
    return samples;
  }

  @Override
  public double getSample(int index, ChannelDefinition channel) {
    return channel.toAbsolute(getRawSample(index, channel));
  }

  @Override
  public int getRawSample(int index, ChannelDefinition channel) {
    int k = index(channel);
    if (k < 0 || index < 0 || index >= samples) {
      return 0;
    }
    Part part = partOf.get(k);
    return part.data().getRawSample(sourceIndex(index, frequency, part), sourceOf.get(k));
  }

  @Override
  public void readRaw(int start, int count, ChannelDefinition channel, int[] out) {
    int k = index(channel);
    if (k < 0 || count <= 0) {
      java.util.Arrays.fill(out, 0, Math.max(0, count), 0);
      return;
    }
    Part part = partOf.get(k);
    ChannelDefinition source = sourceOf.get(k);
    if (sameAxis(part, frequency)) {
      part.data().readRaw(start, count, source, out);
      return;
    }
    int first = sourceIndex(Math.max(0, start), frequency, part);
    int last = sourceIndex(Math.max(0, (long) start + count - 1), frequency, part);
    int[] raw = new int[last - first + 1];
    part.data().readRaw(first, raw.length, source, raw);
    for (int i = 0; i < count; i++) {
      long index = (long) start + i;
      out[i] = index < 0 || index >= samples ? 0 : raw[sourceIndex(index, frequency, part) - first];
    }
  }

  /** The range of a group covering a range of the common axis: {first, count}. */
  private int[] sourceRange(int start, int count, Part part) {
    int first = sourceIndex(Math.max(0, start), frequency, part);
    int last =
        sourceIndex(Math.max(0, Math.min(samples - 1L, (long) start + count - 1)), frequency, part);
    return new int[] {first, Math.max(1, last - first + 1)};
  }

  @Override
  public void rawMinMax(int start, int count, ChannelDefinition channel, int[] out) {
    int k = index(channel);
    if (k < 0 || count <= 0 || start >= samples || (long) start + count <= 0) {
      out[0] = 0;
      out[1] = 0;
      return;
    }
    int[] range = sourceRange(start, count, partOf.get(k));
    partOf.get(k).data().rawMinMax(range[0], range[1], sourceOf.get(k), out);
  }

  @Override
  public double rawMean(int start, int count, ChannelDefinition channel) {
    int k = index(channel);
    if (k < 0 || count <= 0 || start >= samples || (long) start + count <= 0) {
      return 0;
    }
    int[] range = sourceRange(start, count, partOf.get(k));
    return partOf.get(k).data().rawMean(range[0], range[1], sourceOf.get(k));
  }

  /** The coarsest summary of the groups in samples of the common axis, 0 when one has none. */
  @Override
  public int summaryBlock(int start, int count) {
    int block = 0;
    for (Part part : parts) {
      int[] range = sourceRange(start, count, part);
      int b = part.data().summaryBlock(range[0], range[1]);
      if (b <= 0) {
        return 0;
      }
      double f = part.frequency() <= 0 ? frequency : part.frequency();
      block = Math.max(block, (int) Math.ceil(b * frequency / f));
    }
    return block;
  }

  @Override
  public void summaryMinMax(int start, int count, ChannelDefinition channel, int[] out) {
    int k = index(channel);
    if (k < 0 || count <= 0 || start >= samples || (long) start + count <= 0) {
      out[0] = 0;
      out[1] = 0;
      return;
    }
    int[] range = sourceRange(start, count, partOf.get(k));
    partOf.get(k).data().summaryMinMax(range[0], range[1], sourceOf.get(k), out);
  }

  @Override
  public void prefetch(int start, int count) {
    if (count <= 0 || start >= samples) {
      return;
    }
    for (Part part : parts) {
      int[] range = sourceRange(start, count, part);
      part.data().prefetch(range[0], range[1]);
    }
  }

  @Override
  public void close() {
    for (Part part : parts) {
      part.data().close();
    }
  }
}
