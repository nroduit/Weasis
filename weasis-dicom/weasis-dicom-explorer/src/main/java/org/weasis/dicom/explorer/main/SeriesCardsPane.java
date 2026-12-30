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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.ToolTipManager;
import net.miginfocom.swing.MigLayout;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.util.FontItem;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.items.ObjectItem;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.dicom.explorer.items.StudyContents;
import org.weasis.launcher.UiOrientation;

/**
 * The series cards mode: the studies of the selected patient as foldable group headers, each
 * followed by a card per series (and per non-image object when they are shown) in a grid whose
 * columns follow the width. Read from {@link StudyContents} with the series filter applied, like
 * the list; the selection is the explorer's.
 */
final class SeriesCardsPane extends CardGridPanel implements ExplorerBody, SeriesCard.Context {

  private static final int INSET = 4;

  private final DicomExplorer explorer;
  private final CardThumbnails images = new CardThumbnails(this::repaint);
  private final SeriesFrames frames = new SeriesFrames(this::repaint);
  private final SeriesSelectionModel.SelectionChangeListener selectionListener = _ -> repaint();
  private final SeriesFollower follower = new SeriesFollower(this::repaintCard);
  // Kept from one refresh to the next: a transfer refreshes the pane while a button is pressed
  private final Map<MediaSeriesGroup, StudyHeaderBar> headerBars = new HashMap<>();
  private final Set<String> collapsed = new HashSet<>();
  private Predicate<MediaSeriesGroup> studyScope = _ -> true;
  private boolean foldable = true;
  private ObjectItem focusedObject;
  private List<DicomSeries> shownSeries = List.of();

  SeriesCardsPane(DicomExplorer explorer) {
    super(minWidth(explorer.getListDensity()));
    this.explorer = Objects.requireNonNull(explorer);
    int inset = GuiUtils.getScaleLength(INSET);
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

  /** Logical width of the pane that holds this number of columns. */
  static int widthFor(int columns, ListDensity density) {
    return columns * minWidth(density) + (columns - 1) * GridLayout.GAP + 2 * INSET;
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
    Set<MediaSeriesGroup> studies = new HashSet<>();
    if (patient != null) {
      for (Map.Entry<MediaSeriesGroup, StudyContents> ofStudy :
          StudyContents.ofPatient(model, patient).entrySet()) {
        MediaSeriesGroup study = ofStudy.getKey();
        if (!studyScope.test(study)) {
          continue;
        }
        StudyContents contents = ofStudy.getValue();
        List<SeriesItem> visible =
            contents.series().stream().filter(s -> filter.test(s.series(), study)).toList();
        if (!filter.keepsStudy(study, !visible.isEmpty(), contents.hasObjects())) {
          continue;
        }
        boolean folded = foldable && collapsed.contains(contents.studyUID());
        add(header(study, contents, visible, folded));
        if (folded) {
          continue;
        }
        studies.add(study);
        add(headerBar(study, contents));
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
    headerBars.keySet().retainAll(studies);
    images.retain(shown);
    frames.retain(shown);
    follower.follow(shown);
    shownSeries = List.copyOf(shown);
    revalidate();
    repaint();
  }

  /** The object chips, the download line and the plugin buttons of a study. */
  private StudyHeaderBar headerBar(MediaSeriesGroup study, StudyContents contents) {
    StudyHeaderBar bar =
        headerBars.computeIfAbsent(
            study,
            s -> {
              StudyHeaderBar b = new StudyHeaderBar(s);
              b.setSelectionSupplier(() -> List.copyOf(explorer.getSelectionList()));
              b.setObjectKindAction(explorer::filterObjectKind);
              markFullRow(b);
              return b;
            });
    bar.refresh(explorer.getDataExplorerModel(), contents, explorer.isRejectionListed());
    return bar;
  }

  private void repaintCard(MediaSeries<?> series) {
    for (Component c : getComponents()) {
      // The headers count the open series
      if (!(c instanceof SeriesCard card) || card.getSeries() == series) {
        c.repaint();
      }
    }
  }

  private JComponent header(
      MediaSeriesGroup study, StudyContents contents, List<SeriesItem> visible, boolean folded) {
    String arrow = foldable ? (folded ? "▸ " : "▾ ") : "";
    JLabel title =
        label(
            () ->
                arrow
                    + (folded
                        ? ItemTexts.studyText(explorer, study, contents)
                        : ItemTexts.studyTitle(study)));
    title.setFont(FontItem.SMALL_SEMIBOLD.getFont());
    JLabel facts =
        label(
            () -> {
              String counts = ItemTexts.counts(visible);
              String opensWith = ItemTexts.opensWith(explorer, study);
              return UiOrientation.join(" · ", List.of(counts, opensWith));
            });
    facts.setFont(FontItem.MINI.getFont());
    facts.setForeground(CardThumbnails.color("Label.disabledForeground", facts.getForeground()));
    JPanel header = new JPanel(new MigLayout("insets 3 2 0 2, gap 0, wrap 1, fillx")); // NON-NLS
    header.setOpaque(false);
    header.add(title, "growx, wmin 0"); // NON-NLS
    header.add(facts, "growx, wmin 0"); // NON-NLS
    markFullRow(header);
    if (foldable) {
      MouseAdapter fold =
          new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
              toggleCollapsed(contents.studyUID());
            }
          };
      // A label with a tooltip keeps the clicks for itself
      for (JComponent c : List.of(header, title, facts)) {
        c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        c.addMouseListener(fold);
      }
    }
    return header;
  }

  /** A label read at each paint: built under a command, its text would keep the command's mask. */
  private static JLabel label(Supplier<String> text) {
    JLabel label =
        new JLabel() {
          @Override
          public String getText() {
            return text == null ? "" : text.get(); // null while the super constructor runs
          }

          @Override
          public String getToolTipText() {
            return GuiUtils.plainText(getText());
          }
        };
    GuiUtils.disableHtml(label);
    ToolTipManager.sharedInstance().registerComponent(label);
    return label;
  }

  /** The series that have a card, in their order, after the last refresh. */
  @Override
  public List<DicomSeries> shownSeries() {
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
    scrollTo(series);
  }

  @Override
  public void scrollTo(DicomSeries series) {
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
    follower.dispose();
    headerBars.clear();
    images.dispose();
    frames.dispose();
    explorer.getSelectionList().removeSelectionChangeListener(selectionListener);
  }
}
