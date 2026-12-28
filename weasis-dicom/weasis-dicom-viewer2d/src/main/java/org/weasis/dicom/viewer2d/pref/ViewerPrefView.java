/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d.pref;

import java.awt.*;
import java.awt.event.ItemEvent;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;
import java.util.Vector;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.weasis.core.api.gui.util.AbstractItemDialogPage;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.Feature;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.SliderChangeListener;
import org.weasis.core.api.image.OpManager;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.image.ZoomOp;
import org.weasis.core.api.image.ZoomOp.Interpolation;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.setting.CoreSettings;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.core.ui.pref.PreferenceDialog;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.display.OverlayOp;
import org.weasis.dicom.viewer2d.EventManager;
import org.weasis.dicom.viewer2d.Messages;
import org.weasis.dicom.viewer2d.PRManager;
import org.weasis.dicom.viewer2d.View2dContainer;
import org.weasis.dicom.viewer2d.View2dFactory;
import org.weasis.dicom.viewer2d.ViewerSettings;

public class ViewerPrefView extends AbstractItemDialogPage {

  /** The title and the position of the page in the preference tree, known before it is built. */
  public static final String PAGE_TITLE = View2dFactory.NAME;

  public static final int PAGE_POSITION = 501;
  private final Hashtable<Integer, JLabel> labels = new Hashtable<>();
  private final List<Feature<? extends SliderChangeListener>> actions =
      List.of(ActionW.WINDOW, ActionW.LEVEL, ActionW.ZOOM, ActionW.ROTATION, ActionW.SCROLL_SERIES);
  private final Map<Feature<?>, Integer> map = new HashMap<>();
  private final JComboBox<Feature<?>> comboBox = new JComboBox<>();
  private final JSlider slider = new JSlider(-100, 100, 0);
  private JComboBox<ZoomOp.Interpolation> comboBoxInterpolation;
  private JCheckBox checkBoxZoomCursor;
  private JTextField prModalities;
  private JCheckBox checkBoxWLcolor;
  private JCheckBox checkBoxLevelInverse;
  private JCheckBox checkBoxApplyPR;
  private final JButton overlayColor;

  public ViewerPrefView() {
    super(PAGE_TITLE, PAGE_POSITION);
    this.overlayColor = new JButton(ResourceUtil.getIcon(ActionIcon.PIPETTE));
    initGUI();
  }

