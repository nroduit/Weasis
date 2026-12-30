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
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import net.miginfocom.swing.MigLayout;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.util.FontItem;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.main.DownloadBatch.Progress;
import org.weasis.dicom.explorer.wado.DownloadManager;
import org.weasis.dicom.explorer.wado.LoadSeries;
import org.weasis.launcher.UiOrientation;

/**
 * All the downloads in one bar: a single button that stops or resumes them, how many series and
 * images are there, and a click on the text to see only the series that are not. Present while
 * series remain to download.
 */
final class DownloadBar extends JPanel {

  private static final int REFRESH_DELAY = 250;
  private static final int BAR_MAX = 1000;

  private final DicomExplorer explorer;
  private final DownloadBatch batch = new DownloadBatch();
  private final JButton button = new JButton();
  private final JButton menuButton = new JButton("⋯");
  private final JLabel title = GuiUtils.disableHtml(new JLabel());
  private final JLabel detail = GuiUtils.disableHtml(new JLabel());
  private final JTextArea reason = new JTextArea();
  private final JProgressBar bar = new JProgressBar(0, BAR_MAX);
  private final Timer timer = new Timer(REFRESH_DELAY, _ -> refresh());
  private final Runnable whenEmpty;
  private Progress shown;
  private List<String> shownReasons = List.of();

