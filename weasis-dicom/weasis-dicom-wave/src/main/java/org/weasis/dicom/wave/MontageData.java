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
 * The rows of a montage as channels: a row that is one channel as recorded reads that channel, any
 * other row is computed on reading as the weighted sum of its recorded channels, in microvolts, and
 * given as raw samples of {@link #MICROVOLTS_PER_RAW}. Nothing is stored: the recording stays the
 * only data, as wide as it was read.
 */
public class MontageData implements WaveDataReadable {

  /** Microvolts of one raw unit of a computed row: 0.01 µV, a range of ±21 V. */
  public static final double MICROVOLTS_PER_RAW = 0.01;

  private static final int CHUNK = 1 << 16;

  private final WaveDataReadable base;
  private final List<Montage.Resolved> rows;
  private final List<ChannelDefinition> channels = new ArrayList<>();
  private final boolean allRecorded;

  /**
   * @param base the recording, closed with this data
   * @param rows the rows resolved against the channels of the recording
   */
  public MontageData(WaveDataReadable base, List<Montage.Resolved> rows) {
    this.base = base;
    this.rows = List.copyOf(rows);
    boolean recorded = true;
    java.util.Set<String> titles = new java.util.HashSet<>();
    for (int i = 0; i < rows.size(); i++) {
      Montage.Resolved row = rows.get(i);
      String title = row.row().title();
      for (int n = 2; !titles.add(title.toUpperCase()); n++) {
        title = row.row().title() + " (" + n + ")";
      }
      ChannelDefinition channel;
      if (row.isRecorded()) {
        channel = row.channels().get(0).at(i, title);
      } else {
        channel = ChannelDefinition.derived(title, i, MICROVOLTS_PER_RAW, row.channels());
        channel.setType(row.channels().get(0).getType());
        recorded = false;
      }
      if (row.row().type() != null) {
        channel.setType(row.row().type());
      }
      channels.add(channel);
    }
    this.allRecorded = recorded;
  }

  /** The channels of the rows, in order: what the viewer displays in place of the recording. */
  public List<ChannelDefinition> getChannels() {
    return channels;
  }

  private Montage.Resolved row(ChannelDefinition channel) {
    int position = channel.getPosition();
    return position >= 0 && position < rows.size() ? rows.get(position) : null;
  }

  @Override
  public int getNbOfChannels() {
    return rows.size();
  }

  @Override
  public int getNbSamplesPerChannel() {
    return base.getNbSamplesPerChannel();
  }

  @Override
  public double getSample(int index, ChannelDefinition channel) {
    return channel.toAbsolute(getRawSample(index, channel));
  }

  @Override
  public int getRawSample(int index, ChannelDefinition channel) {
    int[] one = new int[1];
    readRaw(index, 1, channel, one);
    return one[0];
  }

  @Override
  public void readRaw(int start, int count, ChannelDefinition channel, int[] out) {
    Montage.Resolved row = row(channel);
    if (row == null || count <= 0) {
      java.util.Arrays.fill(out, 0, Math.max(0, count), 0);
      return;
    }
    if (row.isRecorded()) {
      base.readRaw(start, count, row.channels().get(0), out);
      return;
    }
    double[] sum = new double[count];
    int[] raw = new int[count];
    for (int k = 0; k < row.channels().size(); k++) {
      ChannelDefinition source = row.channels().get(k);
      double weight = row.weights()[k];
      base.readRaw(start, count, source, raw);
      for (int i = 0; i < count; i++) {
        sum[i] += weight * source.toAbsolute(raw[i]);
      }
    }
    for (int i = 0; i < count; i++) {
      double value = Math.rint(sum[i] / MICROVOLTS_PER_RAW);
      out[i] = (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, value));
    }
  }

  @Override
  public void rawMinMax(int start, int count, ChannelDefinition channel, int[] out) {
    Montage.Resolved row = row(channel);
    if (row != null && row.isRecorded()) {
      base.rawMinMax(start, count, row.channels().get(0), out);
      return;
    }
    int first = Math.max(0, start);
    int last = (int) Math.min(getNbSamplesPerChannel() - 1L, (long) start + count - 1);
    int min = Integer.MAX_VALUE;
    int max = Integer.MIN_VALUE;
    int[] raw = new int[Math.max(1, Math.min(CHUNK, last - first + 1))];
    for (int position = first; position <= last; position += raw.length) {
      int n = Math.min(raw.length, last - position + 1);
      readRaw(position, n, channel, raw);
      for (int i = 0; i < n; i++) {
        min = Math.min(min, raw[i]);
        max = Math.max(max, raw[i]);
      }
    }
    out[0] = last < first ? 0 : min;
    out[1] = last < first ? 0 : max;
  }

  @Override
  public double rawMean(int start, int count, ChannelDefinition channel) {
    Montage.Resolved row = row(channel);
    if (row != null && row.isRecorded()) {
      return base.rawMean(start, count, row.channels().get(0));
    }
    int first = Math.max(0, start);
    int last = (int) Math.min(getNbSamplesPerChannel() - 1L, (long) start + count - 1);
    if (last < first) {
      return 0;
    }
    double sum = 0;
    int[] raw = new int[Math.min(CHUNK, last - first + 1)];
    for (int position = first; position <= last; position += raw.length) {
      int n = Math.min(raw.length, last - position + 1);
      readRaw(position, n, channel, raw);
      for (int i = 0; i < n; i++) {
        sum += raw[i];
      }
    }
    return sum / (last - first + 1);
  }

  /** The summary of the recording serves only when every row is a recorded channel. */
  @Override
  public int summaryBlock(int start, int count) {
    return allRecorded ? base.summaryBlock(start, count) : 0;
  }

  @Override
  public void summaryMinMax(int start, int count, ChannelDefinition channel, int[] out) {
    Montage.Resolved row = row(channel);
    if (row != null && row.isRecorded()) {
      base.summaryMinMax(start, count, row.channels().get(0), out);
    } else {
      rawMinMax(start, count, channel, out);
    }
  }

  @Override
  public void prefetch(int start, int count) {
    base.prefetch(start, count);
  }

  @Override
  public void close() {
    base.close();
  }
}
