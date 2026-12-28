/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.awt.FontMetrics;
import java.util.List;
import java.util.stream.Stream;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;

@DisplayNameGeneration(ReplaceUnderscores.class)
class ItemTextsTest {

  private static DicomImageElement view(String side, String position) {
    Attributes header = new Attributes();
    header.setString(Tag.ImageLaterality, VR.CS, side);
    header.setString(Tag.ViewPosition, VR.CS, position);
    return image(header);
  }

  private static DicomImageElement image(Attributes header) {
    DicomImageElement image = mock(DicomImageElement.class);
    DcmMediaReader reader = mock(DcmMediaReader.class);
    when(image.getMediaReader()).thenReturn(reader);
    when(reader.getDicomObject()).thenReturn(header);
    return image;
  }

  private static DicomSeries series(DicomImageElement... images) {
    DicomSeries series = mock(DicomSeries.class);
    when(series.size(null)).thenReturn(images.length);
    when(series.copyOfMedias(null, null)).thenReturn(List.of(images));
    return series;
  }

  private static void tag(DicomSeries series, int tag, String value) {
    TagW key = TagD.get(tag);
    when(series.getTagValue(key)).thenReturn(value);
  }

  @Test
  void a_series_without_description_is_named_by_its_views() {
    DicomSeries series = series(view("R", "CC"), view("L", "CC"), view("L", "CC"));
    tag(series, Tag.ProtocolName, "Screening");
    assertEquals("R CC, L CC", ItemTexts.describe(series));

    tag(series, Tag.SeriesDescription, "Prior");
    assertEquals("Prior", ItemTexts.describe(series), "the description comes first");
  }

  @Test
  void the_side_of_the_series_stands_for_the_one_of_the_image() {
    DicomSeries series = series(view(null, "AP"));
    tag(series, Tag.Laterality, "L");
    assertEquals("L AP", ItemTexts.describe(series));
  }

  @Test
  void without_views_the_protocol_then_the_body_part() {
    DicomSeries series = series(view("R", null));
    assertEquals("", ItemTexts.describe(series));
    tag(series, Tag.BodyPartExamined, "HAND");
    assertEquals("HAND", ItemTexts.describe(series));
    tag(series, Tag.ProtocolName, "Hand AP");
    assertEquals("Hand AP", ItemTexts.describe(series));
  }

  @Test
  void a_slide_is_named_by_the_identifier_on_its_glass() {
    Attributes header = new Attributes();
    header.setString(Tag.ContainerIdentifier, VR.LO, "Case-D;Slide-D-5\n");
    assertEquals("Case-D;Slide-D-5", ItemTexts.describe(series(image(header))));
  }

  @Test
  void a_long_series_is_not_read_for_its_views() {
    DicomSeries series =
        series(Stream.generate(() -> view("R", "CC")).limit(20).toArray(DicomImageElement[]::new));
    assertEquals("", ItemTexts.describe(series));
  }

  @Test
  void a_series_reads_the_same_on_one_line_everywhere() {
    DicomSeries series = series();
    when(series.getTagValue(TagD.get(Tag.Modality))).thenReturn("CT");
    when(series.getTagValue(TagD.get(Tag.SeriesNumber))).thenReturn(3);
    tag(series, Tag.SeriesDescription, "Lung");
    assertEquals("CT Lung · #3 · 120 images", ItemTexts.seriesLine(series, 120));
    assertEquals("CT Lung · #3", ItemTexts.seriesLine(series, 0));
  }

  @Test
  void a_long_patient_identifier_does_not_hide_the_birth_date() {
    FontMetrics fm =
        new java.awt.Canvas().getFontMetrics(new java.awt.Font("Dialog", 0, 12)); // NON-NLS
    String id = "3f54b657-3d0a-6e20-aaaa-bbbbccccdddd";
    String birth = "Apr 4, 1983 · Female";
    int width = fm.stringWidth(birth) + 80;
    String shown = PatientCard.identity(id, birth, fm, width);
    assertTrue(shown.endsWith(birth) && shown.startsWith("3f54"), shown);
    assertEquals(birth, PatientCard.identity(id, birth, fm, fm.stringWidth(birth) + 20));
    assertEquals("12 · " + birth, PatientCard.identity("12", birth, fm, 1000));
  }
}
