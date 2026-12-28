/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.util.List;
import org.dcm4che3.data.Tag;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;

/**
 * A video is put in a series of its own, beside the series a server announced it in: the viewer
 * opens on the series that holds the video, and the announced one, left empty, goes away.
 */
class DicomModelReplacedSeriesTest {

  private static final String SERIES_UID = "1.2.3"; // NON-NLS

  private final DicomModel model = new DicomModel();
  private final MediaSeriesGroup study =
      new MediaSeriesGroupNode(TagD.getUID(Level.STUDY), "1.2", DicomModel.study.tagView());

  DicomModelReplacedSeriesTest() {
    MediaSeriesGroup patient =
        new MediaSeriesGroupNode(TagW.PatientPseudoUID, "p", DicomModel.patient.tagView());
    model.addHierarchyNode(MediaSeriesGroupNode.rootNode, patient);
    model.addHierarchyNode(patient, study);
  }

  @Test
  void theSeriesOfTheVideoIsFoundAndTheAnnouncedOneLeaves() {
    DicomSeries announced = series(SERIES_UID, -1);
    DicomSeries holder = series("#1." + SERIES_UID, 1);
    DicomImageElement video = object("1.2.3.1");
    holder.addMedia(video);

    assertSame(holder, model.replacementOf(announced, video));
    assertTrue(model.removeReplacedSeries(announced));
    assertEquals(List.of(holder), List.copyOf(model.getChildren(study)));
  }

  @Test
  void aSeriesThatHoldsItsObjectsStays() {
    DicomSeries first = series(SERIES_UID, 1);
    DicomSeries second = series("#2." + SERIES_UID, 2);
    DicomImageElement image = object("1.2.3.1");
    first.addMedia(image);
    second.addMedia(object("1.2.3.2"));

    assertNull(model.replacementOf(first, image));
    assertFalse(model.removeReplacedSeries(first));
    assertEquals(2, model.getChildren(study).size());
  }

  @Test
  void anEmptySeriesThatNothingReplacedStays() {
    DicomSeries alone = series(SERIES_UID, null);
    DicomSeries other = series("1.2.4", null);
    other.setTag(TagD.get(Tag.SeriesInstanceUID), "1.2.4");
    other.addMedia(object("1.2.4.1"));

    assertFalse(model.removeReplacedSeries(alone), "never split");
    alone.setTag(TagW.SplitSeriesNumber, -1);
    assertFalse(model.removeReplacedSeries(alone), "no series of the same UID holds anything");
    assertEquals(2, model.getChildren(study).size());
  }

  private DicomSeries series(String id, Integer split) {
    DicomSeries series = new DicomSeries(id);
    series.setTag(TagD.get(Tag.SeriesInstanceUID), SERIES_UID);
    if (split != null) {
      series.setTag(TagW.SplitSeriesNumber, split);
    }
    model.addHierarchyNode(study, series);
    return series;
  }

  private static DicomImageElement object(String sopUID) {
    DicomImageElement media = mock(DicomImageElement.class, withSettings().stubOnly());
    when(media.getTagValue(TagD.getUID(Level.INSTANCE))).thenReturn(sopUID);
    when(media.getMediaReader()).thenReturn(mock(DicomMediaIO.class, withSettings().stubOnly()));
    return media;
  }
}
