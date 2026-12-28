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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JProgressBar;
import org.dcm4che3.data.Tag;
import org.dcm4che3.util.UIDUtils;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.SeriesImporter;
import org.weasis.core.api.media.data.SeriesThumbnail;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.items.SeriesItem;

@DisplayNameGeneration(ReplaceUnderscores.class)
class SeriesCardTest {

  private static DicomSeries series() {
    return new DicomSeries(UIDUtils.createUID());
  }

  @Test
  void the_transfer_button_pauses_a_running_download_and_resumes_a_stopped_one() {
    SeriesImporter loader = mock(SeriesImporter.class);
    DicomSeries series = series();
    series.setSeriesLoader(loader);
    SeriesCard.toggleTransfer(series);
    verify(loader).stop();
    verify(loader, never()).resume();
    when(loader.isStopped()).thenReturn(true);
    SeriesCard.toggleTransfer(series);
    verify(loader).resume();
    SeriesCard.toggleTransfer(series()); // no transfer: nothing to do
  }

  @Test
  void a_press_on_the_button_over_the_picture_pauses_the_download() {
    SeriesImporter loader = mock(SeriesImporter.class);
    DicomSeries series = series();
    series.setSeriesLoader(loader);
    SeriesThumbnail thumbnail = new SeriesThumbnail(series, 64, _ -> null);
    JProgressBar bar = new JProgressBar();
    bar.setSize(30, 30);
    thumbnail.setProgressBar(bar);
    series.setTag(TagW.Thumbnail, thumbnail);

    DicomExplorer explorer = mock(DicomExplorer.class);
    when(explorer.getDataExplorerModel()).thenReturn(new DicomModel());
    when(explorer.getSelectionList()).thenReturn(mock(SeriesSelectionModel.class));
    when(explorer.rejectedVisibility()).thenReturn(RejectedVisibility.HIDDEN);
    SeriesCard.Context context = mock(SeriesCard.Context.class);
    when(context.explorer()).thenReturn(explorer);
    when(context.images()).thenReturn(new CardThumbnails(() -> {}));
    SeriesCard card = SeriesCard.of(context, SeriesItem.of(series, null));
    card.setSize(200, card.cellHeight(200, 2));

    Point button = card.transferButtonCenter();
    assertNull(button, "nothing placed yet");
    Rectangle picture = new Rectangle(6, 6, 188, 141);
    card.placeTransfer(picture, 3);
    button = card.transferButtonCenter();
    assertTrue(picture.contains(button));
    assertTrue(card.pressTransferButton(button));
    verify(loader).stop();
    assertFalse(card.pressTransferButton(new Point(1, 1)));

    thumbnail.setProgressBar(null);
    card.placeTransfer(picture, 3);
    assertNull(card.transferButtonCenter(), "no button once the transfer is over");
  }

  /** A painted card of a series with this number of images. */
  private static SeriesCard paintedCard(DicomSeries series, int images) {
    DicomExplorer explorer = mock(DicomExplorer.class);
    when(explorer.getDataExplorerModel()).thenReturn(new DicomModel());
    when(explorer.getSelectionList()).thenReturn(mock(SeriesSelectionModel.class));
    when(explorer.rejectedVisibility()).thenReturn(RejectedVisibility.HIDDEN);
    SeriesFrames frames = mock(SeriesFrames.class);
    when(frames.count(series)).thenReturn(images);
    SeriesCard.Context context = mock(SeriesCard.Context.class);
    when(context.explorer()).thenReturn(explorer);
    when(context.images()).thenReturn(new CardThumbnails(() -> {}));
    when(context.frames()).thenReturn(frames);
    SeriesCard card = SeriesCard.of(context, SeriesItem.of(series, null));
    card.setSize(200, card.cellHeight(200, 2));
    BufferedImage image = new BufferedImage(200, card.getHeight(), BufferedImage.TYPE_INT_RGB);
    card.paint(image.createGraphics());
    return card;
  }

  private static MouseEvent at(SeriesCard card, int x, int y) {
    return new MouseEvent(card, MouseEvent.MOUSE_MOVED, 0, 0, x, y, 0, false);
  }

  @Test
  void the_picture_browses_and_the_text_explains() {
    DicomSeries series = series();
    series.setTag(TagD.get(Tag.SeriesDescription), "A <long> description that a card has to cut");
    series.setTag(TagD.get(Tag.SeriesDate), LocalDate.of(2024, 3, 15));
    series.setTag(TagW.Derivation, "MIP");
    SeriesCard card = paintedCard(series, 10);
    int title = card.getHeight() - 45;
    String tip = card.getToolTipText(at(card, 100, title));
    String marks = card.getToolTipText(at(card, 100, card.getHeight() - 10));
    assertAll(
        () -> assertNull(card.getToolTipText(at(card, 100, 60)), "the picture is browsed"),
        () ->
            assertNull(
                card.getToolTipLocation(at(card, 100, 60)), "a location keeps the last one open"),
        () -> assertTrue(tip.contains("A &lt;long&gt; description"), tip),
        () -> assertTrue(tip.contains("2024"), tip),
        () -> assertTrue(tip.contains("Series derived by Weasis (MIP)"), tip),
        () -> assertTrue(marks.contains("Series derived by Weasis (MIP)"), marks),
        () -> assertFalse(marks.contains("description"), marks));

    series.setTag(TagD.get(Tag.SeriesDescription), "Short");
    SeriesCard single = paintedCard(series, 1);
    String singleTip = single.getToolTipText(at(single, 100, 60));
    assertAll(
        () -> assertTrue(singleTip.contains("2024"), "nothing to browse: " + singleTip),
        () -> assertFalse(singleTip.contains("Short"), "the card shows it whole"));
  }

