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

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.TagReadable;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.ObjectKind;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.items.DownloadState;
import org.weasis.dicom.explorer.items.DownloadSummary;
import org.weasis.dicom.explorer.items.ExplorerActions;
import org.weasis.dicom.explorer.items.Interest;
import org.weasis.dicom.explorer.items.SeriesBadge;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.dicom.explorer.items.StudyContents;

/** The texts the list and the card modes show for a study, a series or an object. */
final class ItemTexts {

  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm"); // NON-NLS

  private ItemTexts() {}

  /** Masked and formatted value of a tag, empty when absent. */
  static String formatted(TagReadable taggable, int tagId) {
    TagW tag = TagD.get(tagId);
    Object masked = IdentityMask.maskValue(tag, taggable.getTagValue(tag));
    String text = masked == null ? null : tag.getFormattedTagValue(masked, null);
    return StringUtil.hasText(text) ? text : "";
  }

  static String time(LocalDateTime date) {
    return date == null ? "" : TIME.format(date);
  }

  /** The series number, with the split index of a sub-series, empty when unknown. */
  static String number(SeriesItem item) {
    if (item.seriesNumber() == null) {
      return "";
    }
    return item.isSplit()
        ? item.seriesNumber() + "." + item.splitNumber()
        : String.valueOf(item.seriesNumber());
  }

  /** Images of interest, download state, rejected images, objects and plugin badges. */
  static List<String> flags(DicomExplorer explorer, SeriesItem item) {
    List<String> flags = new ArrayList<>();
    int interest = Interest.of(item.series()).count();
    if (interest > 0) {
      flags.add("★" + interest);
    }
    if (item.downloadState() != DownloadState.COMPLETE) {
      flags.add(item.downloadState().getId());
    }
    if (explorer.rejectedVisibility() != RejectedVisibility.HIDDEN) {
      int rejected = item.rejectedImageCount();
      if (rejected > 0) {
        flags.add(Messages.format("DicomExplorer.rejected_count", rejected));
      }
    }
    for (ObjectKind kind : StudyContents.kindsReferencing(item.seriesUID())) {
      flags.add(kind.getId().toUpperCase());
    }
    for (SeriesBadge badge : ExplorerActions.badges(item.series())) {
      if (StringUtil.hasText(badge.label())) {
        flags.add(badge.label());
      }
    }
    return flags;
  }

  /** Date and description of a study, or the identifiers a reader knows, never the UID. */
  static String studyTitle(MediaSeriesGroup study) {
    String date = formatted(study, Tag.StudyDate);
    String description = formatted(study, Tag.StudyDescription);
    StringBuilder buf = new StringBuilder();
    if (!date.isEmpty()) {
      buf.append(date);
    }
    if (!description.isEmpty()) {
      if (!buf.isEmpty()) {
        buf.append(" - ");
      }
      buf.append(description);
    }
    if (buf.isEmpty()) {
      String id = formatted(study, Tag.StudyID);
      if (id.isEmpty()) {
        id = formatted(study, Tag.AccessionNumber);
      }
      buf.append(id.isEmpty() ? Messages.common("study") : id);
    }
    return buf.toString();
  }

  /** The object counts of a study, as "2 KO, 1 SR", empty when it has none. */
  static String objectCounts(DicomExplorer explorer, StudyContents contents) {
    Map<ObjectKind, Integer> counts = contents.visibleCountByKind(explorer.isRejectionListed());
    return counts.entrySet().stream()
        .map(e -> e.getValue() + " " + FacetChipBar.kindLabel(e.getKey()))
        .collect(Collectors.joining(", "));
  }

  /** "n of N series downloaded" while a study is not complete, else empty. */
  static String downloadLine(StudyContents contents) {
    DownloadSummary summary = DownloadSummary.of(contents);
    return summary.isComplete()
        ? ""
        : Messages.format("StudyContentTool.downloaded", summary.complete(), summary.total());
  }

  /** The group row text of the list: title, object counts and download state. */
  static String studyText(DicomExplorer explorer, MediaSeriesGroup study, StudyContents contents) {
    StringBuilder buf = new StringBuilder(studyTitle(study));
    String objects = objectCounts(explorer, contents);
    if (!objects.isEmpty()) {
      buf.append("  (").append(objects).append(')');
    }
    String download = downloadLine(contents);
    if (!download.isEmpty()) {
      buf.append("  •  ").append(download);
    }
    return buf.toString();
  }
}
