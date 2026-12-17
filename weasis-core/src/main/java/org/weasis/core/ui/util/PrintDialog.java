/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.util;

import java.awt.FlowLayout;
import java.awt.Window;
import java.util.Objects;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import org.weasis.core.Messages;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.ui.editor.image.ImageViewerEventManager;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.ViewCanvas;

/**
 * @author Marcelo Porto (marcelo@animati.com.br)
 * @author Nicolas Roduit
 */
public class PrintDialog<I extends ImageElement> extends JDialog {

  private final JCheckBox annotationsCheckBox =
      new JCheckBox(Messages.getString("PrintDialog.annotate"));
  private final JComboBox<String> positionComboBox = new JComboBox<>();
  private final JCheckBox selectedViewCheckbox =
      new JCheckBox(Messages.getString("PrintDialog.selected_view"));
  private final JComboBox<PrintOptions.DotPerInches> comboBoxDPI = new JComboBox<>();
  private final MaskingProfileSelector maskingProfile = new MaskingProfileSelector();
  private final ImageViewerEventManager<I> eventManager;

  /** Creates new form PrintDialog */
  public PrintDialog(Window parent, String title, ImageViewerEventManager<I> eventManager) {
    super(parent, title, ModalityType.APPLICATION_MODAL);
    this.eventManager = eventManager;
    boolean layout = eventManager.getSelectedView2dContainer().getLayoutModel().getCellCount() > 1;
    initComponents(layout);
    pack();
  }

  private void initComponents(boolean layout) {
    JPanel panel = new JPanel();
    panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));

    panel.setBorder(GuiUtils.getEmptyBorder(10, 20, 10, 20));

    JLabel positionLabel = new JLabel(Bundles.field(Messages.getString("PrintDialog.pos")));
    positionComboBox.setModel(
        new DefaultComboBoxModel<>(
            new String[] {
              Messages.getString("PrintDialog.center"), Messages.getString("PrintDialog.top")
            }));
    panel.add(GuiUtils.getFlowLayoutPanel(2, 5, positionLabel, positionComboBox));

    JLabel label = new JLabel(Bundles.field(Messages.getString("PrintDialog.dpi")));
    comboBoxDPI.setModel(new DefaultComboBoxModel<>(PrintOptions.DotPerInches.values()));
    comboBoxDPI.setSelectedItem(PrintOptions.DotPerInches.DPI_150);
    panel.add(GuiUtils.getFlowLayoutPanel(2, 5, label, comboBoxDPI));

    annotationsCheckBox.setSelected(true);
    panel.add(GuiUtils.getFlowLayoutPanel(2, 5, annotationsCheckBox));
    panel.add(GuiUtils.getFlowLayoutPanel(2, 5, maskingProfile.createLabel(), maskingProfile));
    ViewCanvas<I> view = eventManager.getSelectedViewPane();
    panel.add(
        GuiUtils.getFlowLayoutPanel(
            2,
            5,
            MaskingProfileSelector.createReviewWarning(
                view == null ? null : view.getImage(), view == null ? null : view.getSeries())));

    if (layout) {
      panel.add(GuiUtils.getFlowLayoutPanel(2, 5, selectedViewCheckbox));
    }

    JButton cancelButton = new JButton(Messages.getString("PrintDialog.cancel"));
    cancelButton.addActionListener(e -> dispose());

    JButton printButton = new JButton(Messages.getString("PrintDialog.print"));
    printButton.addActionListener(e -> printAction());
    getRootPane().setDefaultButton(printButton);

    panel.add(GuiUtils.boxYLastElement(15));
    panel.add(
        GuiUtils.getFlowLayoutPanel(
            FlowLayout.TRAILING, 2, 5, printButton, GuiUtils.boxHorizontalStrut(20), cancelButton));
    setContentPane(panel);
    pack();
  }

  private void printAction() {
    PrintOptions printOptions = new PrintOptions();
    printOptions.setShowingAnnotations(annotationsCheckBox.isSelected());
    printOptions.setDpi((PrintOptions.DotPerInches) comboBoxDPI.getSelectedItem());
    printOptions.setCenter(
        Objects.equals(
            positionComboBox.getSelectedItem(), Messages.getString("PrintDialog.center")));

    ImageViewerPlugin<I> container = eventManager.getSelectedView2dContainer();
    ViewCanvas<I> selectedView = eventManager.getSelectedViewPane();
    boolean singleView = selectedViewCheckbox.isSelected();

    if (container == null
        || container.getImagePanels().isEmpty()
        || (singleView && selectedView == null)) {
      JOptionPane.showMessageDialog(
          WinUtil.getValidComponent(this),
          Messages.getString("PrintDialog.no_print"),
          null,
          JOptionPane.ERROR_MESSAGE);
      dispose();
      return;
    }
    dispose();

    // One view or several views
    ExportLayout<I> layout =
        singleView ? new ExportLayout<>(selectedView) : new ExportLayout<>(container);
    if (!layout.hasContent()) {
      layout.dispose();
      JOptionPane.showMessageDialog(
          // this dialog is disposed by now: over the window it was opened from
          WinUtil.getValidComponent(getOwner()),
          Messages.getString("PrintDialog.no_print"),
          null,
          JOptionPane.ERROR_MESSAGE);
      return;
    }

    ImagePrint print = new ImagePrint(layout, printOptions);
    // PrinterJob renders the pages on this thread, so the mask is bound for the whole job
    maskingProfile.runMaskedAction(print::print);
    layout.dispose();
  }
}
