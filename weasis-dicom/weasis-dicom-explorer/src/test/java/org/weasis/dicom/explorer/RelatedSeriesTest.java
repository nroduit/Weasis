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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.AbstractKOSpecialElement.Reference;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.KOSpecialElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.codec.utils.DicomMediaUtils;

/** {@link DicomModel#relatedSeries}: the series a key object opens. */
class RelatedSeriesTest {

  private static final String STUDY_UID = "1.2.826.0.1.3680043.8.498.2";
  private static final String SERIES_UID = STUDY_UID + ".1";
  private static final String SPLIT_ID = "#1." + SERIES_UID;
  private static final String OTHER_UID = STUDY_UID + ".2";
  private static final String IN_FIRST = SERIES_UID + ".1";
  private static final String IN_SPLIT = SERIES_UID + ".2";
  private static final String NOT_LOADED = SERIES_UID + ".3";
  private static final String IN_OTHER = OTHER_UID + ".1";

  private final DicomModel model = new DicomModel();
  private final MediaSeriesGroup patient = loadedStudy();
  private final DicomSeries first = (DicomSeries) model.getSeriesNode(SERIES_UID);
  private final DicomSeries split = (DicomSeries) model.getSeriesNode(SPLIT_ID);
  private final DicomSeries other = (DicomSeries) model.getSeriesNode(OTHER_UID);

  @Test
  void onlyThePartOfASplitSeriesThatHoldsTheSelectionIsOpened() throws Exception {
    KOSpecialElement ko = ko(SERIES_UID, IN_SPLIT);

    assertEquals(List.of(split), model.relatedSeries(ko, patient));
  }

  @Test
  void everyPartHoldingASelectedImageIsOpened() throws Exception {
    KOSpecialElement ko = ko(SERIES_UID, IN_FIRST, IN_SPLIT);

    assertEquals(List.of(first, split), model.relatedSeries(ko, patient));
  }

  @Test
  void allPartsAreOpenedWhileNoneHoldsTheSelection() throws Exception {
    KOSpecialElement ko = ko(SERIES_UID, NOT_LOADED);

    assertEquals(List.of(first, split), model.relatedSeries(ko, patient));
  }

  @Test
  void aSeriesThatIsNotSplitIsOpenedAsBefore() throws Exception {
    KOSpecialElement ko = ko(OTHER_UID, IN_OTHER);

    assertEquals(List.of(other), model.relatedSeries(ko, patient));
  }

  private static KOSpecialElement ko(String seriesUid, String... sops) throws Exception {
    Attributes source = new Attributes();
    source.setString(Tag.StudyInstanceUID, VR.UI, STUDY_UID);
    KOSpecialElement ko =
        new KOSpecialElement(
            new DicomMediaIO(DicomMediaUtils.createDicomKeyObject(source, "key", null)));
    for (String sop : sops) {
      ko.addKeyObject(new Reference(STUDY_UID, seriesUid, sop, UID.CTImageStorage, 1, null));
    }
    return ko;
  }

  private MediaSeriesGroup loadedStudy() {
    MediaSeriesGroup p =
        new MediaSeriesGroupNode(
            TagW.PatientPseudoUID, "1.2.826.0.1.3680043.8.498.8", DicomModel.patient.tagView());
    MediaSeriesGroup study =
        new MediaSeriesGroupNode(TagD.getUID(Level.STUDY), STUDY_UID, DicomModel.study.tagView());
    model.addHierarchyNode(MediaSeriesGroupNode.rootNode, p);
    model.addHierarchyNode(p, study);
    // Weasis splits a series it cannot show as one stack: the parts keep the Series Instance UID
    model.addHierarchyNode(study, series(SERIES_UID, SERIES_UID, IN_FIRST));
    model.addHierarchyNode(study, series(SPLIT_ID, SERIES_UID, IN_SPLIT));
    model.addHierarchyNode(study, series(OTHER_UID, OTHER_UID, IN_OTHER));
    return p;
  }

  private static DicomSeries series(String id, String seriesUid, String sop) {
    DicomSeries series = new DicomSeries(id);
    series.setTag(TagD.get(Tag.SeriesInstanceUID), seriesUid);
    series.addMedia(image(seriesUid, sop));
    return series;
  }

  private static DicomImageElement image(String seriesUid, String sopUid) {
    Attributes a = new Attributes();
    a.setString(Tag.SOPClassUID, VR.UI, UID.CTImageStorage);
    a.setString(Tag.SOPInstanceUID, VR.UI, sopUid);
    a.setString(Tag.SeriesInstanceUID, VR.UI, seriesUid);
    a.setString(Tag.StudyInstanceUID, VR.UI, STUDY_UID);
    Map<TagW, Object> tags = new HashMap<>();
    for (int tag : new int[] {Tag.SOPClassUID, Tag.SOPInstanceUID, Tag.SeriesInstanceUID}) {
      tags.put(TagD.get(tag), a.getString(tag));
    }
    DcmMediaReader reader = mock(DcmMediaReader.class);
    when(reader.getMediaFragmentTags(any())).thenReturn(tags);
    when(reader.getTagValue(any())).thenAnswer(inv -> ((TagW) inv.getArgument(0)).getValue(a));
    when(reader.getDicomObject()).thenReturn(a);
    return new DicomImageElement(reader, 0);
  }
}
