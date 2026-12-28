/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.compare;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import net.miginfocom.swing.MigLayout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.compare.SeriesProfiles;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.compare.MetadataComparisons.PatientCheck;
import org.weasis.dicom.explorer.compare.MetadataComparisons.StudyComparison;

/**
 * A window with one comparison asked from the explorer. The headers are read in the background and
 * the reading stops when the window is closed; the result follows the images that arrive later.
 */
public final class ComparisonWindow {

  private static final Logger LOGGER = LoggerFactory.getLogger(ComparisonWindow.class);

  /** How often the window looks for images added since its result. */
  private static final int FOLLOW_MS = 2000;

  /** Computes a result off the event dispatch thread and tells how to show it. */
  @FunctionalInterface
  private interface Computation {
    Supplier<ComparisonReport> compute(BooleanSupplier cancelled, IntConsumer progress);
  }

  private final JFrame frame;
  private final ComparisonPane pane = new ComparisonPane();
  private final JProgressBar progressBar = new JProgressBar();
  private final JPanel progressPanel =
      new JPanel(new MigLayout("ins 4, fillx", "[grow,fill]4[]")); // NON-NLS
  private final Timer follow = new Timer(FOLLOW_MS, _ -> followSeries());

  private Computation computation;
  private List<MediaSeries<?>> series = List.of();
  private int objects;
  private Worker worker;

  private ComparisonWindow(String title) {
    frame = new JFrame(title);
    frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
    frame.setSize(GuiUtils.getDimension(900, 650));
    frame.setIconImage(ResourceUtil.getIcon(ActionIcon.METADATA).derive(64, 64).getImage());
    JButton cancel = new JButton(Messages.common("cancel"));
    cancel.addActionListener(_ -> stop());
    progressBar.setStringPainted(true);
    progressPanel.add(progressBar);
    progressPanel.add(cancel);
    progressPanel.setVisible(false);
    frame.getContentPane().add(pane, BorderLayout.CENTER);
    frame.getContentPane().add(progressPanel, BorderLayout.SOUTH);
    frame.addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(WindowEvent e) {
            follow.stop();
            stop();
          }
        });
  }

  /** Two series; the first one is the reference. */
  public static void openSeries(DicomSeries reference, DicomSeries compared, Component parent) {
    ComparisonWindow window =
        new ComparisonWindow(Messages.getString("DicomCompare.compare_series"));
    window.compareSeries(reference, compared);
    window.open(parent);
  }

  private void compareSeries(DicomSeries reference, DicomSeries compared) {
    pane.setSwapAction(() -> compareSeries(compared, reference));
    start(
        List.of(reference, compared),
        (cancelled, progress) -> {
          var result = MetadataComparisons.series(reference, compared, cancelled, progress);
          return () -> ComparisonReports.series(reference, compared, result);
        });
  }

  /**
   * What changes inside a series.
   *
   * @param showImage shows an image of the series by its rank, from 0
   */
  public static void openVariation(DicomSeries series, IntConsumer showImage, Component parent) {
    ComparisonWindow window = new ComparisonWindow(Messages.getString("DicomCompare.variation"));
    window.start(
        List.of(series),
        (cancelled, progress) -> {
          var profile = SeriesProfiles.of(series, cancelled, progress);
          return () -> ComparisonReports.variation(series, profile, showImage);
        });
    window.open(parent);
  }

  /** Two studies; the first one is the reference. */
  public static void openStudies(
      DicomModel model, MediaSeriesGroup reference, MediaSeriesGroup compared, Component parent) {
    ComparisonWindow window =
        new ComparisonWindow(Messages.getString("DicomCompare.compare_studies"));
    window.compareStudies(model, reference, compared);
    window.open(parent);
  }

  private void compareStudies(
      DicomModel model, MediaSeriesGroup reference, MediaSeriesGroup compared) {
    pane.setSwapAction(() -> compareStudies(model, compared, reference));
    start(
        List.of(),
        (_, _) -> {
          StudyComparison result = MetadataComparisons.studies(model, reference, compared);
          return () ->
              ComparisonReports.studies(
                  reference, compared, result, (a, b) -> openSeries(a, b, frame));
        });
  }

  /** The identity of a patient over the loaded studies. */
  public static void openPatient(DicomModel model, MediaSeriesGroup patient, Component parent) {
    ComparisonWindow window =
        new ComparisonWindow(Messages.getString("DicomCompare.check_patient"));
    window.pane.showAll();
    window.start(
        List.of(),
        (_, _) -> {
          PatientCheck check = MetadataComparisons.patient(model, List.of(patient));
          return () -> ComparisonReports.patient(model, patient, check);
        });
    window.open(parent);
  }

  private void open(Component parent) {
    GuiUtils.showCenterScreen(frame, parent);
    follow.start();
  }

  private void start(List<MediaSeries<?>> newSeries, Computation newComputation) {
    series = newSeries;
    computation = newComputation;
    restart();
  }

  private void restart() {
    stop();
    objects = countObjects();
    progressBar.setIndeterminate(objects == 0);
    progressBar.setMaximum(objects);
    progressBar.setValue(0);
    progressPanel.setVisible(true);
    worker = new Worker(computation);
    worker.execute();
  }

  private void stop() {
    if (worker != null) {
      worker.cancel(false);
      worker = null;
    }
    progressPanel.setVisible(false);
  }

  private int countObjects() {
    return series.stream().mapToInt(s -> SeriesProfiles.objectsOf(s).size()).sum();
  }

  private void followSeries() {
    if (worker != null || series.isEmpty()) {
      return;
    }
    for (MediaSeries<?> s : series) {
      List<MediaElement> content = SeriesProfiles.objectsOf(s);
      if (content.isEmpty()) {
        follow.stop(); // the series was closed: the result stays readable
        return;
      }
    }
    if (countObjects() != objects) {
      restart();
    }
  }

  private final class Worker extends SwingWorker<Supplier<ComparisonReport>, Integer> {
    private final Computation task;

    private Worker(Computation task) {
      this.task = task;
    }

    @Override
    protected Supplier<ComparisonReport> doInBackground() {
      return task.compute(this::isCancelled, this::publish);
    }

    @Override
    protected void process(List<Integer> chunks) {
      if (worker == this) {
        progressBar.setValue(chunks.getLast());
      }
    }

    @Override
    protected void done() {
      if (worker != this) {
        return;
      }
      worker = null;
      progressPanel.setVisible(false);
      try {
        pane.show(get());
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      } catch (CancellationException e) {
        LOGGER.debug("Comparison canceled");
      } catch (ExecutionException e) {
        LOGGER.error("Cannot compare the attributes", e.getCause());
        pane.showMessage(
            WinUtil.errorLine(Messages.getString("DicomCompare.failed"), e.getCause()));
      }
    }
  }
}
