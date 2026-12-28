/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer;

import java.awt.Component;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import javax.swing.JCheckBox;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextPane;
import javax.swing.border.EmptyBorder;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.util.StringUtil;
import org.weasis.core.util.StringUtil.Suffix;
import org.weasis.dicom.explorer.main.DicomExplorer;

/**
 * Something a load could not do. It is shown at the bottom of the explorer, where it waits for the
 * user without stopping the work, or in a dialog when the explorer is not on the screen.
 *
 * @param title what happened, on one line
 * @param details the explanation, in HTML
 * @param retry starts the load again, null when that would not help
 */
public record LoadProblem(Kind kind, String title, String details, Runnable retry) {

  private static final int MAX_REASON = 200;

  public enum Kind {
    ERROR,
    /** Valid files no viewer can show; the user can ask not to be told anymore. */
    UNSUPPORTED
  }

  public LoadProblem {
    Objects.requireNonNull(kind);
    Objects.requireNonNull(title);
    Objects.requireNonNull(details);
  }

  /**
   * @param reason the explanation as plain text, such as the message of a server; it can be null
   */
  public static LoadProblem error(String title, String reason, Runnable retry) {
    return new LoadProblem(Kind.ERROR, title, toHtml(reason), retry);
  }

  static String toHtml(String text) {
    String cut =
        StringUtil.getTruncatedString(
            StringUtil.getEmptyStringIfNull(text), MAX_REASON, Suffix.THREE_PTS);
    return cut.replace("&", "&amp;") // NON-NLS
        .replace("<", "&lt;") // NON-NLS
        .replace(">", "&gt;") // NON-NLS
        .replace("\n", "<br>"); // NON-NLS
  }

  /** Shows the problem; called from any thread. */
  public void report() {
    GuiExecutor.execute(
        () -> {
          if (GuiUtils.getUICore().getExplorerPlugin(DicomExplorer.NAME)
                  instanceof DicomExplorer explorer
              && explorer.showProblem(this)) {
            return;
          }
          showDetails(GuiUtils.getUICore().getActiveWindow(), List.of(this));
        });
  }

  /** The dialog with the explanation of each problem. */
  public static void showDetails(Component parent, List<LoadProblem> problems) {
    String html =
        problems.stream()
            .map(p -> "<p><b>%s</b><br>%s</p>".formatted(toHtml(p.title), p.details)) // NON-NLS
            .collect(Collectors.joining("<br>")); // NON-NLS
    JTextPane text = GuiUtils.getPanelWithHyperlink(html);
    text.setBorder(new EmptyBorder(5, 5, 15, 5));
    JPanel panel = GuiUtils.getVerticalBoxLayoutPanel(text);
    JCheckBox dontShowAgain =
        new JCheckBox(Messages.getString("dicom.unsupported.dont.show.again"));
    if (problems.stream().anyMatch(p -> p.kind == Kind.UNSUPPORTED)) {
      panel.add(dontShowAgain);
    }
    boolean error = problems.stream().anyMatch(p -> p.kind == Kind.ERROR);
    List<Runnable> retries =
        problems.stream().map(LoadProblem::retry).filter(Objects::nonNull).toList();
    String close = Messages.getString("LoadProblem.close");
    Object[] options =
        retries.isEmpty()
            ? new Object[] {close}
            : new Object[] {Messages.getString("LoadProblem.retry"), close};
    int answer =
        JOptionPane.showOptionDialog(
            WinUtil.getValidComponent(parent),
            panel,
            Messages.getString("DicomImport.imp_dicom"),
            JOptionPane.DEFAULT_OPTION,
            error ? JOptionPane.ERROR_MESSAGE : JOptionPane.INFORMATION_MESSAGE,
            null,
            options,
            close);
    if (dontShowAgain.isSelected()) {
      GuiUtils.getUICore()
          .getSystemPreferences()
          .putBooleanProperty(LoadDicom.SHOW_UNSUPPORTED_SOP_CLASS_INFO, false);
    }
    if (answer == 0 && !retries.isEmpty()) {
      retries.forEach(Runnable::run);
    }
  }
}
