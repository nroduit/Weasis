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

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import net.miginfocom.swing.MigLayout;
import org.weasis.dicom.explorer.Messages;

/**
 * What the explorer shows in place of a blank body when the filter hides every series of the
 * patient: the reason, and the way out.
 */
final class NoMatchPane extends JPanel {

  private final JButton clearButton = new JButton(Messages.common("clear"));

  NoMatchPane(Runnable clear) {
    super(new MigLayout("insets 24lp 8lp 8lp 8lp, fillx, wrap 1", "[fill, grow]")); // NON-NLS
    // The html text wraps in a narrow panel
    JLabel message =
        new JLabel(
            "<html><center>" // NON-NLS
                + Messages.getString("StudyStripPane.no_match")
                + "</center></html>", // NON-NLS
            SwingConstants.CENTER);
    clearButton.addActionListener(_ -> clear.run());
    add(message, "growx, wmin 0"); // NON-NLS
    add(clearButton, "growx 0, alignx center"); // NON-NLS
  }

  JButton clearButton() {
    return clearButton;
  }
}