  @Test
  void crossing_a_card_leaves_its_picture_and_staying_browses_it() {
    SeriesCard card = paintedCard(series(), 10);
    card.pointAt(new Point(100, 60));
    assertEquals(-1, card.browsedImage(), "waits first");
    card.startBrowsing();
    assertEquals(5, card.browsedImage());
    card.pointAt(new Point(8, 60));
    assertEquals(0, card.browsedImage(), "then follows without delay");
    card.pointAt(new Point(100, card.getHeight() - 10));
    assertEquals(-1, card.browsedImage(), "the text gives the picture back");
    card.startBrowsing();
    assertEquals(-1, card.browsedImage());
  }

  @Test
  void a_card_pane_hears_the_state_of_the_series_it_shows_only() throws Exception {
    DicomSeries shown = series();
    DicomSeries other = series();
    for (DicomSeries s : List.of(shown, other)) {
      s.setTag(TagW.Thumbnail, new SeriesThumbnail(s, 64, _ -> null));
    }
    List<MediaSeries<?>> heard = new ArrayList<>();
    SeriesFollower follower = new SeriesFollower(heard::add);
    javax.swing.SwingUtilities.invokeAndWait(
        () -> {
          follower.follow(List.of(shown));
          heard.clear();
          other.setOpen(true);
          assertTrue(heard.isEmpty());
          shown.setOpen(true);
          assertFalse(heard.isEmpty());
          assertTrue(heard.stream().allMatch(s -> s == shown));
          follower.dispose();
          heard.clear();
          shown.setOpen(false);
          assertTrue(heard.isEmpty());
        });
  }

  @Test
  void the_counts_of_a_study_name_the_open_series_only_when_there_are_some() {
    DicomSeries first = series();
    DicomSeries second = series();
    List<SeriesItem> items = List.of(SeriesItem.of(first, null), SeriesItem.of(second, null));
    String closed = ItemTexts.counts(items);
    first.setOpen(true);
    String open = ItemTexts.counts(items);
    assertAll(
        () -> assertEquals("2 series", closed), () -> assertEquals("2 series · 1 open", open));
  }

  @Test
  void two_columns_fit_in_the_default_width() {
    assertEquals(2 * 170 + 6 + 8, SeriesCardsPane.widthFor(2, ListDensity.MEDIUM));
  }

  @Test
  void a_single_column_keeps_the_card_upright_except_at_the_small_density() {
    DicomExplorer explorer = mock(DicomExplorer.class);
    when(explorer.getDataExplorerModel()).thenReturn(new DicomModel());
    SeriesCard.Context context = mock(SeriesCard.Context.class);
    when(context.explorer()).thenReturn(explorer);
    SeriesCard card = SeriesCard.of(context, SeriesItem.of(series(), null));

    when(explorer.getListDensity()).thenReturn(ListDensity.MEDIUM);
    assertEquals(card.cellHeight(200, 2), card.cellHeight(200, 1));
    when(explorer.getListDensity()).thenReturn(ListDensity.LARGE);
    assertEquals(card.cellHeight(200, 2), card.cellHeight(200, 1));
    when(explorer.getListDensity()).thenReturn(ListDensity.SMALL);
    assertTrue(card.cellHeight(200, 1) < card.cellHeight(200, 2));
  }

  @Test
  void the_cards_scroll_to_the_series_of_a_view_and_leave_the_selection() throws Exception {
    DicomExplorer explorer = mock(DicomExplorer.class);
    SeriesSelectionModel selection = mock(SeriesSelectionModel.class);
    when(explorer.getDataExplorerModel()).thenReturn(new DicomModel());
    when(explorer.getSelectionList()).thenReturn(selection);
    when(explorer.getListDensity()).thenReturn(ListDensity.MEDIUM);
    javax.swing.SwingUtilities.invokeAndWait(
        () -> {
          SeriesCardsPane pane = new SeriesCardsPane(explorer);
          List<DicomSeries> all = new ArrayList<>();
          for (int i = 0; i < 12; i++) {
            DicomSeries s = series();
            all.add(s);
            pane.add(SeriesCard.of(pane, SeriesItem.of(s, null)));
          }
          javax.swing.JViewport viewport = new javax.swing.JViewport();
          viewport.setSize(200, 300);
          viewport.setView(pane);
          pane.setSize(200, 10);
          pane.setSize(200, pane.getPreferredSize().height);
          pane.doLayout();

          pane.scrollTo(all.getLast());
          Rectangle last = pane.getComponent(11).getBounds();
          assertTrue(viewport.getViewRect().contains(last), viewport.getViewRect() + " " + last);
          Point position = viewport.getViewPosition();
          pane.scrollTo(all.getLast());
          pane.scrollTo(series()); // not shown: nothing moves
          assertEquals(position, viewport.getViewPosition());
          verify(selection, never()).clear();
          verify(selection, never()).add(org.mockito.ArgumentMatchers.any());
        });
  }
}
