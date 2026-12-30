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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.dcm4che3.data.Tag;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;

class DicomModelMergeSeriesTest {

  private final DicomModel model = DicomModel.detached();
  private final MediaSeriesGroup study = study();

  private MediaSeriesGroup study() {
    MediaSeriesGroup patient =
        new MediaSeriesGroupNode(TagW.PatientPseudoUID, "P", DicomModel.patient.tagView());
    model.addHierarchyNode(MediaSeriesGroupNode.rootNode, patient);
    MediaSeriesGroup node =
        new MediaSeriesGroupNode(TagD.getUID(Level.STUDY), "1.1", DicomModel.study.tagView());
    model.addHierarchyNode(patient, node);
    return node;
  }

  private DicomSeries part(String id, int split) {
    DicomSeries series = new DicomSeries(id);
    series.setTag(TagD.get(Tag.SeriesInstanceUID), "1.1.5");
    series.setTag(TagW.SplitSeriesNumber, split);
    model.addHierarchyNode(study, series);
    return series;
  }

  @Test
  void aSeriesThatHoldsEveryPartAgainIsNoLongerAPart() {
    DicomSeries first = part("1.1.5", 1);
    DicomSeries second = part("#1.1.1.5", 2);
    DicomSeries third = part("#2.1.1.5", 3);

    model.mergeSeries(List.of(second, third));
    assertAll(
        () -> assertEquals(2, model.getChildren(study).size()),
        () -> assertEquals(2, second.getTagValue(TagW.SplitSeriesNumber), "a part is left"));

    model.mergeSeries(List.of(second, first));
    assertAll(
        () -> assertEquals(List.of(first), List.copyOf(model.getChildren(study))),
        () -> assertNull(first.getTagValue(TagW.SplitSeriesNumber)));
  }
}
