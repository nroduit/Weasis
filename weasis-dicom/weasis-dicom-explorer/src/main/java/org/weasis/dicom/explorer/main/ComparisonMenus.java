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
import java.util.List;
import java.util.function.Consumer;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.core.ui.print.SeriesPages;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.compare.SeriesProfiles;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.compare.ComparisonWindow;
import org.weasis.dicom.explorer.compare.MetadataComparisons;
import org.weasis.dicom.explorer.tag.DicomInformationTool;

/** The entries of the menus of the explorer that compare DICOM attributes. */
final class ComparisonMenus {

  private ComparisonMenus() {}

  /**
   * The submenu of a series: the comparison of the two selected ones, or what varies inside a
   * single one, then the entries of its study.
   *
   * @param selection the selected series in the order they were selected, the reference first
   */
  static void addForSeries(
      JPopupMenu popup, DicomModel model, DicomSeries series, List<DicomSeries> selection) {
    JMenu menu = createMenu();
    boolean loaded = !SeriesProfiles.objectsOf(series).isEmpty();
    if (selection.size() < 2 && loaded) {
      add(menu, "DicomExplorer.open_info", _ -> DicomInformationTool.open(series)); // NON-NLS
    }
    if (selection.size() == 2) {
      add(
          menu,
          "DicomCompare.compare_series", // NON-NLS
          parent -> ComparisonWindow.openSeries(selection.get(0), selection.get(1), parent));
    } else if (selection.size() < 2 && SeriesProfiles.objectsOf(series).size() > 1) {
      add(
          menu,
          "DicomCompare.variation", // NON-NLS
          parent ->
              ComparisonWindow.openVariation(
                  series, index -> showImage(series, model, index), parent));
    }
    MediaSeriesGroup study = model.getParent(series, DicomModel.study);
    if (selection.size() < 2 && study != null) {
      addStudyEntries(menu, model, study);
    }
    if (menu.getItemCount() > 0) {
      popup.add(menu);
    }
  }

  /** The submenu of a study. */
  static void addForStudy(JPopupMenu popup, DicomModel model, MediaSeriesGroup study) {
    JMenu menu = createMenu();
    addStudyEntries(menu, model, study);
    if (menu.getItemCount() > 0) {
      popup.add(menu);
    }
  }

  private static JMenu createMenu() {
    JMenu menu = new JMenu(Messages.getString("DicomExplorer.dcmInfo"));
    menu.setIcon(ResourceUtil.getIcon(ActionIcon.METADATA));
    GuiUtils.applySelectedIconEffect(menu);
    return menu;
  }

  private static void addStudyEntries(JMenu menu, DicomModel model, MediaSeriesGroup study) {
    List<MediaSeriesGroup> others = MetadataComparisons.otherStudies(model, study);
    if (!others.isEmpty()) {
      JMenu studies = new JMenu(Messages.getString("DicomCompare.with_study"));
      for (MediaSeriesGroup other : others) {
        JMenuItem item = new JMenuItem(GuiUtils.plainText(ItemTexts.studyTitle(other)));
        // the study of the menu is the one that is read, the other one its reference
        item.addActionListener(
            _ ->
                ComparisonWindow.openStudies(
                    model, other, study, GuiUtils.getUICore().getApplicationWindow()));
        studies.add(item);
      }
      menu.add(studies);
    }
    MediaSeriesGroup patient = model.getParent(study, DicomModel.patient);
    if (patient != null) {
      add(
          menu,
          "DicomCompare.check_patient", // NON-NLS
          parent -> ComparisonWindow.openPatient(model, patient, parent));
    }
  }

  private static void add(JMenu menu, String key, Consumer<Component> action) {
    JMenuItem item = new JMenuItem(Messages.getString(key));
    item.addActionListener(_ -> action.accept(GuiUtils.getUICore().getApplicationWindow()));
    menu.add(item);
  }

  /** Opens the series when no viewer shows it, then scrolls to the image. */
  private static void showImage(DicomSeries series, DicomModel model, int index) {
    List<MediaElement> objects = SeriesProfiles.objectsOf(series);
    if (index < 0 || index >= objects.size() || series.size(null) == 0) {
      return;
    }
    MediaElement image = objects.get(index);
    if (!scrollTo(series, image)) {
      ThumbnailMouseAndKeyAdapter.openSeriesInDefaultPlugin(series, model);
      scrollTo(series, image);
    }
  }

  /** Whether a viewer shows the series; the image follows once the viewer is ready. */
  private static boolean scrollTo(DicomSeries series, MediaElement image) {
    for (ViewerPlugin<?> plugin : GuiUtils.getUICore().getViewerPlugins()) {
      if (plugin instanceof ImageViewerPlugin<?> viewer
          && viewer.getImagePanels().stream().anyMatch(v -> v.getSeries() == series)) {
        viewer.whenReady().thenRun(() -> GuiExecutor.execute(() -> select(viewer, series, image)));
        return true;
      }
    }
    return false;
  }

  private static <E extends ImageElement> void select(
      ImageViewerPlugin<E> viewer, DicomSeries series, MediaElement image) {
    for (ViewCanvas<E> view : viewer.getImagePanels()) {
      if (view.getSeries() == series) {
        int rank = SeriesPages.frames(view).indexOf(image);
        if (rank >= 0) {
          viewer.setSelectedImagePane(view);
          viewer
              .getEventManager()
              .getAction(ActionW.SCROLL_SERIES)
              .ifPresent(scroll -> scroll.setSliderValue(rank + 1));
        }
        return;
      }
    }
  }
}
