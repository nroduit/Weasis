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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;
import org.dcm4che3.data.Tag;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.DicomSpecialElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;

@DisplayNameGeneration(ReplaceUnderscores.class)
class DicomModelMergePatientTest {

  @Test
  void a_series_not_read_yet_is_moved_but_not_opened() {
    DicomModel model = new DicomModel();
    MediaSeriesGroup patient =
        new MediaSeriesGroupNode(
            TagD.getUID(Level.PATIENT), "index", DicomModel.patient.tagView()); // NON-NLS
    MediaSeriesGroup study =
        new MediaSeriesGroupNode(TagD.getUID(Level.STUDY), "1.2", DicomModel.study.tagView());
    model.addHierarchyNode(MediaSeriesGroupNode.rootNode, patient);
    model.addHierarchyNode(patient, study);
    DicomSeries empty = series("1.2.1");
    DicomSeries read = series("1.2.2");
    read.setTag(TagW.DicomSpecialElementList, List.of(mock(DicomSpecialElement.class)));
    model.addHierarchyNode(study, empty);
    model.addHierarchyNode(study, read);
    PluginOpeningStrategy opening = mock(PluginOpeningStrategy.class);

    model.mergePatientUID("index", "image", opening);

    MediaSeriesGroup merged = model.getHierarchyNode(MediaSeriesGroupNode.rootNode, "image");
    assertEquals(2, model.getChildren(model.getChildren(merged).iterator().next()).size());
    verify(opening).openViewerPlugin(eq(merged), any(), eq(read));
    verify(opening, never()).openViewerPlugin(any(), any(), eq(empty));
  }

  private static DicomSeries series(String uid) {
    DicomSeries series = new DicomSeries(uid);
    series.setTag(TagD.get(Tag.SeriesInstanceUID), uid);
    return series;
  }
}
