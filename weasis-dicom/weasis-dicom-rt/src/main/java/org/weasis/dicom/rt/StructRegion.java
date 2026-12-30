/*
 * Copyright (c) 2024 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.rt;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.weasis.core.api.gui.util.DecFormatter;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.ui.model.graphic.imp.seg.SegRegion;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.opencv.seg.RegionAttributes;

public class StructRegion extends SegRegion<DicomImageElement> {
  private int observationNumber;
  private String rtRoiInterpretedType;
  private String roiObservationLabel;
  private double thickness;
  private double volume; // unit cm^3
  private DataSource volumeSource;

  private Dvh dvh;
  private Map<KeyDouble, List<StructContour>> planes;

  public StructRegion(int id, String label, Color color) {
    super(id, label, color);
    this.volume = -1.0;
  }

  public int getObservationNumber() {
    return observationNumber;
  }

  public void setObservationNumber(int observationNumber) {
    this.observationNumber = observationNumber;
  }

  public String getRtRoiInterpretedType() {
    return rtRoiInterpretedType;
  }

  public void setRtRoiInterpretedType(String value) {
    this.rtRoiInterpretedType = value;
    setFilled(!"EXTERNAL".equals(value));
  }

  public String getRoiObservationLabel() {
    return roiObservationLabel;
  }

  public void setRoiObservationLabel(String roiObservationLabel) {
    this.roiObservationLabel = roiObservationLabel;
  }

  public double getThickness() {
    return thickness;
  }

  public void setThickness(double value) {
    this.thickness = value;
  }

  public Map<KeyDouble, List<StructContour>> getPlanes() {
    return planes;
  }

  public void setPlanes(Map<KeyDouble, List<StructContour>> contours) {
    this.planes = contours;
  }

  public Dvh getDvh() {
    return dvh;
  }

  public void setDvh(Dvh dvh) {
    this.dvh = dvh;
  }

  public DataSource getVolumeSource() {
    return volumeSource;
  }

  public double getVolume() {
    if (volume < 0) {
      volume = calculateVolume();
      volumeSource = DataSource.CALCULATED;
    }
    return volume;
  }

  public void setVolume(double value) {
    this.volume = value;
    this.volumeSource = DataSource.PROVIDED;
  }

  /**
   * Returns {@code true} when {@code contour} is the outline of a hole: an odd number of the
   * contours of its plane enclose it. A part of the structure inside a hole is not a hole.
   */
  static boolean isHole(StructContour contour, List<StructContour> planeContours) {
    return planeContours.stream().filter(c -> c != contour && c.encloses(contour)).count() % 2 == 1;
  }

  public String getSortLabel() {
    return StringUtil.hasText(rtRoiInterpretedType)
        ? rtRoiInterpretedType + getLabel()
        : getLabel();
  }

  public static List<List<StructRegion>> sort(Collection<List<StructRegion>> regions) {
    List<List<StructRegion>> sortedRegions = new ArrayList<>(regions);
    sortedRegions.sort(
        Comparator.comparing(
            (List<StructRegion> list) -> list.isEmpty() ? null : list.getFirst(),
            Comparator.nullsLast(Comparator.naturalOrder())));
    return sortedRegions;
  }

  private double calculateVolume() {
    if (planes == null || planes.isEmpty()) {
      return 0.0;
    }
    double structureVolume = 0.0;
    int n = 0;
    int last = planes.size() - 1;
    // The map has no order: sort the planes to find the two ends of the structure
    List<KeyDouble> positions = planes.keySet().stream().sorted().toList();
    for (KeyDouble position : positions) {
      double weight = (n == 0 || n == last) ? 0.5 : 1.0;
      structureVolume += planeArea(planes.get(position)) * thickness * weight;
      n++;
    }
    // DICOM uses millimeters -> convert from mm^3 to cm^3
    return structureVolume / 1000;
  }

  /** Returns the area of the contours of a plane in mm², without the holes. */
  private static double planeArea(List<StructContour> planeContours) {
    double area = 0.0;
    for (StructContour c : planeContours) {
      double contourArea = c.getAreaInSquareMm();
      area += isHole(c, planeContours) ? -contourArea : contourArea;
    }
    return area;
  }

  @Override
  public String getToolTipHtml() {
    StringBuilder buf = new StringBuilder();
    buf.append(GuiUtils.HTML_START);
    buf.append("<b>").append(GuiUtils.escapeHtml(getLabel())).append("</b>");
    buf.append(GuiUtils.HTML_BR);

    if (StringUtil.hasText(roiObservationLabel)) {
      buf.append(GuiUtils.escapeHtml(roiObservationLabel)).append(GuiUtils.HTML_BR);
    }

    buf.append(
        Bundles.labeled(
            Messages.getString("thickness"),
            "%s mm".formatted(DecFormatter.twoDecimal(thickness)))); // NON-NLS
    buf.append(GuiUtils.HTML_BR);

    buf.append(
        Bundles.labeled(
            Messages.getString("volume"),
            "%s cm³".formatted(DecFormatter.fourDecimal(getVolume())))); // NON-NLS
    buf.append(GuiUtils.HTML_BR);

    if (dvh != null) {
      appendDvhInfo(buf, dvh);
    }

    buf.append(GuiUtils.HTML_END);
    return buf.toString();
  }

  private static void appendDvhInfo(StringBuilder buf, Dvh dvh) {
    String source = dvh.getDvhSource().toString();
    double rxDose = dvh.getPlan().getRxDose();
    appendDoseLine(buf, source, "min.dose", dvh.getDvhMinimumDoseCGy(), rxDose);
    appendDoseLine(buf, source, "max.dose", dvh.getDvhMaximumDoseCGy(), rxDose);
    appendDoseLine(buf, source, "mean.dose", dvh.getDvhMeanDoseCGy(), rxDose);
  }

  private static void appendDoseLine(
      StringBuilder buf, String source, String i18nKey, double doseCGy, double rxDose) {
    String value =
        DecFormatter.percentTwoDecimal(Dose.calculateRelativeDose(doseCGy, rxDose) / 100.0);
    buf.append(Bundles.labeled("%s (%s)".formatted(Messages.getString(i18nKey), source), value));
    buf.append(GuiUtils.HTML_BR);
  }

  @Override
  public int compareTo(RegionAttributes o) {
    if (o instanceof StructRegion other) {
      return StringUtil.collator.compare(getSortLabel(), other.getSortLabel());
    }
    return super.compareTo(o);
  }
}
