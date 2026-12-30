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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.TagReadable;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.media.data.TagW.TagType;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.ObjectKind;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.hp.SeriesFeatureExtractor;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.exp.NewObjects;
import org.weasis.dicom.explorer.exp.NewObjectsSend;
import org.weasis.dicom.explorer.items.DownloadSummary;
import org.weasis.dicom.explorer.items.ExplorerActions;
import org.weasis.dicom.explorer.items.Interest;
import org.weasis.dicom.explorer.items.ItemActions;
import org.weasis.dicom.explorer.items.ObjectItem;
import org.weasis.dicom.explorer.items.SeriesBadge;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.dicom.explorer.items.StudyContents;
import org.weasis.launcher.UiOrientation;

/** The texts the list and the card modes show for a study, a series or an object. */
public final class ItemTexts {

  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm"); // NON-NLS

  /** The images of a series read for their views: more of them are a stack, not views. */
  private static final int MAX_VIEWS = 8;

  private static final TagW SUBJECT = new TagW("SeriesSubject", TagType.OBJECT); // NON-NLS

  private ItemTexts() {}

  /** Masked and formatted value of a tag, empty when absent. */
  public static String formatted(TagReadable taggable, int tagId) {
    TagW tag = TagD.get(tagId);
    Object masked = IdentityMask.maskValue(tag, taggable.getTagValue(tag));
    String text = masked == null ? null : tag.getFormattedTagValue(masked, null);
    return StringUtil.hasText(text) ? text : "";
  }

  /**
   * What a series shows: its description, else the side and the view of its images (a mammography,
   * a radiograph) or the identifier on the glass of a slide, else the protocol, else the body part;
   * empty when the files say none of them.
   */
  static String describe(DicomSeries series) {
    String text = formatted(series, Tag.SeriesDescription);
    if (text.isEmpty()) {
      Subject subject = subject(series);
      text = subject.views();
      if (text.isEmpty() && subject.container() != null) {
        TagW tag = TagD.get(Tag.ContainerIdentifier);
        Object masked = IdentityMask.maskValue(tag, subject.container());
        text = masked == null ? "" : masked.toString();
      }
    }
    if (text.isEmpty()) {
      text = formatted(series, Tag.ProtocolName);
    }
    return text.isEmpty() ? formatted(series, Tag.BodyPartExamined) : text;
  }

  /**
   * A series on one line where there is no room for a card, in the trees of the export, the send
   * and the retrieve: "CT Lung · #3 · 120 images", without the parts that are unknown.
   */
  public static String seriesLine(MediaSeries<?> series, int images) {
    List<String> parts = new ArrayList<>();
    String text =
        series instanceof DicomSeries dicom
            ? describe(dicom)
            : formatted(series, Tag.SeriesDescription);
    parts.add((formatted(series, Tag.Modality) + " " + text).trim());
    Integer number = TagD.getTagValue(series, Tag.SeriesNumber, Integer.class);
    if (number != null) {
      Integer split = TagD.getTagValue(series, TagD.SplitSeriesNumber, Integer.class);
      parts.add("#" + number + (split == null ? "" : "." + split));
    }
    if (images > 0) {
      parts.add(Messages.format("DicomExplorer.card_images", images));
    }
    return UiOrientation.join(" · ", parts);
  }

  /** What the headers say of a series, for this number of images; the container is not masked. */
  private record Subject(int size, String views, String container) {}

  /** Reads the headers once, a card being painted often; again when images arrive. */
  private static Subject subject(DicomSeries series) {
    int size = series.size(null);
    if (series.getTagValue(SUBJECT) instanceof Subject known && known.size() == size) {
      return known;
    }
    Subject subject = new Subject(size, "", null);
    if (size <= MAX_VIEWS) {
      List<Attributes> headers = new ArrayList<>();
      for (DicomImageElement image : series.copyOfMedias(null, null)) {
        DcmMediaReader reader = image.getMediaReader();
        Attributes header = reader == null ? null : reader.getDicomObject();
        if (header != null) {
          headers.add(header);
        }
      }
      String container =
          headers.isEmpty() ? null : headers.getFirst().getString(Tag.ContainerIdentifier);
      subject =
          new Subject(
              size,
              views(series, headers),
              StringUtil.hasText(container) ? container.strip() : null);
    }
    series.setTag(SUBJECT, subject);
    return subject;
  }

