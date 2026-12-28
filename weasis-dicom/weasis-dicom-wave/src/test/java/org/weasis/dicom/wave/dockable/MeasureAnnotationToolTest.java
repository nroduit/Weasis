/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wave.dockable;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.stream.Stream;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.wave.ChannelDefinition;

@DisplayNameGeneration(ReplaceUnderscores.class)
class MeasureAnnotationToolTest {

  private static Attributes ecg(String... leads) {
    Attributes group = new Attributes();
    Sequence channels = group.newSequence(Tag.ChannelDefinitionSequence, leads.length);
    for (String lead : leads) {
      Attributes source = new Attributes();
      source.setString(Tag.CodeMeaning, VR.LO, lead);
      Attributes channel = new Attributes();
      channel.newSequence(Tag.ChannelSourceSequence, 1).add(source);
      channels.add(channel);
    }
    Attributes ecg = new Attributes();
    ecg.newSequence(Tag.WaveformSequence, 1).add(group);
    return ecg;
  }

  private static Attributes annotation(int... channels) {
    Attributes annotation = new Attributes();
    annotation.setInt(Tag.ReferencedWaveformChannels, VR.US, channels);
    return annotation;
  }

  @Test
  void a_point_is_told_in_milliseconds_when_the_sampling_is_known() {
    Attributes ecg = ecg("Lead I");
    Attributes point = annotation(1, 0);
    point.setInt(Tag.ReferencedSamplePositions, VR.UL, 90);
    assertEquals("Sample 90", MeasureAnnotationTool.positionText(ecg, point));
    ecg.getNestedDataset(Tag.WaveformSequence).setString(Tag.SamplingFrequency, VR.DS, "500");
    assertEquals("178 ms", MeasureAnnotationTool.positionText(ecg, point));
    assertNull(MeasureAnnotationTool.positionText(ecg, annotation(1, 0)), "no position");
  }

  @Test
  void the_leads_come_in_the_order_of_a_printout() {
    assertEquals(
        List.of("I", "aVF", "V1", "V6", "X"),
        Stream.of("X", "V6", "V1", "aVF", "I").sorted(ChannelDefinition.LEAD_ORDER).toList());
  }

  @Test
  void a_value_belongs_to_the_lead_it_references() {
    Attributes ecg = ecg("Lead I", "Lead II");
    assertAll(
        () -> assertEquals("II", MeasureAnnotationTool.leadOf(ecg, annotation(1, 2))),
        () -> assertNull(MeasureAnnotationTool.leadOf(ecg, annotation(1, 0)), "the whole group"),
        () -> assertNull(MeasureAnnotationTool.leadOf(ecg, annotation(1, 1, 1, 2)), "two leads"),
        () -> assertNull(MeasureAnnotationTool.leadOf(ecg, annotation(1, 3)), "no such channel"),
        () -> assertNull(MeasureAnnotationTool.leadOf(ecg, annotation(2, 1)), "no such group"),
        () -> assertNull(MeasureAnnotationTool.leadOf(ecg, new Attributes())));
  }
}