  /**
   * @param whenEmpty called when nothing is left to tell
   */
  DownloadBar(DicomExplorer explorer, Runnable whenEmpty) {
    super(new MigLayout("insets 4, gap 0, fillx, hidemode 3", "[]6lp[grow,fill]2lp[]")); // NON-NLS
    this.explorer = Objects.requireNonNull(explorer);
    this.whenEmpty = Objects.requireNonNull(whenEmpty);
    setAlignmentX(LEFT_ALIGNMENT);
    for (JButton b : List.of(button, menuButton)) {
      b.setFocusable(true);
      b.putClientProperty(
          FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    }
    button.addActionListener(_ -> toggleAll());
    menuButton.setToolTipText(Messages.getString("DownloadBar.more"));
    menuButton.addActionListener(_ -> showMenu());
    title.setFont(FontItem.SMALL_SEMIBOLD.getFont());
    detail.setFont(FontItem.MINI.getFont());
    MouseAdapter filter =
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent e) {
            if (SwingUtilities.isLeftMouseButton(e) && shown.unfinished() > 0) {
              explorer.toggleUnfinishedFilter();
            }
          }
        };
    for (JLabel label : List.of(title, detail)) {
      label.addMouseListener(filter);
    }
    bar.setBorderPainted(false);
    add(button, "spany 2"); // NON-NLS
    add(title, "wmin 0"); // NON-NLS
    add(menuButton, "spany 2, wrap"); // NON-NLS
    add(detail, "wmin 0, wrap"); // NON-NLS
    reason.setEditable(false);
    reason.setFocusable(false);
    reason.setLineWrap(true);
    reason.setWrapStyleWord(true);
    reason.setOpaque(false);
    reason.setBorder(null);
    reason.setFont(detail.getFont());
    reason.setVisible(false);
    add(reason, "newline, spanx, growx, wmin 0, hidemode 3"); // NON-NLS
    add(bar, "newline, spanx, growx, h 4lp!, gaptop 3lp"); // NON-NLS
    refresh();
  }

  @Override
  public void addNotify() {
    super.addNotify();
    refresh();
    timer.start();
  }

  @Override
  public void removeNotify() {
    timer.stop();
    super.removeNotify();
  }

  /** Never drives the width of the explorer, and takes all of it. */
  @Override
  public Dimension getMaximumSize() {
    return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
  }

  /** A download ended. */
  void ended(LoadSeries task) {
    batch.ended(task);
    refresh();
  }

  boolean hasMissing() {
    return batch.hasMissing();
  }

  void refresh() {
    Progress progress = batch.update(DownloadManager.getTasks());
    List<String> reasons = reasons(batch.missing());
    if (progress.equals(shown) && reasons.equals(shownReasons)) {
      return;
    }
    shown = progress;
    shownReasons = reasons;
    if (progress.isEmpty() && getParent() != null) {
      whenEmpty.run();
    }
    Transfer.State state = state(progress);
    int done = (int) Math.round(progress.fraction() * BAR_MAX);
    button.setIcon(
        new TransferButton.ButtonIcon(
            new Transfer(state, done, BAR_MAX), GuiUtils.getScaleLength(24)));
    String action =
        Messages.getString(
            switch (state) {
              case IDLE -> "StudyContentTool.download_all";
              case QUEUED, RUNNING -> "DicomExplorer.stop_all";
              case PAUSED -> "DicomExplorer.resume_all";
              case MISSING -> "DownloadBar.retry";
            });
    button.setToolTipText(action);
    button.getAccessibleContext().setAccessibleName(action);
    title.setText(title(progress));
    detail.setText(detail(progress));
    detail.setVisible(!detail.getText().isEmpty());
    // Why images are missing, when the transfer told it: the line wraps, the cause must be read
    boolean explained = state(progress) == Transfer.State.MISSING && !reasons.isEmpty();
    reason.setText(explained ? String.join("\n", reasons) : "");
    reason.setVisible(explained);
    // The series of objects are not in the list of the explorer: there is nothing to filter
    boolean listed = progress.unfinished() > 0;
    for (JLabel label : List.of(title, detail)) {
      label.setCursor(listed ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
      // The title can be cut
      label.setToolTipText(
          listed
              ? UiOrientation.join(
                  " · ",
                  List.of(title.getText(), Messages.getString("DownloadBar.show_unfinished")))
              : title.getText());
    }
    if (!progress.objects().isEmpty()) {
      detail.setToolTipText(objects(progress)); // the text can be cut
    }
    menuButton.setVisible(listed || !progress.objects().isEmpty());
    bar.setValue(done);
    bar.setVisible(progress.series() > 0 || progress.isEmpty());
  }

  /** The distinct reasons the transfers gave for what they miss, in their order. */
  static List<String> reasons(List<LoadSeries> missing) {
    return missing.stream()
        .map(LoadSeries::getFailureReason)
        .filter(StringUtil::hasText)
        .distinct()
        .toList();
  }

  static Transfer.State state(Progress progress) {
    if (progress.remaining() == 0 && (progress.missing() > 0 || !progress.objects().isEmpty())) {
      return Transfer.State.MISSING;
    }
    if (progress.active() > 0 || progress.stopped() == 0) {
      return Transfer.State.RUNNING;
    }
    return progress.started() ? Transfer.State.PAUSED : Transfer.State.IDLE;
  }

  /**
   * "4 of 12 series downloaded", "Paused · 8 series left", "12 series to download", "Images missing
   * in 2 series" or, when only objects are, "Objects missing in 2 series".
   */
  static String title(Progress progress) {
    if (progress.isEmpty()) {
      return Messages.getString("DicomExplorer.loading");
    }
    return switch (state(progress)) {
      case IDLE -> Messages.format("DownloadBar.to_download", progress.remaining());
      case PAUSED -> Messages.format("DownloadBar.paused", progress.remaining());
      case MISSING ->
          progress.missing() > 0
              ? Messages.format("DownloadBar.missing", progress.missing())
              : Messages.format("DownloadBar.objects", progress.objects().size());
      case QUEUED, RUNNING ->
          Messages.format("StudyContentTool.downloaded", progress.complete(), progress.series());
    };
  }

  /** "Objects missing: PR · 40 / 120 images"; the objects first, as nothing else tells them. */
  static String detail(Progress progress) {
    List<String> parts = new ArrayList<>();
    if (!progress.objects().isEmpty()) {
      // The title already tells they are missing when nothing else is
      parts.add(progress.unfinished() > 0 ? objects(progress) : kinds(progress));
    }
    if (progress.totalImages() > 0) {
      parts.add(Messages.format("DownloadBar.images", progress.images(), progress.totalImages()));
    }
    return UiOrientation.join(" · ", parts);
  }

  private static String objects(Progress progress) {
    return Messages.format("DownloadBar.object_kinds", kinds(progress));
  }

  /** The DICOM codes, as in the other menus of the explorer. */
  private static String kinds(Progress progress) {
    return progress.objects().stream().distinct().sorted().collect(Collectors.joining(", "));
  }

  private void toggleAll() {
    switch (state(batch.update(DownloadManager.getTasks()))) {
      case QUEUED, RUNNING -> DownloadManager.stop();
      case IDLE, PAUSED -> DownloadManager.resume();
      case MISSING -> batch.missing().forEach(LoadSeries::resume);
    }
    refresh();
  }

  private void showMenu() {
    MediaSeriesGroup patient = explorer.getSelectedPatient();
    JPopupMenu menu = new JPopupMenu();
    if (patient != null && hasSeveralPatients(patient)) {
      // Named: a series that opens may show another patient while the menu is open
      JMenuItem only =
          new JMenuItem(
              Messages.format(
                  "DownloadBar.only_patient", ItemTexts.formatted(patient, Tag.PatientName)));
      only.addActionListener(_ -> downloadOnly(patient));
      menu.add(only);
    }
    if (shown.unfinished() > 0) {
      JMenuItem unfinished = new JMenuItem(Messages.getString("DownloadBar.show_unfinished"));
      unfinished.addActionListener(_ -> explorer.toggleUnfinishedFilter());
      menu.add(unfinished);
      menu.addSeparator();
    }
    boolean queued = !DownloadManager.getTasks().isEmpty();
    JMenuItem close =
        new JMenuItem(Messages.getString(queued ? "DownloadBar.cancel" : "DownloadBar.hide"));
    close.addActionListener(_ -> close());
    menu.add(close);
    menu.show(menuButton, 0, menuButton.getHeight());
  }

  /**
   * Ends the downloads; the series keep the state of theirs and the button to go on with it. The
   * series of objects have none: the bar goes on telling they miss some, until it is hidden.
   */
  private void close() {
    if (DownloadManager.getTasks().isEmpty()) {
      batch.clear();
    } else {
      DownloadManager.cancelAll();
      batch.clearSeries();
    }
    refresh();
  }

  private static boolean isOf(LoadSeries task, MediaSeriesGroup patient) {
    return patient.equals(task.getPriority().getPatient());
  }

  private static boolean hasSeveralPatients(MediaSeriesGroup patient) {
    List<LoadSeries> tasks = DownloadManager.getTasks();
    return tasks.stream().anyMatch(t -> isOf(t, patient))
        && tasks.stream().anyMatch(t -> !isOf(t, patient));
  }

  /** Stops the downloads of the other patients, and resumes those of this one. */
  private void downloadOnly(MediaSeriesGroup patient) {
    DownloadManager.stop(t -> !isOf(t, patient));
    DownloadManager.resume(t -> isOf(t, patient));
    refresh();
  }
}