  /** The views of the images, as "R CC, L CC", empty when one has none: a stack. */
  static String views(DicomSeries series, List<Attributes> headers) {
    Set<String> views = new LinkedHashSet<>();
    for (Attributes header : headers) {
      String view = SeriesFeatureExtractor.view(header);
      if (view == null) {
        return "";
      }
      String side = SeriesFeatureExtractor.laterality(series, header);
      views.add((side == null ? "" : side + " ") + view.replace('_', ' '));
    }
    return String.join(", ", views);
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

  /** The state of the transfer of a series, empty without transfer. */
  static String transferState(SeriesItem item) {
    Transfer transfer = Transfer.of(item.series());
    return transfer == null ? "" : TransferButton.label(transfer.state());
  }

  /** The state of the transfer, then the marks of the series. */
  static List<String> flags(DicomExplorer explorer, SeriesItem item) {
    List<String> flags = marks(explorer, item);
    String state = transferState(item);
    if (!state.isEmpty()) {
      flags.addFirst(state);
    }
    return flags;
  }

  /** Images of interest, rejected images, objects and plugin badges. */
  /** The mark of an object not stored yet, then who made it. */
  static String objectMarks(DicomExplorer explorer, ObjectItem item) {
    String creator = StringUtil.getEmptyStringIfNull(item.descriptor().creator());
    if (!NewObjects.isNew(explorer.getDataExplorerModel(), item)) {
      return creator;
    }
    String mark = Messages.getString("NewObjects.mark");
    return creator.isEmpty() ? mark : UiOrientation.join(" · ", List.of(mark, creator));
  }

  /** The line of the tooltip of an object not stored yet, null for the others. */
  static String objectNewTip(DicomExplorer explorer, ObjectItem item) {
    return NewObjects.isNew(explorer.getDataExplorerModel(), item)
        ? Messages.getString("NewObjects.mark_tip")
        : null;
  }

  /**
   * The context menu of an object: open what it refers to and, while no archive has it, send it.
   */
  static JPopupMenu objectMenu(DicomExplorer explorer, ObjectItem item) {
    DicomModel model = explorer.getDataExplorerModel();
    JPopupMenu menu = new JPopupMenu();
    JMenuItem open = new JMenuItem(Messages.common("open"));
    open.setEnabled(
        ItemActions.isShowable(item) && !ItemActions.referencedLoadedSeries(item, model).isEmpty());
    open.addActionListener(_ -> ItemActions.open(item, model));
    menu.add(open);
    if (NewObjects.isNew(model, item)) {
      JMenuItem send = new JMenuItem(NewObjectsSend.objectActionLabel());
      send.addActionListener(_ -> NewObjectsSend.run(model, item));
      menu.add(send);
    }
    return menu;
  }

  static List<String> marks(DicomExplorer explorer, SeriesItem item) {
    List<String> flags = new ArrayList<>();
    if (item.series().getTagValue(TagW.Derivation) instanceof String derivation
        && StringUtil.hasText(derivation)) {
      flags.add(derivation);
    }
    // drawn for each row, several times a paint: not read from the images each time
    int interest = Interest.recent(item.series()).count();
    if (interest > 0) {
      flags.add("★" + interest);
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

  /** "Opens with: CT", the protocol or the kept session of a study; empty for none. */
  static String opensWith(DicomExplorer explorer, MediaSeriesGroup study) {
    String hint = explorer.studyHint(study);
    return StringUtil.hasText(hint) ? Messages.format("DicomExplorer.card_opens_with", hint) : "";
  }

  /** "8 series · 1240 images · 2 open", without the parts that are zero. */
  static String counts(List<SeriesItem> series) {
    List<String> parts = new ArrayList<>();
    parts.add(Messages.format("DicomExplorer.card_series", series.size()));
    int images = series.stream().mapToInt(i -> i.series().size(null)).sum();
    if (images > 0) {
      parts.add(Messages.format("DicomExplorer.card_images", images));
    }
    long open = series.stream().filter(i -> i.series().isOpen()).count();
    if (open > 0) {
      parts.add(Messages.format("DicomExplorer.card_open", open));
    }
    return UiOrientation.join(" · ", parts);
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
