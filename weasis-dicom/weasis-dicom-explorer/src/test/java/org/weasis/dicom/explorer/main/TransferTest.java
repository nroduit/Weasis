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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.awt.Component;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.List;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import org.dcm4che3.data.Tag;
import org.dcm4che3.util.UIDUtils;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.SeriesImporter;
import org.weasis.core.api.service.UICore;
import org.weasis.core.api.service.WProperties;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.main.DownloadBatch.Progress;
import org.weasis.dicom.explorer.main.Transfer.State;
import org.weasis.dicom.explorer.wado.LoadSeries;

@DisplayNameGeneration(ReplaceUnderscores.class)
class TransferTest {

  private final JProgressBar bar = new JProgressBar();
  private final SeriesImporter loader = mock(SeriesImporter.class);

  private final DicomSeries series = new DicomSeries(UIDUtils.createUID());

  private Transfer transfer() {
    series.setSeriesLoader(loader);
    return Transfer.of(series);
  }

  @Test
  void the_state_tells_waiting_from_running_and_paused_from_never_started() {
    assertNull(Transfer.of(new DicomSeries("1.2")), "local files");
    assertNull(transfer(), "a transfer without bar shows none");
    when(loader.getProgressBar()).thenReturn(bar);
    assertEquals(State.RUNNING, transfer().state());
    when(loader.isQueued()).thenReturn(true);
    assertEquals(State.QUEUED, transfer().state());
    when(loader.isStopped()).thenReturn(true);
    assertEquals(State.IDLE, transfer().state());
    bar.setMaximum(10);
    bar.setValue(4);
    assertEquals(new Transfer(State.PAUSED, 4, 10), transfer());
    assertEquals(0.4, transfer().fraction());
    bar.setVisible(false);
    assertNull(transfer());
  }

  @Test
  void an_unknown_number_of_images_gives_no_fraction() {
    when(loader.getProgressBar()).thenReturn(bar);
    bar.setValue(4);
    bar.setIndeterminate(true);
    assertFalse(transfer().isMeasured());
    assertEquals(0, transfer().fraction());
  }

