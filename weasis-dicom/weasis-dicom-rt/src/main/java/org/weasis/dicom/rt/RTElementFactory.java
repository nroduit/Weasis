/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.rt;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.pf4j.Extension;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomSpecialElement;
import org.weasis.dicom.codec.DicomSpecialElementFactory;
import org.weasis.dicom.codec.HiddenSeriesManager;
import org.weasis.dicom.codec.HiddenSpecialElement;
import org.weasis.dicom.codec.ObjectDescriptor;
import org.weasis.dicom.codec.TagD;
import org.weasis.plugin.SingletonExtension;

/**
 * Media factory turning RTSTRUCT / RTPLAN / RTDOSE DICOM objects into typed {@link
 * DicomSpecialElement} instances; any other modality falls back to a generic {@link
 * RtSpecialElement}.
 */
@Extension
@SingletonExtension
public class RTElementFactory implements DicomSpecialElementFactory {

  public static final String SERIES_RT_MIMETYPE = "rt/dicom"; // NON-NLS

  private static final String[] MODALITIES = {"RTSTRUCT", "RTPLAN", "RTDOSE"};

  @Override
  public String getSeriesMimeType() {
    return SERIES_RT_MIMETYPE;
  }

  @Override
  public String[] getModalities() {
    return MODALITIES.clone();
  }

  @Override
  public boolean isHidden() {
    return true;
  }

  @Override
  public DicomSpecialElement buildDicomSpecialElement(DicomMediaIO mediaIO) {
    String modality = mediaIO.getDicomObject().getString(Tag.Modality);
    return switch (modality) {
      case "RTDOSE" -> new Dose(mediaIO);
      case "RTSTRUCT" -> new StructureSet(mediaIO);
      case "RTPLAN" -> new Plan(mediaIO);
      case null, default -> new RtSpecialElement(mediaIO);
    };
  }

  /**
   * A plan refers to its structure set and a dose to its plan; only the structure set names the
   * image series. The description follows that chain, so a plan or a dose is an object of the
   * series it was made on.
   */
  @Override
  public ObjectDescriptor describe(DicomSpecialElement element) {
    ObjectDescriptor descriptor = ObjectDescriptor.generic(element);
    if (!descriptor.referencedSeriesUIDs().isEmpty()) {
      return descriptor;
    }
    Set<String> series = new LinkedHashSet<>();
    collectSeries(element, series, new HashSet<>());
    return series.isEmpty() ? descriptor : descriptor.withReferencedSeries(series);
  }

  private static void collectSeries(
      DicomSpecialElement element, Set<String> series, Set<String> visited) {
    Attributes dicom =
        element.getMediaReader() == null ? null : element.getMediaReader().getDicomObject();
    if (dicom == null) {
      return;
    }
    for (int tag : new int[] {Tag.ReferencedRTPlanSequence, Tag.ReferencedStructureSetSequence}) {
      Sequence sequence = dicom.getSequence(tag);
      if (sequence == null) {
        continue;
      }
      for (Attributes item : sequence) {
        String sopUID = item.getString(Tag.ReferencedSOPInstanceUID);
        if (sopUID == null || !visited.add(sopUID)) {
          continue;
        }
        RtSpecialElement referenced = loadedElement(sopUID);
        if (referenced == null) {
          continue;
        }
        Set<String> direct = ObjectDescriptor.generic(referenced).referencedSeriesUIDs();
        if (direct.isEmpty()) {
          collectSeries(referenced, series, visited);
        } else {
          series.addAll(direct);
        }
      }
    }
  }

  private static RtSpecialElement loadedElement(String sopUID) {
    for (Set<HiddenSpecialElement> elements :
        HiddenSeriesManager.getInstance().series2Elements.values()) {
      for (HiddenSpecialElement e : elements) {
        if (e instanceof RtSpecialElement rt
            && sopUID.equals(TagD.getTagValue(rt, Tag.SOPInstanceUID, String.class))) {
          return rt;
        }
      }
    }
    return null;
  }
}