  private void initGUI() {
    labels.put(-100, new JLabel(Messages.getString("ViewerPrefView.low")));
    labels.put(0, new JLabel(Messages.getString("ViewerPrefView.mid")));
    labels.put(100, new JLabel(Messages.getString("ViewerPrefView.high")));

    EventManager eventManager = EventManager.getInstance();
    formatSlider(slider);

    for (Feature<? extends SliderChangeListener> a : actions) {
      eventManager
          .getAction(a)
          .ifPresent(s -> map.put(a, realValueToSlider(s.getMouseSensitivity())));
    }

    comboBox.setModel(new DefaultComboBoxModel<>(new Vector<>(actions)));
    comboBox.addItemListener(
        e -> {
          if (e.getStateChange() == ItemEvent.SELECTED) {
            Object item = e.getItem();
            if (item instanceof Feature<?> a) {
              slider.setValue(map.get(a));
            }
          }
        });
    slider.setValue(map.get(actions.getFirst()));
    slider.addChangeListener(
        e -> {
          Object item = comboBox.getSelectedItem();
          if (item instanceof Feature<?> a) {
            map.put(a, slider.getValue());
          }
        });

    String pickColor = org.weasis.core.Messages.getString("MeasureTool.pick_color");
    overlayColor.setToolTipText(pickColor);
    overlayColor.addActionListener(
        e -> {
          Color newColor =
              JColorChooser.showDialog(
                  SwingUtilities.getWindowAncestor(this), pickColor, getOverlayColor());
          if (newColor != null) {
            GuiUtils.getUICore()
                .getSystemPreferences()
                .putColorProperty(OverlayOp.OVERLAY_COLOR_KEY, newColor);
          }
        });

    JPanel panel = GuiUtils.getVerticalBoxLayoutPanel();
    panel.setBorder(GuiUtils.getTitledBorder(Messages.getString("ViewerPrefView.mouse_sens")));
    panel.add(GuiUtils.getFlowLayoutPanel(comboBox));
    panel.add(GuiUtils.getHorizontalBoxLayoutPanel(ITEM_SEPARATOR, slider));
    panel.add(GuiUtils.boxVerticalStrut(ITEM_SEPARATOR));
    add(panel);
    add(GuiUtils.boxVerticalStrut(BLOCK_SEPARATOR));

    JLabel lblInterpolation = new JLabel(Bundles.field(Messages.common("interpolation")));
    comboBoxInterpolation = new JComboBox<>(ZoomOp.Interpolation.values());
    comboBoxInterpolation.setSelectedIndex(eventManager.getZoomSetting().getInterpolation());

    int shiftX = ITEM_SEPARATOR - ITEM_SEPARATOR_SMALL;
    checkBoxZoomCursor =
        new JCheckBox(
            Messages.getString("ViewerPrefView.zoom_cursor"),
            Settings.get(CoreSettings.ZOOM_AT_CURSOR));
    checkBoxZoomCursor.setToolTipText(Messages.getString("ViewerPrefView.zoom_cursor_tip"));
    checkBoxZoomCursor.setEnabled(!Settings.isLocked(CoreSettings.ZOOM_AT_CURSOR));
    JPanel panel1 = GuiUtils.getVerticalBoxLayoutPanel();
    panel1.add(
        GuiUtils.getFlowLayoutPanel(
            FlowLayout.LEADING,
            ITEM_SEPARATOR_SMALL,
            ITEM_SEPARATOR,
            GuiUtils.boxHorizontalStrut(shiftX),
            lblInterpolation,
            comboBoxInterpolation));
    panel1.add(
        GuiUtils.getFlowLayoutPanel(ITEM_SEPARATOR_SMALL, ITEM_SEPARATOR, checkBoxZoomCursor));
    panel1.setBorder(GuiUtils.getTitledBorder(Messages.common("zoom")));
    add(panel1);
    add(GuiUtils.boxVerticalStrut(BLOCK_SEPARATOR));

    checkBoxWLcolor =
        new JCheckBox(
            Messages.getString("ViewerPrefView.wl_color"),
            eventManager.getOptions().getBooleanProperty(WindowOp.P_APPLY_WL_COLOR, true));
    checkBoxLevelInverse =
        new JCheckBox(
            Messages.getString("ViewerPrefView.inverse_wl"),
            eventManager.getOptions().getBooleanProperty(WindowOp.P_INVERSE_LEVEL, true));
    checkBoxApplyPR =
        new JCheckBox(
            Messages.getString("ViewerPrefView.apply_pr"),
            eventManager.getOptions().getBooleanProperty(PRManager.PR_APPLY, false));

    final JPanel otherPanel = GuiUtils.getVerticalBoxLayoutPanel();
    otherPanel.setBorder(GuiUtils.getTitledBorder(Messages.common("other")));
    otherPanel.add(
        GuiUtils.getFlowLayoutPanel(ITEM_SEPARATOR_SMALL, ITEM_SEPARATOR, checkBoxWLcolor));
    otherPanel.add(
        GuiUtils.getFlowLayoutPanel(ITEM_SEPARATOR_SMALL, ITEM_SEPARATOR, checkBoxLevelInverse));
    otherPanel.add(
        GuiUtils.getFlowLayoutPanel(ITEM_SEPARATOR_SMALL, ITEM_SEPARATOR, checkBoxApplyPR));
    prModalities = new JTextField(Settings.get(ViewerSettings.PR_APPLY_MODALITIES), 12);
    prModalities.setToolTipText(Messages.getString("ViewerPrefView.apply_pr_modalities_tip"));
    prModalities.setEnabled(!Settings.isLocked(ViewerSettings.PR_APPLY_MODALITIES));
    otherPanel.add(
        GuiUtils.getFlowLayoutPanel(
            ITEM_SEPARATOR_LARGE,
            ITEM_SEPARATOR,
            new JLabel(Messages.getString("ViewerPrefView.apply_pr_modalities")),
            prModalities));
    otherPanel.add(
        GuiUtils.getFlowLayoutPanel(new JLabel(Messages.getString("overlay.color")), overlayColor));

    add(otherPanel);

    add(GuiUtils.boxYLastElement(LAST_FILLER_HEIGHT));
    getProperties().setProperty(PreferenceDialog.KEY_SHOW_RESTORE, Boolean.TRUE.toString());
    getProperties()
        .setProperty(
            PreferenceDialog.KEY_HELP,
            "read-studies/open-browse/dicom-2d-viewer/#preferences"); // NON-NLS
  }

  private Color getOverlayColor() {
    return GuiUtils.getUICore()
        .getSystemPreferences()
        .getColorProperty(OverlayOp.OVERLAY_COLOR_KEY, Color.WHITE);
  }

