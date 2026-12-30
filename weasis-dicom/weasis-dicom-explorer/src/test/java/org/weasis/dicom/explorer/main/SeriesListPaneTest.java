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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.awt.ComponentOrientation;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.List;
import javax.swing.JProgressBar;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.dcm4che3.data.Tag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.SeriesImporter;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.dicom.explorer.main.SeriesListPane.StudyRow;

@DisplayNameGeneration(ReplaceUnderscores.class)
class SeriesListPaneTest {

  private final DicomModel model = new DicomModel();
  private SeriesSelectionModel selection;
  private SeriesListPane pane;
  private JTable table;
  private DicomSeries first;
  private DicomSeries last;

  /** Two studies of two series each. */
  @BeforeEach
  void set_up() throws Exception {
    MediaSeriesGroupNode patient =
        new MediaSeriesGroupNode(TagW.PatientPseudoUID, "p", DicomModel.patient.tagView());
    model.addHierarchyNode(MediaSeriesGroupNode.rootNode, patient);
    MediaSeriesGroup a = study(patient, "1.1");
    MediaSeriesGroup b = study(patient, "1.2");
    first = series(a, "1.1.1", 1, "Axial");
    series(a, "1.1.2", 2, null);
    series(b, "1.2.1", 1, "Coronal");
    last = series(b, "1.2.2", 2, "Sagittal");

    DicomExplorer explorer = mock(DicomExplorer.class);
    selection = new SeriesSelectionModel(explorer);
    when(explorer.getSeriesFilter()).thenReturn(new SeriesFilter());
    when(explorer.getDataExplorerModel()).thenReturn(model);
    when(explorer.getSelectedPatient()).thenReturn(patient);
    when(explorer.getSelectionList()).thenReturn(selection);
    when(explorer.getListDensity()).thenReturn(ListDensity.MEDIUM);
    when(explorer.rejectedVisibility()).thenReturn(RejectedVisibility.HIDDEN);
    SwingUtilities.invokeAndWait(
        () -> {
          pane = new SeriesListPane(explorer);
          pane.refresh();
          table = (JTable) pane.getComponent(0);
          layout(300);
        });
  }

  private MediaSeriesGroup study(MediaSeriesGroup patient, String uid) {
    MediaSeriesGroup study =
        new MediaSeriesGroupNode(TagD.getUID(Level.STUDY), uid, DicomModel.study.tagView());
    model.addHierarchyNode(patient, study);
    return study;
  }

  private DicomSeries series(MediaSeriesGroup study, String uid, int number, String description) {
    DicomSeries series = new DicomSeries(uid);
    series.setTag(TagD.get(Tag.SeriesInstanceUID), uid);
    series.setTag(TagD.get(Tag.Modality), "CT");
    series.setTag(TagD.get(Tag.SeriesNumber), number);
    series.setTagNoNull(TagD.get(Tag.SeriesDescription), description);
    model.addHierarchyNode(study, series);
    return series;
  }

  private void layout(int width) {
    pane.setSize(GuiUtils.getScaleLength(width), 600);
    pane.doLayout();
  }

  private void key(int code) {
    KeyEvent e = new KeyEvent(table, KeyEvent.KEY_PRESSED, 0, 0, code, KeyEvent.CHAR_UNDEFINED);
    for (var listener : table.getKeyListeners()) {
      listener.keyPressed(e);
    }
  }

  private void click(int row) {
    var r = table.getCellRect(row, 0, true);
    MouseEvent e =
        new MouseEvent(
            table, MouseEvent.MOUSE_CLICKED, 0, 0, r.x + 5, r.y + 5, 1, false, MouseEvent.BUTTON1);
    for (var listener : table.getMouseListeners()) {
      listener.mouseClicked(e);
    }
  }

  private long studies() {
    return pane.getRows().stream().filter(StudyRow.class::isInstance).count();
  }

  private String studyAt(int row) {
    return ((StudyRow) pane.getRows().get(row)).contents().studyUID();
  }

