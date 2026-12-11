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

import java.awt.Component;
import java.awt.Cursor;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.ToolTipManager;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.util.FontItem;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.items.ObjectItem;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.dicom.explorer.items.StudyContents;

/**
 * The series cards mode: the studies of the selected patient as foldable group headers, each
 * followed by a card per series (and per non-image object when they are shown) in a grid whose
 * columns follow the width. Read from {@link StudyContents} with the series filter applied, like
 * the list; the selection is the explorer's.
 */
final class SeriesCardsPane extends CardGridPanel implements ExplorerBody, SeriesCard.Context {

  private final DicomExplorer explorer;
  private final CardThumbnails images = new CardThumbnails(this::repaint);
  private final SeriesFrames frames = new SeriesFrames(this::repaint);
  private final SeriesSelectionModel.SelectionChangeListener selectionListener = _ -> repaint();
  private final Set<String> collapsed = new HashSet<>();
  private Predicate<MediaSeriesGroup> studyScope = _ -> true;
  private boolean foldable = true;
  private ObjectItem focusedObject;
  private List<DicomSeries> shownSeries = List.of();

  SeriesCardsPane(DicomExplorer explorer) {
    super(minWidth(explorer.getListDensity()));
    this.explorer = Objects.requireNonNull(explorer);
    int inset = GuiUtils.getScaleLength(4);
    setBorder(BorderFactory.createEmptyBorder(inset, inset, inset, inset));
    explorer.getSelectionList().addSelectionChangeListener(selectionListener);
  }

  /** Card width by density, in logical pixels. */
  static int minWidth(ListDensity density) {
    return switch (density) {
      case SMALL -> 130;
      case MEDIUM -> 170;
      case LARGE -> 230;
    };
  }

  /** Limits the cards to some studies (one, in the study cards mode), without fold. */
  void setStudyScope(Predicate<MediaSeriesGroup> scope, boolean foldable) {
    this.studyScope = Objects.requireNonNull(scope);
    this.foldable = foldable;
  }

  @Override
  public JComponent component() {
    return this;
  }

  @Override
  public DicomExplorer explorer() {
    return explorer;
  }

  @Override
  public CardThumbnails images() {
    return images;
  }

  @Override
  public SeriesFrames frames() {
    return frames;
  }

  @Override
  public boolean isFocusedObject(ObjectItem item) {
    return focusedObject != null && focusedObject.equals(item);
  }

  @Override
  public void focusObject(ObjectItem item) {
    focusedObject = item;
    explorer.focusItem(item);
    repaint();
  }

  @Override
  public void refresh() {
    DicomModel model = explorer.getDataExplorerModel();
    MediaSeriesGroup patient = explorer.getSelectedPatient();
    SeriesFilter filter = explorer.getSeriesFilter();
    removeAll();
    List<DicomSeries> shown = new ArrayList<>();
    if (patient != null) {
      for (MediaSeriesGroup study : StudyContents.studiesOf(model, patient)) {
        if (!studyScope.test(study)) {
          continue;
        }
        StudyContents contents = StudyContents.of(model, study);
        List<SeriesItem> visible =
            contents.series().stream().filter(s -> filter.test(s.series(), study)).toList();
        if (visible.isEmpty() && !contents.hasObjects()) {
          continue;
        }
        boolean folded = foldable && collapsed.contains(contents.studyUID());
        add(header(study, contents, folded));
        if (folded) {
          continue;
        }
        for (SeriesItem item : visible) {
          add(SeriesCard.of(this, item));
          shown.add(item.series());
        }
        if (explorer.isObjectsShown()) {
          contents
              .visibleObjects(explorer.isRejectionListed())
              .forEach(o -> add(SeriesCard.of(this, o)));
        }
      }
    }
    images.retain(shown);
    frames.retain(shown);
    shownSeries = List.copyOf(shown);
    revalidate();
    repaint();
  }

  private JComponent header(MediaSeriesGroup study, StudyContents contents, boolean folded) {
    String arrow = foldable ? (folded ? "▸ " : "▾ ") : "";
    // The text is read at each paint: built under a command, it would keep the command's mask
    JLabel label =
        new JLabel() {
          @Override
          public String getText() {
            return explorer == null ? "" : arrow + ItemTexts.studyText(explorer, study, contents);
          }

          @Override
          public String getToolTipText() {
            return getText();
          }
        };
    ToolTipManager.sharedInstance().registerComponent(label);
    label.setFont(FontItem.SMALL_SEMIBOLD.getFont());
    int v = GuiUtils.getScaleLength(4);
    label.setBorder(BorderFactory.createEmptyBorder(v, 2, v, 2));
    markFullRow(label);
    if (foldable) {
      label.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      label.addMouseListener(
          new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
              toggleCollapsed(contents.studyUID());
            }
          });
    }
    return label;
  }

  /** The series that have a card, in their order, after the last refresh. */
  List<DicomSeries> shownSeries() {
    return shownSeries;
  }

  void toggleCollapsed(String studyUID) {
    if (studyUID != null) {
      if (!collapsed.remove(studyUID)) {
        collapsed.add(studyUID);
      }
      refresh();
    }
  }

  @Override
  public void reveal(DicomSeries series) {
    MediaSeriesGroup study = explorer.getDataExplorerModel().getParent(series, DicomModel.study);
    String uid = study == null ? null : TagD.getTagValue(study, Tag.StudyInstanceUID, String.class);
    if (uid != null && collapsed.remove(uid)) {
      refresh();
    }
    validate();
    for (Component c : getComponents()) {
      if (c instanceof SeriesCard card && card.getSeries() == series) {
        scrollRectToVisible(card.getBounds());
        return;
      }
    }
  }

  @Override
  public void applyDensity(ListDensity density) {
    setMinCellWidth(minWidth(density));
  }

  @Override
  public void dispose() {
    images.dispose();
    frames.dispose();
    explorer.getSelectionList().removeSelectionChangeListener(selectionListener);
  }
}