  @Test
  void the_button_paints_every_state() {
    var g = new BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB).createGraphics();
    for (State state : State.values()) {
      TransferButton.paint(g, new Rectangle(2, 2, 28, 28), new Transfer(state, 3, 9), true);
      TransferButton.paint(g, new Rectangle(2, 2, 16, 16), new Transfer(state, 3, 0), false);
    }
    g.dispose();
  }

  // ----- all the downloads

  private static LoadSeries task(DicomSeries series, int done) {
    LoadSeries task = mock(LoadSeries.class);
    JProgressBar progress = new JProgressBar();
    progress.setValue(done);
    when(task.getDicomSeries()).thenReturn(series);
    when(task.getProgressBar()).thenReturn(progress);
    return task;
  }

  private static DicomSeries series(int images) {
    DicomSeries series = new DicomSeries(UIDUtils.createUID());
    if (images > 0) {
      series.setTag(TagD.get(Tag.NumberOfSeriesRelatedInstances), images);
    }
    return series;
  }

  @Test
  void a_finished_series_still_counts_until_the_queue_is_empty() {
    LoadSeries first = task(series(10), 4);
    LoadSeries second = task(series(30), 0);
    DownloadBatch batch = new DownloadBatch();
    assertEquals(
        new Progress(2, 0, 2, 0, 0, true, 4, 40, List.of()), batch.update(List.of(first, second)));
    when(first.isDone()).thenReturn(true);
    Progress progress = batch.update(List.of(second));
    assertEquals(new Progress(2, 1, 1, 0, 0, true, 10, 40, List.of()), progress);
    assertEquals(0.25, progress.fraction());
    assertEquals(State.RUNNING, DownloadBar.state(progress));
    assertEquals("1 of 2 series downloaded", DownloadBar.title(progress));
    assertEquals(Progress.NONE, batch.update(List.of()));
    assertEquals(1, batch.update(List.of(second)).series(), "a new batch");
  }

  @Test
  void a_removed_series_leaves_the_batch_and_a_resumed_one_counts_once() {
    DicomSeries shared = series(10);
    LoadSeries stopped = task(shared, 4);
    when(stopped.isStopped()).thenReturn(true);
    when(stopped.isDone()).thenReturn(true);
    LoadSeries other = task(series(5), 0);
    DownloadBatch batch = new DownloadBatch();
    batch.update(List.of(stopped, other));
    LoadSeries resumed = task(shared, 4);
    Progress progress = batch.update(List.of(resumed, stopped, other));
    assertEquals(new Progress(2, 0, 2, 0, 0, true, 4, 15, List.of()), progress);
    assertEquals(
        new Progress(1, 0, 1, 0, 0, true, 4, 10, List.of()), batch.update(List.of(resumed)));
  }

  @Test
  void the_bar_says_paused_once_something_was_received() {
    LoadSeries task = task(series(0), 0);
    when(task.isStopped()).thenReturn(true);
    DownloadBatch batch = new DownloadBatch();
    Progress progress = batch.update(List.of(task));
    assertEquals(State.IDLE, DownloadBar.state(progress));
    assertEquals("1 series to download", DownloadBar.title(progress));
    assertEquals("", DownloadBar.detail(progress), "the number of images is unknown");
    task.getProgressBar().setValue(3);
    progress = batch.update(List.of(task));
    assertEquals(State.PAUSED, DownloadBar.state(progress));
    assertEquals("Paused · 1 series left", DownloadBar.title(progress));
  }

  @Test
  void a_transfer_ended_without_some_images_is_shown_even_when_its_bar_is_hidden() {
    when(loader.getProgressBar()).thenReturn(bar);
    when(loader.isIncomplete()).thenReturn(true);
    bar.setVisible(false);
    bar.setMaximum(10);
    bar.setValue(7);
    assertEquals(new Transfer(State.MISSING, 7, 10), transfer());
    Transfer.toggle(series);
    verify(loader).resume();
    verify(loader, never()).stop();
  }

  @Test
  void the_bar_stays_on_the_series_with_images_missing_until_they_are_closed() {
    DicomSeries bad = series(10);
    LoadSeries failed = task(bad, 7);
    LoadSeries good = task(series(5), 0);
    DownloadBatch batch = new DownloadBatch();
    batch.update(List.of(failed, good));
    when(failed.isDone()).thenReturn(true);
    when(failed.isIncomplete()).thenReturn(true);
    bad.setSeriesLoader(failed);
    Progress progress = batch.update(List.of(good));
    assertEquals(new Progress(2, 0, 1, 0, 1, true, 7, 15, List.of()), progress);
    assertEquals(State.RUNNING, DownloadBar.state(progress), "the others go on");

    when(good.isDone()).thenReturn(true);
    progress = batch.update(List.of());
    assertEquals(new Progress(2, 1, 0, 0, 1, true, 12, 15, List.of()), progress);
    assertEquals(State.MISSING, DownloadBar.state(progress));
    assertEquals("1 series with images missing", DownloadBar.title(progress));
    assertEquals(List.of(failed), batch.missing());

    bad.setSeriesLoader(null);
    assertEquals(Progress.NONE, batch.update(List.of()));
  }

  @Test
  void a_series_that_fails_at_once_is_counted() {
    DicomSeries bad = series(10);
    LoadSeries failed = task(bad, 0);
    when(failed.isDone()).thenReturn(true);
    when(failed.isIncomplete()).thenReturn(true);
    bad.setSeriesLoader(failed);
    DownloadBatch batch = new DownloadBatch();
    batch.ended(failed);
    assertEquals(1, batch.update(List.of()).missing());
    batch.clear();
    assertEquals(Progress.NONE, batch.update(List.of()));
  }

  @Test
  void the_objects_missing_are_told_apart_from_the_series_the_explorer_lists() {
    DicomSeries pr = series(1);
    pr.setTag(TagD.get(Tag.Modality), "PR");
    LoadSeries failed = task(pr, 0);
    when(failed.isDone()).thenReturn(true);
    when(failed.isIncomplete()).thenReturn(true);
    pr.setSeriesLoader(failed);
    LoadSeries images = task(series(10), 4);
    DownloadBatch batch = new DownloadBatch();
    batch.ended(failed);

    Progress progress = batch.update(List.of(images));
    assertEquals(new Progress(1, 0, 1, 0, 0, true, 4, 10, List.of("PR")), progress);
    assertEquals(State.RUNNING, DownloadBar.state(progress));
    assertEquals("Objects missing: PR · 4 / 10 images", DownloadBar.detail(progress));

    batch.clearSeries(); // the remaining downloads are canceled
    progress = batch.update(List.of());
    assertEquals(State.MISSING, DownloadBar.state(progress));
    assertEquals("1 series with objects missing", DownloadBar.title(progress));
    assertEquals("PR", DownloadBar.detail(progress));
    assertEquals(List.of(failed), batch.missing());

    pr.setSeriesLoader(mock(LoadSeries.class)); // asked again
    assertEquals(Progress.NONE, batch.update(List.of()));
  }

  @Test
  void the_panel_starts_without_the_bar_and_keeps_it_while_images_are_missing() throws Exception {
    DicomSeries bad = series(10);
    LoadSeries failed = task(bad, 7);
    when(failed.isSubTask()).thenReturn(true);
    // A static mock is seen by its thread only
    SwingUtilities.invokeAndWait(() -> checkPanel(bad, failed));
  }

  private static void checkPanel(DicomSeries bad, LoadSeries failed) {
    UICore core = mock(UICore.class);
    when(core.getSystemPreferences()).thenReturn(new WProperties());
    try (var gui = mockStatic(GuiUtils.class, CALLS_REAL_METHODS)) {
      gui.when(GuiUtils::getUICore).thenReturn(core);
      LoadingPanel panel = new LoadingPanel(mock(DicomExplorer.class));
      assertEquals(0, visible(panel));
      panel.addTask(failed);
      assertEquals(1, visible(panel));
      when(failed.isDone()).thenReturn(true);
      when(failed.isIncomplete()).thenReturn(true);
      bad.setSeriesLoader(failed);
      panel.removeTask(failed);
      assertEquals(1, visible(panel));
      bad.setSeriesLoader(null);
      panel.refreshDownloads();
      assertEquals(0, visible(panel), "the patient was closed");
    }
  }

  private static long visible(LoadingPanel panel) {
    return Arrays.stream(panel.getComponents()).filter(Component::isVisible).count();
  }
}
