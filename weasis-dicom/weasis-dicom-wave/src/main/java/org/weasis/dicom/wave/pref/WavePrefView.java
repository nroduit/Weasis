/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wave.pref;

import java.awt.FlowLayout;
import java.util.List;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import org.weasis.core.api.gui.util.AbstractItemDialogPage;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.core.ui.pref.PreferenceDialog;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.wave.Messages;
import org.weasis.dicom.wave.QtcFormula;
import org.weasis.dicom.wave.WaveContainer;
import org.weasis.dicom.wave.WaveFactory;
import org.weasis.dicom.wave.WavePalette;
import org.weasis.dicom.wave.WaveSettings;

/** The reference QT correction and the paper of the waveform viewer. */
public class WavePrefView extends AbstractItemDialogPage {

  /** The title and the position of the page in the preference tree, known before it is built. */
  public static final String PAGE_TITLE = WaveFactory.NAME;

  public static final int PAGE_POSITION = 508;

  private final JComboBox<QtcFormula> formula = new JComboBox<>(QtcFormula.values());
  private final JComboBox<String> paper =
      new JComboBox<>(
          new String[] {
            Messages.getString("WavePrefView.paper_theme"),
            Messages.getString("WavePrefView.paper_light"),
            Messages.getString("WavePrefView.paper_dark")
          });

  public WavePrefView() {
    super(PAGE_TITLE, PAGE_POSITION);
    initGUI();
    load();
  }

  private void initGUI() {
    add(GuiUtils.boxVerticalStrut(BLOCK_SEPARATOR));
    formula.setToolTipText(Messages.getString("WavePrefView.qtc_tip"));
    paper.setToolTipText(Messages.getString("WavePrefView.paper_tip"));

    JPanel intervals = GuiUtils.getVerticalBoxLayoutPanel();
    intervals.setBorder(GuiUtils.getTitledBorder(Messages.getString("WavePrefView.intervals")));
    intervals.add(
        row(new JLabel(Messages.getString("WavePrefView.qtc") + StringUtil.COLON), formula));
    add(intervals);
    add(GuiUtils.boxVerticalStrut(BLOCK_SEPARATOR));

    JPanel display = GuiUtils.getVerticalBoxLayoutPanel();
    display.setBorder(GuiUtils.getTitledBorder(Messages.getString("WavePrefView.display")));
    display.add(
        row(new JLabel(Messages.getString("WavePrefView.paper") + StringUtil.COLON), paper));
    add(display);

    add(GuiUtils.boxYLastElement(LAST_FILLER_HEIGHT));
    getProperties().setProperty(PreferenceDialog.KEY_SHOW_RESTORE, Boolean.TRUE.toString());
  }

  private static JPanel row(JComponent... components) {
    JPanel panel =
        GuiUtils.getFlowLayoutPanel(FlowLayout.LEADING, ITEM_SEPARATOR_SMALL, ITEM_SEPARATOR);
    panel.add(GuiUtils.boxHorizontalStrut(ITEM_SEPARATOR - ITEM_SEPARATOR_SMALL));
    for (JComponent c : components) {
      panel.add(c);
    }
    return panel;
  }

  // The values in force; a locked setting is shown but cannot be changed
  private void load() {
    formula.setSelectedItem(QtcFormula.of(Settings.get(WaveSettings.QTC_FORMULA)));
    paper.setSelectedIndex(WavePalette.Tone.of(Settings.get(WaveSettings.PAPER_TONE)).ordinal());
    formula.setEnabled(!Settings.isLocked(WaveSettings.QTC_FORMULA));
    paper.setEnabled(!Settings.isLocked(WaveSettings.PAPER_TONE));
  }

  @Override
  public void closeAdditionalWindow() {
    QtcFormula chosen = (QtcFormula) formula.getSelectedItem();
    WavePalette.Tone tone = WavePalette.Tone.values()[Math.max(0, paper.getSelectedIndex())];
    Settings.set(WaveSettings.QTC_FORMULA, chosen.name().toLowerCase(java.util.Locale.ROOT));
    Settings.set(WaveSettings.PAPER_TONE, tone.name().toLowerCase(java.util.Locale.ROOT));
    // The open viewers follow
    List<ViewerPlugin<?>> plugins = GuiUtils.getUICore().getViewerPlugins();
    synchronized (plugins) {
      for (ViewerPlugin<?> plugin : plugins) {
        if (plugin instanceof WaveContainer container && container.getWaveView() != null) {
          container.getWaveView().setQtcFormula(chosen);
          container.getWaveView().setPaperTone(tone);
        }
      }
    }
    GuiUtils.getUICore().saveSystemPreferences();
  }

  @Override
  public void resetToDefaultValues() {
    Settings.reset(WaveSettings.QTC_FORMULA);
    Settings.reset(WaveSettings.PAPER_TONE);
    load();
  }
}
