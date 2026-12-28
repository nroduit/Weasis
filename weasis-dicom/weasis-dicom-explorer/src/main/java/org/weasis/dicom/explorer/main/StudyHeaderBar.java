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

import com.formdev.flatlaf.FlatClientProperties;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import net.miginfocom.swing.MigLayout;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.util.FontItem;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.ObjectKind;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.items.DownloadSummary;
import org.weasis.dicom.explorer.items.ItemActions;
import org.weasis.dicom.explorer.items.StudyContents;

/**
 * The bar under the title of a study, in the modes that show cards: one chip per kind of object
 * with its count, "n of N series downloaded" and Download all while series are missing, and one
 * button per plugin that offers actions on the study. Hidden when it has nothing to show.
 */
final class StudyHeaderBar extends JPanel {

  private final MediaSeriesGroup study;
  private final JPanel chips = new JPanel(new MigLayout("insets 0, gapx 3")); // NON-NLS
  // one button per plugin that offers actions on this study (ExplorerActionProvider)
  private final JPanel providers = new JPanel(new MigLayout("insets 0, gapx 1")); // NON-NLS
  private final JLabel downloadLabel = new JLabel();
  private final JButton downloadAll =
      new JButton(Messages.getString("StudyContentTool.download_all"));
  private List<String> shownProviders = List.of();
  private Map<ObjectKind, Integer> shownCounts = Map.of();
  private Supplier<List<DicomSeries>> selection = List::of;
  private Runnable downloadAction;
  private Consumer<ObjectKind> objectKindAction;

  StudyHeaderBar(MediaSeriesGroup study) {
    super(new MigLayout("insets 0 3 0 3, fillx, gapx 4", "[][grow][][]")); // NON-NLS
    this.study = Objects.requireNonNull(study);
    setOpaque(false);
    chips.setOpaque(false);
    providers.setOpaque(false);
    downloadLabel.setFont(FontItem.MINI.getFont());
    downloadLabel.setHorizontalAlignment(SwingConstants.TRAILING);
    downloadAll.setFont(FontItem.MINI.getFont());
    downloadAll.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    downloadAll.setFocusable(false);
    downloadAll.addActionListener(
        _ -> {
          Runnable action = downloadAction;
          if (action != null) {
            action.run();
          }
        });
    add(chips);
    add(downloadLabel, "growx, wmin 0"); // NON-NLS
    add(downloadAll);
    add(providers);
    setVisible(false);
  }

  /** The series selected in the explorer, read when a plugin button is clicked. */
  void setSelectionSupplier(Supplier<List<DicomSeries>> selection) {
    this.selection = selection == null ? List::of : selection;
  }

  /** What a click on an object chip does: filter the series referenced by that kind of object. */
  void setObjectKindAction(Consumer<ObjectKind> action) {
    this.objectKindAction = action;
  }

  /**
   * Reads the bar again from the contents of the study. Called when the model changes or a transfer
   * starts, stops or completes.
   *
   * @param rejectionsListed whether the rejection notes count as objects (site setting)
   */
  void refresh(DicomModel model, StudyContents contents, boolean rejectionsListed) {
    Map<ObjectKind, Integer> counts = contents.visibleCountByKind(rejectionsListed);
    if (!counts.equals(shownCounts)) {
      shownCounts = counts;
      chips.removeAll();
      counts.forEach((kind, count) -> chips.add(chip(kind, count)));
    }
    DownloadSummary summary = DownloadSummary.of(contents);
    boolean partial = !summary.isComplete();
    downloadLabel.setVisible(partial);
    downloadAll.setVisible(partial && summary.hasPending());
    if (partial) {
      downloadLabel.setText(
          Messages.format("StudyHeaderBar.downloaded", summary.complete(), summary.total()));
      downloadLabel.setToolTipText(ItemTexts.downloadLine(contents));
      downloadAction = () -> ItemActions.downloadAll(StudyContents.of(model, study));
    } else {
      downloadAction = null;
    }
    List<JButton> buttons = ExplorerActionMenus.buttons(model, study, selection, false);
    List<String> ids = buttons.stream().map(JButton::getName).toList();
    if (!ids.equals(shownProviders)) {
      shownProviders = ids;
      providers.removeAll();
      buttons.forEach(providers::add);
    }
    setVisible(partial || !counts.isEmpty() || !ids.isEmpty());
    revalidate();
    repaint();
  }

  private JButton chip(ObjectKind kind, int count) {
    String label = FacetChipBar.kindLabel(kind);
    JButton chip = new JButton(count + " " + label);
    chip.setFont(FontItem.MINI.getFont());
    chip.setFocusable(false);
    chip.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_ROUND_RECT);
    chip.putClientProperty(FlatClientProperties.STYLE, "margin: 0,5,0,5"); // NON-NLS
    chip.setToolTipText(Messages.format("DicomExplorer.chip_kind", label));
    chip.addActionListener(
        _ -> {
          Consumer<ObjectKind> action = objectKindAction;
          if (action != null) {
            action.accept(kind);
          }
        });
    return chip;
  }

  /** The kinds of objects shown with their count. */
  Map<ObjectKind, Integer> getObjectCounts() {
    return shownCounts;
  }

  /** The download line, null while hidden. */
  String getDownloadText() {
    return downloadLabel.isVisible() ? downloadLabel.getText() : null;
  }
}