  @Override
  public void closeAdditionalWindow() {
    EventManager eventManager = EventManager.getInstance();
    for (Feature<? extends SliderChangeListener> a : actions) {
      eventManager
          .getAction(a)
          .ifPresent(s -> s.setMouseSensitivity(sliderToRealValue(map.get(a))));
    }

    int interpolationPosition = comboBoxInterpolation.getSelectedIndex();
    eventManager.getZoomSetting().setInterpolation(interpolationPosition);
    if (!Settings.isLocked(CoreSettings.ZOOM_AT_CURSOR)) {
      Settings.set(CoreSettings.ZOOM_AT_CURSOR, checkBoxZoomCursor.isSelected());
    }
    boolean applyWLcolor = checkBoxWLcolor.isSelected();
    eventManager.getOptions().putBooleanProperty(WindowOp.P_APPLY_WL_COLOR, applyWLcolor);

    eventManager.getOptions().putBooleanProperty(PRManager.PR_APPLY, checkBoxApplyPR.isSelected());
    if (!Settings.isLocked(ViewerSettings.PR_APPLY_MODALITIES)) {
      Settings.set(ViewerSettings.PR_APPLY_MODALITIES, prModalities.getText().trim());
    }
    eventManager
        .getOptions()
        .putBooleanProperty(WindowOp.P_INVERSE_LEVEL, checkBoxLevelInverse.isSelected());
    ImageViewerPlugin<DicomImageElement> view = eventManager.getSelectedView2dContainer();
    if (view != null) {
      view.setMouseActions(eventManager.getMouseActions());
    }

    Interpolation inter = Interpolation.fromPosition(interpolationPosition);
    List<ViewerPlugin<?>> viewerPlugins = GuiUtils.getUICore().getViewerPlugins();
    synchronized (viewerPlugins) {
      for (final ViewerPlugin<?> p : viewerPlugins) {
        if (p instanceof View2dContainer viewer) {
          for (ViewCanvas<DicomImageElement> v : viewer.getImagePanels()) {
            OpManager disOp = v.getDisplayOpManager();
            disOp.setParamValue(WindowOp.OP_NAME, WindowOp.P_APPLY_WL_COLOR, applyWLcolor);
            v.changeZoomInterpolation(inter);
          }
        }
      }
    }

    GuiUtils.getUICore().saveSystemPreferences();
  }

  @Override
  public void resetToDefaultValues() {
    map.put(ActionW.WINDOW, realValueToSlider(1.25));
    map.put(ActionW.LEVEL, realValueToSlider(1.25));
    map.put(ActionW.SCROLL_SERIES, realValueToSlider(0.1));
    map.put(ActionW.ROTATION, realValueToSlider(0.25));
    map.put(ActionW.ZOOM, realValueToSlider(0.1));
    slider.setValue(map.get((Feature<?>) comboBox.getSelectedItem()));

    comboBoxInterpolation.setSelectedItem(Interpolation.BILINEAR);
    if (!Settings.isLocked(CoreSettings.ZOOM_AT_CURSOR)) {
      checkBoxZoomCursor.setSelected(CoreSettings.ZOOM_AT_CURSOR.defaultValue());
    }

    // Get the default server configuration and if no value take the default value in parameter.
    WProperties properties = EventManager.getInstance().getOptions();
    properties.resetProperty(WindowOp.P_APPLY_WL_COLOR, Boolean.TRUE.toString());

    checkBoxWLcolor.setSelected(properties.getBooleanProperty(WindowOp.P_APPLY_WL_COLOR, true));
    checkBoxLevelInverse.setSelected(properties.getBooleanProperty(WindowOp.P_INVERSE_LEVEL, true));
    checkBoxApplyPR.setSelected(properties.getBooleanProperty(PRManager.PR_APPLY, false));
    if (!Settings.isLocked(ViewerSettings.PR_APPLY_MODALITIES)) {
      prModalities.setText(ViewerSettings.PR_APPLY_MODALITIES.defaultValue());
    }
    GuiUtils.getUICore()
        .getSystemPreferences()
        .putColorProperty(OverlayOp.OVERLAY_COLOR_KEY, Color.WHITE);
  }

  private void formatSlider(JSlider slider) {
    slider.setPaintTicks(true);
    slider.setMajorTickSpacing(100);
    slider.setMinorTickSpacing(5);
    slider.setLabelTable(labels);
    slider.setPaintLabels(true);
  }

  private static double sliderToRealValue(int value) {
    return Math.pow(10, value * 3.0 / 100.0);
  }

  private static int realValueToSlider(double value) {
    return (int) (Math.log10(value) * 100.0 / 3.0);
  }
}
