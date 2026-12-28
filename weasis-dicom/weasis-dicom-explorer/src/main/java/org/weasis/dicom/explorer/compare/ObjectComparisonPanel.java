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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import net.miginfocom.swing.MigLayout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.ui.editor.SeriesViewer;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.print.SeriesPages;
import org.weasis.dicom.codec.compare.AttributeDifference;
import org.weasis.dicom.codec.compare.ImagePairing;
import org.weasis.dicom.codec.compare.SeriesProfiles;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.compare.ComparisonReference.Pinned;

/**
 * Compares the image that is shown with a reference: the pinned image, the image that faces the
 * shown one in the series of the pinned image, or the image before the shown one. The result
 * follows the shown image.
 */
public final class ObjectComparisonPanel extends JPanel {

  private static final Logger LOGGER = LoggerFactory.getLogger(ObjectComparisonPanel.class);

  /** While the images are scrolled, only the last one is compared. */
  private static final int DELAY_MS = 80;

  /** What the shown image is compared with. */
  private enum Mode {
    PINNED,
    FACING,
    PREVIOUS;

    @Override
    public String toString() {
      return Messages.getString("DicomCompare.mode." + name());
    }
  }

  private record Outcome(Supplier<ComparisonReport> report, String message) {}

  private final transient Supplier<SeriesViewer<?>> viewer;
  private final ComparisonPane pane = new ComparisonPane();
  private final JComboBox<Mode> modes = new JComboBox<>(Mode.values());
  private final JButton pin = new JButton(Messages.getString("DicomCompare.set_reference"));
  private final Timer delay = new Timer(DELAY_MS, _ -> compare());
  private final transient Runnable referenceListener =
      () -> GuiExecutor.execute(this::referenceChanged);

  private transient MediaSeries<?> series;
  private transient MediaElement media;
  private transient Worker worker;
  private boolean swapped;
  private boolean active;

  public ObjectComparisonPanel(Supplier<SeriesViewer<?>> viewer) {
    super(new BorderLayout());
    this.viewer = viewer;
    delay.setRepeats(false);
    pin.setToolTipText(Messages.getString("DicomCompare.set_reference_tip"));
    pin.addActionListener(_ -> pinShown());
    modes.setToolTipText(Messages.getString("DicomCompare.mode_tip"));
    modes.addActionListener(_ -> compare());
    JPanel bar = new JPanel(new MigLayout("ins 5 7 0 7, hidemode 3", "[]8[]")); // NON-NLS
    bar.add(pin);
    bar.add(modes, "wmin 80lp"); // NON-NLS
    add(bar, BorderLayout.NORTH);
    add(pane, BorderLayout.CENTER);
    pane.setSwapAction(
        () -> {
          swapped = !swapped;
          compare();
        });
  }

  @Override
  public void addNotify() {
    super.addNotify();
    ComparisonReference.addListener(referenceListener);
  }

  @Override
  public void removeNotify() {
    ComparisonReference.removeListener(referenceListener);
    delay.stop();
    cancel();
    super.removeNotify();
  }

  /** Shows the comparison of an image; {@code shown} is false while another tab is selected. */
  public void update(MediaSeries<?> newSeries, MediaElement newMedia, boolean shown) {
    series = newSeries;
    media = newMedia;
    active = shown;
    pin.setEnabled(series != null && media != null);
    if (shown) {
      delay.restart();
    }
  }

  private void pinShown() {
    if (series != null && media != null) {
      if (modes.getSelectedItem() == Mode.PREVIOUS) {
        modes.setSelectedItem(Mode.PINNED);
      }
      ComparisonReference.set(series, media);
    }
  }

  private void referenceChanged() {
    if (active && modes.getSelectedItem() != Mode.PREVIOUS) {
      compare();
    }
  }

  private void cancel() {
    if (worker != null) {
      worker.cancel(false);
      worker = null;
    }
  }

  private void compare() {
    cancel();
    if (series == null || media == null) {
      pane.showMessage(Messages.getString("DicomCompare.no_image"));
      return;
    }
    worker = new Worker(series, media, (Mode) modes.getSelectedItem(), swapped, shownOrder());
    worker.execute();
  }

  /** The images in the order of the view that shows them, for the image before. */
  private List<? extends MediaElement> shownOrder() {
    if (viewer.get() instanceof ImageViewerPlugin<?> plugin) {
      ViewCanvas<? extends ImageElement> view = plugin.getSelectedViewCanvas();
      if (view != null && view.getSeries() == series) {
        return SeriesPages.frames(view);
      }
    }
    return SeriesProfiles.objectsOf(series);
  }

  /** Reads and compares the headers in the background. */
  private final class Worker extends SwingWorker<Outcome, Void> {
    private final MediaSeries<?> shownSeries;
    private final MediaElement shown;
    private final Mode mode;
    private final boolean swap;
    private final List<? extends MediaElement> order;

    private Worker(
        MediaSeries<?> shownSeries,
        MediaElement shown,
        Mode mode,
        boolean swap,
        List<? extends MediaElement> order) {
      this.shownSeries = shownSeries;
      this.shown = shown;
      this.mode = mode;
      this.swap = swap;
      this.order = order;
    }

    @Override
    protected Outcome doInBackground() {
      if (mode == Mode.PREVIOUS) {
        int rank = order.indexOf(shown);
        return rank < 1
            ? message("DicomCompare.no_previous")
            : compare(shownSeries, order.get(rank - 1), null);
      }
      Optional<Pinned> pinned = ComparisonReference.get();
      if (pinned.isEmpty()) {
        return message(
            ComparisonReference.wasSet()
                ? "DicomCompare.reference_closed"
                : "DicomCompare.no_reference");
      }
      Pinned reference = pinned.get();
      if (mode == Mode.PINNED) {
        return reference.media() == shown
            ? message("DicomCompare.is_reference")
            : compare(reference.series(), reference.media(), null);
      }
      if (reference.series() == shownSeries) {
        return message("DicomCompare.same_series");
      }
      return ImagePairing.find(shown, shownSeries, reference.series())
          .map(facing -> compare(reference.series(), facing.image(), facing.rule()))
          .orElseGet(() -> message("DicomCompare.no_facing"));
    }

    private static Outcome message(String key) {
      return new Outcome(null, Messages.getString(key));
    }

    private Outcome compare(
        MediaSeries<?> referenceSeries, MediaElement reference, ImagePairing.Rule rule) {
      List<AttributeDifference> result =
          swap
              ? MetadataComparisons.objects(shown, reference)
              : MetadataComparisons.objects(reference, shown);
      return new Outcome(
          () -> {
            List<String> notices = new ArrayList<>();
            if (rule != null) {
              notices.add(Messages.getString("DicomCompare.rule." + rule.name()));
            }
            String a = ComparisonReports.imageLabel(referenceSeries, reference);
            String b = ComparisonReports.imageLabel(shownSeries, shown);
            return ComparisonReports.objects(swap ? b : a, swap ? a : b, notices, result);
          },
          null);
    }

    @Override
    protected void done() {
      if (worker != this) {
        return;
      }
      worker = null;
      try {
        Outcome outcome = get();
        if (outcome.report() == null) {
          pane.showMessage(outcome.message());
        } else {
          pane.show(outcome.report());
        }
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