  @Test
  void a_click_anywhere_on_a_study_folds_it_and_keeps_the_selection() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          selection.add(first);
          int row = studyAt(0).equals("1.1") ? 0 : 3;
          assertEquals(6, pane.getRows().size());
          click(row);
          assertTrue(pane.isCollapsed("1.1"));
          assertEquals(4, pane.getRows().size());
          assertEquals(List.of(first), List.copyOf(selection));
          click(studyAt(0).equals("1.1") ? 0 : 3);
          assertEquals(6, pane.getRows().size());
          assertEquals(List.of(first), List.copyOf(selection));
        });
  }

  @Test
  void the_arrow_keys_fold_and_unfold_as_in_a_tree() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          table.setRowSelectionInterval(2, 2);
          key(KeyEvent.VK_LEFT); // from a series to its study
          assertEquals(0, table.getSelectedRow());
          assertEquals(1, selection.size(), "the series stays selected");
          key(KeyEvent.VK_LEFT);
          assertTrue(pane.isCollapsed(studyAt(0)));
          assertEquals(0, table.getSelectionModel().getLeadSelectionIndex());
          key(KeyEvent.VK_RIGHT);
          assertFalse(pane.isCollapsed(studyAt(0)));

          table.setComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
          key(KeyEvent.VK_RIGHT);
          assertTrue(pane.isCollapsed(studyAt(0)));
          key(KeyEvent.VK_ENTER);
          assertFalse(pane.isCollapsed(studyAt(0)));
        });
  }

  @Test
  void every_study_folds_at_once_and_a_revealed_series_opens_its_own() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          pane.foldAll(true);
          assertEquals(2, pane.getRows().size());
          assertEquals(2, studies());
          pane.reveal(last);
          assertFalse(pane.isCollapsed("1.2"));
          assertTrue(pane.isCollapsed("1.1"));
          pane.foldAll(false);
          assertEquals(6, pane.getRows().size());
        });
  }

  @Test
  void a_series_removed_from_the_model_leaves_the_selection_and_the_others_stay_selected()
      throws Exception {
    java.util.concurrent.atomic.AtomicInteger told =
        new java.util.concurrent.atomic.AtomicInteger();
    SwingUtilities.invokeAndWait(
        () -> {
          selection.add(first);
          selection.add(last);
        });
    // the listeners are told later on the event thread: the two additions are told first
    SwingUtilities.invokeAndWait(() -> {});
    SwingUtilities.invokeAndWait(
        () -> {
          selection.addSelectionChangeListener(_ -> told.incrementAndGet());
          model.removeHierarchyNode(model.getParent(last, DicomModel.study), last);
          // what the explorer does when the model tells that a series is removed
          selection.removeIf(s -> model.getParent(s, DicomModel.study) == null);
          // and when another study arrives: the list is built again
          series(study(model.getParent(first, DicomModel.patient), "1.3"), "1.3.1", 1, "New");
          pane.refresh();
        });
    SwingUtilities.invokeAndWait(() -> {});
    assertAll(
        () -> assertEquals(java.util.List.of(first), new java.util.ArrayList<>(selection)),
        () -> assertEquals(1, told.get(), "the listeners are told once"),
        () -> assertEquals(1, table.getSelectedRowCount(), "the row is still selected"));
  }

  @Test
  void a_folded_study_takes_its_series_out_of_what_a_range_or_select_all_covers() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          int all = pane.shownSeries().size();
          assertTrue(all > 0);
          pane.foldAll(true);
          assertTrue(pane.shownSeries().isEmpty(), "no series is shown, none can be selected");
          pane.foldAll(false);
          assertEquals(all, pane.shownSeries().size());
        });
  }

  @Test
  void a_narrow_panel_gives_the_description_a_line_of_its_own() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          assertTrue(pane.isTwoLines());
          int two = table.getRowHeight(1);
          layout(SeriesListRenderer.WIDE + 20);
          for (var listener : pane.getComponentListeners()) {
            listener.componentResized(null);
          }
          assertFalse(pane.isTwoLines());
          assertTrue(table.getRowHeight(1) < two);
          pane.applyDensity(ListDensity.SMALL);
          layout(230);
          assertFalse(pane.isTwoLines(), "the small density keeps one line");
        });
  }

  @Test
  void the_button_at_the_end_of_a_row_stops_its_download_only() throws Exception {
    SeriesImporter loader = mock(SeriesImporter.class);
    when(loader.getProgressBar()).thenReturn(new JProgressBar());
    SwingUtilities.invokeAndWait(
        () -> {
          first.setSeriesLoader(loader);
          pane.refresh();
          assertTrue(pane.hasTransfers());
          int row = 0;
          while (!(pane.getRows().get(row) instanceof SeriesListPane.SeriesRow s)
              || s.item().series() != first) {
            row++;
          }
          press(row, 40);
          verify(loader, never()).stop();
          press(row, table.getWidth() - 10);
          verify(loader).stop();
          press(row == 1 ? 2 : 1, table.getWidth() - 10); // no transfer there

          table.setComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
          when(loader.isStopped()).thenReturn(true);
          press(row, 10);
          verify(loader).resume();
        });
  }

  private void press(int row, int x) {
    var r = table.getCellRect(row, 0, true);
    MouseEvent e =
        new MouseEvent(
            table,
            MouseEvent.MOUSE_PRESSED,
            0,
            MouseEvent.BUTTON1_DOWN_MASK,
            x,
            r.y + 5,
            1,
            false,
            MouseEvent.BUTTON1);
    table.dispatchEvent(e);
  }

  @Test
  void rows_paint_at_every_width_in_both_directions() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          for (ListDensity density : ListDensity.values()) {
            for (int width : new int[] {20, 230, 340, 600}) {
              for (var o :
                  List.of(ComponentOrientation.LEFT_TO_RIGHT, ComponentOrientation.RIGHT_TO_LEFT)) {
                layout(width);
                pane.applyDensity(density);
                table.setComponentOrientation(o);
                BufferedImage image =
                    new BufferedImage(pane.getWidth(), 600, BufferedImage.TYPE_INT_RGB);
                var g = image.createGraphics();
                table.paint(g);
                g.dispose();
              }
            }
          }
        });
  }

  @Test
  void a_detail_that_does_not_fit_is_left_out_not_cut() {
    FontMetrics fm =
        new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB)
            .createGraphics()
            .getFontMetrics(new Font(Font.DIALOG, Font.PLAIN, 12));
    List<String> parts = List.of("#2", "", "126 images", "16:57");
    assertEquals("#2 · 126 images · 16:57", SeriesListRenderer.fitting(parts, fm, 1000));
    int width = fm.stringWidth("#2 · 126 images · 16");
    assertEquals("#2 · 126 images", SeriesListRenderer.fitting(parts, fm, width));
    assertEquals("", SeriesListRenderer.fitting(parts, fm, 1));
  }

  @Test
  void a_series_without_description_shows_its_number_once() {
    SeriesItem named = SeriesItem.of(first, null);
    assertEquals("Axial", SeriesListRenderer.title(named));
    assertEquals("1", SeriesListRenderer.numberBeside(named));
    DicomSeries plain = new DicomSeries("1.3.1");
    plain.setTag(TagD.get(Tag.SeriesNumber), 7);
    assertEquals("#7", SeriesListRenderer.title(SeriesItem.of(plain, null)));
    assertEquals("", SeriesListRenderer.numberBeside(SeriesItem.of(plain, null)));
  }
}
