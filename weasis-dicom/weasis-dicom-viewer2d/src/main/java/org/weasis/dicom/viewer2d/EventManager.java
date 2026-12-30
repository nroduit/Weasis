/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d;

import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.DataBuffer;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.prefs.Preferences;
import javax.swing.BoundedRangeModel;
import javax.swing.ButtonGroup;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JSeparator;
import javax.swing.KeyStroke;
import org.dcm4che3.data.Tag;
import org.dcm4che3.img.data.PrDicomObject;
import org.dcm4che3.img.lut.PresetWindowLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.explorer.DataExplorerView;
import org.weasis.core.api.gui.Insertable.Type;
import org.weasis.core.api.gui.InsertableUtil;
import org.weasis.core.api.gui.layout.MigLayoutModel;
import org.weasis.core.api.gui.util.ActionState;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.BasicActionState;
import org.weasis.core.api.gui.util.CineClock;
import org.weasis.core.api.gui.util.CinePlayer;
import org.weasis.core.api.gui.util.CineTimeline;
import org.weasis.core.api.gui.util.ComboItemListener;
import org.weasis.core.api.gui.util.DecFormatter;
import org.weasis.core.api.gui.util.Feature;
import org.weasis.core.api.gui.util.Feature.BasicActionStateValue;
import org.weasis.core.api.gui.util.Feature.SliderChangeListenerValue;
import org.weasis.core.api.gui.util.Filter;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.KeyBinding;
import org.weasis.core.api.gui.util.RadioMenuItem;
import org.weasis.core.api.gui.util.ShortcutActions;
import org.weasis.core.api.gui.util.ShortcutManager;
import org.weasis.core.api.gui.util.SliderChangeListener;
import org.weasis.core.api.gui.util.SliderCineListener;
import org.weasis.core.api.gui.util.SliderCineListener.TIME;
import org.weasis.core.api.gui.util.ToggleButtonListener;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.image.FilterOp;
import org.weasis.core.api.image.ImageOpNode;
import org.weasis.core.api.image.OpManager;
import org.weasis.core.api.image.PseudoColorOp;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.image.lut.ColorMapRegistry;
import org.weasis.core.api.image.util.KernelData;
import org.weasis.core.api.image.util.Unit;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.media.data.MaskingModelRegistry;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.media.data.SeriesComparator;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.service.AuditLog;
import org.weasis.core.api.service.BundlePreferences;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.setting.CoreSettings;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.ui.editor.Relevance;
import org.weasis.core.ui.editor.SeriesViewerEvent;
import org.weasis.core.ui.editor.SeriesViewerEvent.EVENT;
import org.weasis.core.ui.editor.image.Calibration;
import org.weasis.core.ui.editor.image.ImageViewerEventManager;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.SynchCineEvent;
import org.weasis.core.ui.editor.image.SynchEvent;
import org.weasis.core.ui.editor.image.SynchManager;
import org.weasis.core.ui.editor.image.SynchView;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.core.ui.editor.image.ViewportPane;
import org.weasis.core.ui.editor.image.ZoomToolBar;
import org.weasis.core.ui.editor.image.lut.ColorMapRadioMenu;
import org.weasis.core.ui.editor.image.lut.LutNames;
import org.weasis.core.ui.launcher.Launcher;
import org.weasis.core.ui.model.utils.bean.PanPoint;
import org.weasis.core.util.LangUtil;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.CineTiming;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.PRSpecialElement;
import org.weasis.dicom.codec.PresentationStateReader;
import org.weasis.dicom.codec.SortSeriesStack;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TimeAxis;
import org.weasis.dicom.codec.display.PresetNames;
import org.weasis.dicom.codec.display.WindowPresetRegistry;
import org.weasis.dicom.codec.geometry.ImageOrientation;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.LoadLocalDicom;
import org.weasis.dicom.explorer.exp.DicomExportAction;
import org.weasis.dicom.explorer.main.DicomExplorer;
import org.weasis.dicom.explorer.main.DicomExplorer.ListPosition;
import org.weasis.dicom.viewer2d.fusion.FusionAction;
import org.weasis.dicom.viewer2d.fusion.FusionController;
import org.weasis.dicom.viewer2d.fusion.FusionOp;
import org.weasis.dicom.viewer2d.fusion.FusionOpacityListener;
import org.weasis.dicom.viewer2d.fusion.FusionWindow;
import org.weasis.dicom.viewer2d.fusion.FusionWindowListener;
import org.weasis.dicom.viewer2d.mip.MipMenu;
import org.weasis.dicom.viewer2d.mip.MipView;
import org.weasis.dicom.viewer2d.mip.Slab;
import org.weasis.dicom.viewer2d.mpr.MprAxis;
import org.weasis.dicom.viewer2d.mpr.MprContainer;
import org.weasis.dicom.viewer2d.mpr.MprController;
import org.weasis.dicom.viewer2d.mpr.MprView;
import org.weasis.dicom.viewer2d.mpr.ReformatMenu;
import org.weasis.dicom.viewer2d.mpr.ReformatService;
import org.weasis.dicom.viewer2d.mpr.Volume;
import org.weasis.dicom.viewer2d.subtraction.FrameMask;
import org.weasis.dicom.viewer2d.subtraction.SubtractionAction;
import org.weasis.dicom.viewer2d.subtraction.SubtractionController;
import org.weasis.dicom.viewer2d.subtraction.SubtractionService;
import org.weasis.dicom.viewer2d.subtraction.SubtractionView;
import org.weasis.opencv.data.PlanarImage;
import org.weasis.opencv.op.ImageConversion;
import org.weasis.opencv.op.lut.ByteLut;
import org.weasis.opencv.op.lut.ColorLut;
import org.weasis.opencv.op.lut.DefaultWlPresentation;
import org.weasis.opencv.op.lut.LutShape;

/**
 * The event processing center for this application. This class responses for loading data sets,
 * processing the events from the utility menu that includes changing the operation scope, the
 * layout, window/level, rotation angle, zoom factor, starting/stoping the cining-loop etc.
 */
public class EventManager extends ImageViewerEventManager<DicomImageElement>
    implements ActionListener {
  private static final Logger LOGGER = LoggerFactory.getLogger(EventManager.class);

  /** The single instance of this singleton class. */
  private static EventManager instance;

  // Opacity actions are kept typed so their title can follow the real modality of each fused layer.
  private final ShortcutActions dicomShortcuts = buildDicomShortcuts();
  private final ShortcutActions mprShortcuts = buildMprShortcuts();
  private final FusionOpacityListener fusionBaseOpacity;
  private final FusionOpacityListener fusionOverlayOpacity;
  private final FusionWindowListener fusionWindowTop = new FusionWindowListener();

  /**
   * Return the single instance of this class. This method guarantees the singleton property of this
   * class.
   */
  public static synchronized EventManager getInstance() {
    if (instance == null) {
      instance = new EventManager();
    }
    return instance;
  }

  /** The default private constructor to guarantee the singleton property of this class. */
  private EventManager() {
    // Initialize actions with a null value. These are used by mouse or keyevent actions.
    setAction(new BasicActionState(ActionW.WINLEVEL));
    setAction(new BasicActionState(ActionW.CONTEXTMENU));
    setAction(new BasicActionState(ActionW.NO_ACTION));
    setAction(new BasicActionState(ActionW.DRAW));
    setAction(new BasicActionState(ActionW.MEASURE));
    setAction(new BasicActionState(ActionW.VOLUME));
    setAction(new BasicActionState(MipMenu.AVAILABLE));

    setAction(getMoveTroughSliceAction(20.0, TIME.SECOND, 0.1));
    setAction(newScrollTimeAction());
    setAction(newLoopSweepAction());
    setAction(newWindowAction());
    setAction(newLevelAction());
    setAction(newRotateAction());
    setAction(newZoomAction());

    setAction(newFlipAction());
    setAction(newInverseLutAction());
    setAction(newInverseStackAction());
    setAction(newLensAction());
    setAction(newLensZoomAction());
    setAction(newDrawOnlyOnceAction());
    setAction(newDefaultPresetAction());

    setAction(newPresetAction());
    setAction(newLutShapeAction());
    setAction(newLutAction());
    setAction(newFilterAction());
    setAction(newSortStackAction());
    setAction(newLayoutAction(View2dContainer.DEFAULT_LAYOUT_LIST.toArray(new MigLayoutModel[0])));
    setAction(newSynchAction(SynchView.DEFAULT_STACK));
    setAction(newSynchModeAction());
    setAction(newMeasurementAction());
    setAction(newDrawAction());
    setAction(newSpatialUnit(Unit.values()));
    setAction(newPanAction());
    setAction(newCrosshairAction());
    setAction(new BasicActionState(ActionW.RESET));
    setAction(new BasicActionState(ActionW.SHOW_HEADER));

    setAction(newKOToggleAction());
    setAction(newKOFilterAction());
    setAction(newKOSelectionAction());

    setAction(newFusionEnableAction());
    setAction(newFusionSeriesAction());
    setAction(newFusionLutAction());
    setAction(newSubtractionPreviewAction());
    setAction(newSubtractionMaskAction());
    setAction(newSubtractionFactorAction());
    setAction(newSubtractionMotionAction());
    setAction(newSubtractionShiftAction(SubtractionAction.SHIFT_ROWS));
    setAction(newSubtractionShiftAction(SubtractionAction.SHIFT_COLUMNS));
    fusionBaseOpacity =
        new FusionOpacityListener(
            FusionAction.BASE_OPACITY,
            FusionOp.P_OPACITY_BASE,
            FusionOp.DEFAULT_BASE_OPACITY,
            "CT"); // NON-NLS
    fusionOverlayOpacity =
        new FusionOpacityListener(
            FusionAction.OVERLAY_OPACITY,
            FusionOp.P_OPACITY_OVERLAY,
            FusionOp.DEFAULT_OVERLAY_OPACITY,
            "PT"); // NON-NLS
    setAction(fusionBaseOpacity);
    setAction(fusionOverlayOpacity);
    setAction(fusionWindowTop);

    // The regions of the device library depend on the mask in force and on the document itself
    IdentityMask.addChangeListener(() -> GuiExecutor.execute(RedactionToolBar::refreshOpenViews));
    MaskingModelRegistry.getInstance()
        .addListener(() -> GuiExecutor.execute(RedactionToolBar::refreshOpenViews));

    String plugInId = GuiUtils.getUICore().getPluginManager().getPluginId(this.getClass());
    Preferences prefs = BundlePreferences.getDefaultPreferences(plugInId);
    zoomSetting.applyPreferences(prefs);
    mouseActions.applyPreferences(prefs);

    if (prefs != null) {
      Preferences prefNode = prefs.node("mouse.sensivity");
      getSliderPreference(prefNode, ActionW.WINDOW, 1.25);
      getSliderPreference(prefNode, ActionW.LEVEL, 1.25);
      getSliderPreference(prefNode, ActionW.SCROLL_SERIES, 0.1);
      getSliderPreference(prefNode, ActionW.ROTATION, 0.25);
      getSliderPreference(prefNode, ActionW.ZOOM, 0.1);

      /*
       * Get first the local value if existed, otherwise try to get the default server configuration and finally if
       * no value take the default value in parameter.
       */
      prefNode = prefs.node("other"); // NON-NLS
      WProperties.setProperty(
          options, WindowOp.P_APPLY_WL_COLOR, prefNode, Boolean.TRUE.toString());
      WProperties.setProperty(options, WindowOp.P_INVERSE_LEVEL, prefNode, Boolean.TRUE.toString());
      WProperties.setProperty(options, PRManager.PR_APPLY, prefNode, Boolean.FALSE.toString());

      WProperties.setProperty(options, View2d.P_CROSSHAIR_MODE, prefNode, "1");
      WProperties.setProperty(options, View2d.P_CROSSHAIR_CENTER_GAP, prefNode, "40");
    }

    initializeParameters();
    declareRelevance();
  }

  /** The content capabilities the core actions need, for the contextual workspace. */
  private static void declareRelevance() {
    Relevance.registerAction(ActionW.VOLUME.cmd(), Relevance.VOLUME);
    Relevance.registerAction(ActionW.CINESTART.cmd(), Relevance.TEMPORAL);
    Relevance.registerAction(ActionW.CINESTOP.cmd(), Relevance.TEMPORAL);
    Relevance.registerAction(ActionW.KO_FILTER.cmd(), Relevance.objects("KO")); // NON-NLS
    Relevance.registerAction(ActionW.KO_SELECTION.cmd(), Relevance.objects("KO")); // NON-NLS
  }

  private void initializeParameters() {
    enableActions(false);
  }

  private ComboItemListener<KernelData> newFilterAction() {
    return new ComboItemListener<>(
        ActionW.FILTER, KernelData.getAllFilters().toArray(new KernelData[0])) {

      @Override
      public void itemStateChanged(Object object) {
        if (object instanceof KernelData) {
          firePropertyChange(
              ActionW.SYNCH.cmd(),
              null,
              new SynchEvent(getSelectedViewPane(), action.cmd(), object));
        }
      }
    };
  }

  protected SynchManager<DicomImageElement> createSynchManager() {
    return new DicomSynchManager(this);
  }

  @Override
  protected SliderCineListener getMoveTroughSliceAction(
      double speed, TIME time, double mouseSensitivity) {
    return new SliderCineListener(ActionW.SCROLL_SERIES, 1, 2, 1, speed, time, mouseSensitivity) {

      @Override
      public void stateChanged(BoundedRangeModel model) {

        ViewCanvas<DicomImageElement> view2d = null;
        Series<DicomImageElement> series = null;
        SynchCineEvent mediaEvent = null;
        DicomImageElement image = null;
        Optional<ToggleButtonListener> defaultPresetAction = getAction(ActionW.DEFAULT_PRESET);
        boolean isDefaultPresetSelected =
            defaultPresetAction.isEmpty() || defaultPresetAction.get().isSelected();

        if (selectedView2dContainer != null) {
          view2d = selectedView2dContainer.getSelectedViewCanvas();
        }

        if (view2d instanceof MprView mprView) {
          MprContainer mprContainer = (MprContainer) selectedView2dContainer;
          MprController controller = mprContainer.getMprController();
          MprAxis axis = controller.getMprAxis(mprView.getPlane());
          int index = model.getValue() - 1;
          axis.setSliceIndex(index);
          boolean oldAdjusting = controller.isAdjusting();
          controller.setAdjusting(model.getValueIsAdjusting());
          axis.updateImage();
          image = axis.getImageElement();
          controller.setAdjusting(oldAdjusting);
          controller.fireCrossHairChanged();
          mediaEvent = new SynchCineEvent(view2d, image, index);
        } else if (view2d != null && view2d.getSeries() instanceof Series) {
          series = (Series<DicomImageElement>) view2d.getSeries();
          if (series != null) {
            // Model contains display value, value-1 is the index value of a sequence
            int index = model.getValue() - 1;
            image =
                series.getMedia(
                    index,
                    (Filter<DicomImageElement>)
                        view2d.getActionValue(ActionW.FILTERED_SERIES.cmd()),
                    view2d.getCurrentSortComparator());
            mediaEvent = new SynchCineEvent(view2d, image, index);
            // Ensure to load image before calling the default preset (requires pixel min and max)
            if (image != null && !image.isImageAvailable()) {
              image.getImage();
            }
          }
        }
        Optional<ComboItemListener<MigLayoutModel>> layoutAction = getAction(ActionW.LAYOUT);
        Optional<ComboItemListener<SynchView>> synchAction = getAction(ActionW.SYNCH);

        // A tiled viewport stands toward the other viewports at the slice of its selected tile
        DicomImageElement located = image;
        // The image the selected view is going to show, null for a tile past the end of the series
        DicomImageElement viewImage = image;
        if (image != null && series != null && ViewportPane.isTile(view2d)) {
          DicomImageElement anchor =
              series.getMedia(
                  model.getValue() - 1 + view2d.getTileOffset(),
                  (Filter<DicomImageElement>) view2d.getActionValue(ActionW.FILTERED_SERIES.cmd()),
                  view2d.getCurrentSortComparator());
          viewImage = anchor;
          if (anchor != null) {
            located = anchor;
            if (!anchor.isImageAvailable()) {
              anchor.getImage();
            }
          }
        }

        if (image != null && layoutAction.isPresent() && synchAction.isPresent()) {

          SynchView synchview = (SynchView) synchAction.get().getSelectedItem();
          if (synchview.getSynchData().isActionEnable(ActionW.SCROLL_SERIES.cmd())) {
            Double val = (Double) located.getTagValue(TagW.SlicePosition);
            if (val != null) {
              mediaEvent.setLocation(val);
            }
          } else {
            if (selectedView2dContainer != null) {
              final List<ViewCanvas<DicomImageElement>> panes =
                  selectedView2dContainer.getImagePanels();
              for (ViewCanvas<DicomImageElement> p : panes) {
                Boolean cutlines = (Boolean) p.getActionValue(ActionW.SYNCH_CROSSLINE.cmd());
                if (cutlines != null && cutlines) {
                  Double val = (Double) located.getTagValue(TagW.SlicePosition);
                  if (val != null) {
                    mediaEvent.setLocation(val);
                  } else {
                    return; // Do not throw event
                  }
                  break;
                }
              }
            }
          }
        }

        // A view showing a derived image of the slice (a subtraction preview) keeps its window
        DicomImageElement windowed =
            viewImage != null && view2d instanceof View2d v
                ? v.windowedImage(viewImage)
                : viewImage;
        Optional<SliderChangeListener> windowAction = getAction(ActionW.WINDOW);
        Optional<SliderChangeListener> levelAction = getAction(ActionW.LEVEL);
        if (view2d != null
            && windowed != view2d.getImage()
            && windowed != null
            && windowAction.isPresent()
            && levelAction.isPresent()) {
          Optional<? extends ComboItemListener<?>> presetAction = getAction(ActionW.PRESET);
          PresetWindowLevel oldPreset =
              presetAction
                  .map(comboItemListener -> (PresetWindowLevel) comboItemListener.getSelectedItem())
                  .orElse(null);
          PresetWindowLevel newPreset = null;
          boolean pixelPadding =
              view2d
                  .getDisplayOpManager()
                  .getParamValue(WindowOp.OP_NAME, ActionW.IMAGE_PIX_PADDING.cmd(), Boolean.class)
                  .orElse(Boolean.TRUE);
          PRSpecialElement pr =
              Optional.ofNullable(view2d.getActionValue(ActionW.PR_STATE.cmd()))
                  .filter(PRSpecialElement.class::isInstance)
                  .map(PRSpecialElement.class::cast)
                  .orElse(null);
          if (pr != null && !PresentationStateReader.isImageApplicable(pr, windowed)) {
            // Remove the calibration included in the PR
            Calibration.resetToChoice(view2d.getImage());
            pr = null;
          }
          DefaultWlPresentation wlp =
              new DefaultWlPresentation(
                  PRManager.getWindowState(view2d, pr, windowed), pixelPadding);

          List<PresetWindowLevel> newPresetList = windowed.getPresetList(wlp);

          // Assume the windowed cannot display when win =1 and level = 0
          if (oldPreset != null
              || (windowAction.get().getSliderValue() <= 1
                  && levelAction.get().getSliderValue() == 0)) {
            if (isDefaultPresetSelected) {
              newPreset = windowed.getDefaultPreset(wlp);
            } else {
              if (oldPreset != null) {
                for (PresetWindowLevel preset : newPresetList) {
                  if (preset.isSamePreset(oldPreset)) {
                    newPreset = preset;
                    break;
                  }
                }
              }
              // set default preset when the old preset is not available anymore
              if (newPreset == null) {
                newPreset = windowed.getDefaultPreset(wlp);
                isDefaultPresetSelected = true;
              }
            }
          }

          Optional<? extends ComboItemListener<?>> lutShapeAction = getAction(ActionW.LUT_SHAPE);
          double windowValue =
              newPreset == null ? windowAction.get().getRealValue() : newPreset.getWindow();
          double levelValue =
              newPreset == null ? levelAction.get().getRealValue() : newPreset.getLevel();
          LutShape lutShapeItem =
              newPreset == null
                  ? lutShapeAction.map(c -> (LutShape) c.getSelectedItem()).orElse(null)
                  : newPreset.getLutShape();

          Double levelMin =
              view2d
                  .getDisplayOpManager()
                  .getParamValue(WindowOp.OP_NAME, ActionW.LEVEL_MIN.cmd(), Double.class)
                  .orElse(null);
          Double levelMax =
              view2d
                  .getDisplayOpManager()
                  .getParamValue(WindowOp.OP_NAME, ActionW.LEVEL_MAX.cmd(), Double.class)
                  .orElse(null);

          if (levelMin == null || levelMax == null) {
            levelMin = Math.min(levelValue - windowValue / 2.0, windowed.getMinValue(wlp));
            levelMax = Math.max(levelValue + windowValue / 2.0, windowed.getMaxValue(wlp));
          } else {
            levelMin = Math.min(levelMin, windowed.getMinValue(wlp));
            levelMax = Math.max(levelMax, windowed.getMaxValue(wlp));
          }

          // FIX : setting actionInView here without firing a propertyChange avoid another call to
          // imageLayer.updateImageOperation(WindowOp.name.....
          // TODO pass to mediaEvent with PR and KO

          Optional<ImageOpNode> node = view2d.getDisplayOpManager().getNode(WindowOp.OP_NAME);
          if (node.isPresent()) {
            ImageOpNode n = node.get();
            n.setParam(ActionW.PRESET.cmd(), newPreset);
            n.setParam(ActionW.DEFAULT_PRESET.cmd(), isDefaultPresetSelected);
            n.setParam(ActionW.WINDOW.cmd(), windowValue);
            n.setParam(ActionW.LEVEL.cmd(), levelValue);
            n.setParam(ActionW.LEVEL_MIN.cmd(), levelMin);
            n.setParam(ActionW.LEVEL_MAX.cmd(), levelMax);
            n.setParam(ActionW.LUT_SHAPE.cmd(), lutShapeItem);
          }
          updateWindowLevelComponentsListener(windowed, view2d);
        }

        // SynchData synchData = (SynchData)
        // getSelectedViewPane().getActionsInView().get(ActionW.SYNCH_LINK.cmd());
        // if (synchData != null && synchData.isSynch()) {
        firePropertyChange(ActionW.SYNCH.cmd(), null, mediaEvent);
        // }
        if (image != null) {
          fireSeriesViewerListeners(
              new SeriesViewerEvent(selectedView2dContainer, series, image, EVENT.SELECT));
        }

        updateKeyObjectComponentsListener(view2d);
      }

      @Override
      public void mouseWheelMoved(MouseWheelEvent e) {
        if (isActionEnabled() && !e.isConsumed()) {
          setSliderValue(getSliderValue() + e.getWheelRotation());
        }
      }
    };
  }

  @Override
  protected SliderChangeListener newWindowAction() {

    SliderChangeListener action =
        new SliderChangeListener(
            ActionW.WINDOW, WINDOW_SMALLEST, WINDOW_LARGEST, WINDOW_DEFAULT, true, 1.25) {

          @Override
          public void stateChanged(BoundedRangeModel model) {
            updatePreset(getActionW().cmd(), getRealValue());
          }

          @Override
          public String getValueToDisplay() {
            return DecFormatter.windowLevel(getRealValue());
          }
        };
    action.setExactValueKept(true);
    return action;
  }

  @Override
  protected SliderChangeListener newLevelAction() {
    SliderChangeListener action =
        new SliderChangeListener(
            ActionW.LEVEL, LEVEL_SMALLEST, LEVEL_LARGEST, LEVEL_DEFAULT, true, 1.25) {

          @Override
          public void stateChanged(BoundedRangeModel model) {
            updatePreset(getActionW().cmd(), getRealValue());
          }

          @Override
          public String getValueToDisplay() {
            return DecFormatter.windowLevel(getRealValue());
          }
        };
    action.setExactValueKept(true);
    return action;
  }

  protected void updatePreset(String cmd, Object object) {
    boolean isDefaultPresetSelected = false;
    Optional<? extends ComboItemListener<?>> presetAction = getAction(ActionW.PRESET);
    if (ActionW.PRESET.cmd().equals(cmd) && object instanceof PresetWindowLevel preset) {
      getAction(ActionW.WINDOW).ifPresent(a -> a.setRealValue(preset.getWindow(), false));
      getAction(ActionW.LEVEL).ifPresent(a -> a.setRealValue(preset.getLevel(), false));
      getAction(ActionW.LUT_SHAPE)
          .ifPresent(a -> a.setSelectedItemWithoutTriggerAction(preset.getLutShape()));

      PresetWindowLevel defaultPreset =
          presetAction
              .map(comboItemListener -> (PresetWindowLevel) comboItemListener.getFirstItem())
              .orElse(null);
      isDefaultPresetSelected = preset.equals(defaultPreset);
    } else {
      presetAction.ifPresent(
          a ->
              a.setSelectedItemWithoutTriggerAction(
                  object instanceof PresetWindowLevel ? object : null));
    }

    Optional<ToggleButtonListener> defaultPresetAction = getAction(ActionW.DEFAULT_PRESET);
    if (defaultPresetAction.isPresent()) {
      defaultPresetAction.get().setSelectedWithoutTriggerAction(isDefaultPresetSelected);
      SynchEvent evt =
          new SynchEvent(
              getSelectedViewPane(),
              ActionW.DEFAULT_PRESET.cmd(),
              defaultPresetAction.get().isSelected());
      evt.put(cmd, object);
      firePropertyChange(ActionW.SYNCH.cmd(), null, evt);
    }

    if (selectedView2dContainer != null) {
      fireSeriesViewerListeners(
          new SeriesViewerEvent(selectedView2dContainer, null, null, EVENT.WIN_LEVEL));
    }
  }

  /**
   * Sets a window and level typed by the user on the selected view and the views synchronized with
   * it. The values are sent as they are: the sliders only follow, since their steps would round
   * them.
   */
  public void setWindowLevel(double window, double level) {
    getAction(ActionW.WINDOW).ifPresent(a -> a.setRealValue(window, false));
    getAction(ActionW.LEVEL).ifPresent(a -> a.setRealValue(level, false));
    getAction(ActionW.PRESET).ifPresent(a -> a.setSelectedItemWithoutTriggerAction(null));
    getAction(ActionW.DEFAULT_PRESET).ifPresent(a -> a.setSelectedWithoutTriggerAction(false));
    SynchEvent evt = new SynchEvent(getSelectedViewPane(), ActionW.DEFAULT_PRESET.cmd(), false);
    evt.put(ActionW.WINDOW.cmd(), window);
    evt.put(ActionW.LEVEL.cmd(), level);
    firePropertyChange(ActionW.SYNCH.cmd(), null, evt);
    if (selectedView2dContainer != null) {
      fireSeriesViewerListeners(
          new SeriesViewerEvent(selectedView2dContainer, null, null, EVENT.WIN_LEVEL));
    }
  }

  private ComboItemListener<PresetWindowLevel> newPresetAction() {
    WindowPresetRegistry.getInstance()
        .addListener(() -> GuiExecutor.execute(this::refreshConfiguredPresets));
    return new ComboItemListener<PresetWindowLevel>(ActionW.PRESET, null) {

      @Override
      public void itemStateChanged(Object object) {
        updatePreset(getActionW().cmd(), object);
      }
    }.setLabels(PresetNames::displayName);
  }

  /** Re-reads the presets of every displayed image after the preset documents changed. */
  private void refreshConfiguredPresets() {
    List<ViewerPlugin<?>> viewerPlugins = GuiUtils.getUICore().getViewerPlugins();
    synchronized (viewerPlugins) {
      for (final ViewerPlugin<?> p : viewerPlugins) {
        if (p instanceof View2dContainer viewer) {
          for (ViewCanvas<DicomImageElement> v : viewer.getImagePanels()) {
            DicomImageElement image = v.getImage();
            if (image != null) {
              boolean pixelPadding =
                  v.getDisplayOpManager()
                      .getParamValue(
                          WindowOp.OP_NAME, ActionW.IMAGE_PIX_PADDING.cmd(), Boolean.class)
                      .orElse(true);
              PrDicomObject pr = PRManager.getWindowState(v, image);
              image.getPresetList(new DefaultWlPresentation(pr, pixelPadding), true);
            }
          }
        }
      }
    }
    updateComponentsListener(getSelectedViewPane());
  }

  private ComboItemListener<LutShape> newLutShapeAction() {
    return new ComboItemListener<>(
        ActionW.LUT_SHAPE, DicomImageElement.DEFAULT_LUT_FUNCTIONS.toArray(new LutShape[0])) {

      @Override
      public void itemStateChanged(Object object) {
        updatePreset(action.cmd(), object);
      }
    };
  }

  private ToggleButtonListener newDefaultPresetAction() {
    return new ToggleButtonListener(ActionW.DEFAULT_PRESET, true) {
      @Override
      public void actionPerformed(boolean selected) {
        firePropertyChange(
            ActionW.SYNCH.cmd(),
            null,
            new SynchEvent(getSelectedViewPane(), action.cmd(), selected));
      }
    };
  }

  // --- Fusion actions ------------------------------------------------------------------------
  // Fusion is strictly per-view: the listeners apply the change directly to every pane of the
  // selected container (so MPR planes stay in sync) rather than routing through SynchView, and
  // updateFusionComponentsListener mirrors the selected view's FusionOp params back into the
  // controls on view selection.

  private ToggleButtonListener newFusionEnableAction() {
    return new ToggleButtonListener(FusionAction.ENABLE, false) {
      @Override
      public void actionPerformed(boolean selected) {
        FusionController.applyParam(FusionOp.P_FUSION_ENABLED, selected);
        setFusionControlsEnabled(selected);
        if (selected) {
          getAction(FusionAction.LUT)
              .ifPresent(a -> FusionController.applyLut(a.getSelectedItem()));
          // The series combo is populated without triggering its listener, so push the current
          // selection to the op here; otherwise the overlay has no PET series and stays hidden.
          getAction(FusionAction.SERIES)
              .ifPresent(
                  a -> {
                    Object overlaySeries = a.getSelectedItem();
                    FusionController.applyParam(FusionOp.P_FUSION_SERIES, overlaySeries);
                    applyDefaultFusionWindow(overlaySeries);
                    FusionController.buildVolume(overlaySeries);
                  });
        }
      }
    };
  }

  private ComboItemListener<Object> newFusionSeriesAction() {
    return new ComboItemListener<>(FusionAction.SERIES, null) {
      @Override
      public void itemStateChanged(Object object) {
        FusionController.applyParam(FusionOp.P_FUSION_SERIES, object);
        fusionOverlayOpacity.setModalityLabel(FusionController.modalityOf(object));
        selectDefaultFusionLut(FusionController.modalityOf(object));
        applyDefaultFusionWindow(object);
        FusionController.buildVolume(object);
      }
    };
  }

  // The map flagged as default for the overlay's modality (PET SUV, Isodose) takes over.
  private void selectDefaultFusionLut(String modality) {
    ColorMapRegistry registry = ColorMapRegistry.getInstance();
    registry
        .defaultFor(modality)
        .map(registry::byteLut)
        .ifPresent(
            lut ->
                getAction(FusionAction.LUT)
                    .ifPresent(
                        a -> {
                          if (Arrays.asList(a.getAllItem()).contains(lut)) {
                            a.setSelectedItem(lut);
                          }
                        }));
  }

  /**
   * Pushes the display window of {@code series} to every pane. Measured on a single slice until
   * {@link FusionController#buildVolume} can measure the whole series.
   */
  private static void applyDefaultFusionWindow(Object series) {
    FusionWindow window = FusionController.provisionalWindow(series);
    if (window != null) {
      FusionController.applyParam(FusionOp.P_FUSION_WINDOW, window);
    }
  }

  private ComboItemListener<ByteLut> newFusionLutAction() {
    ByteLut[] luts = fusionLutList();
    ComboItemListener<ByteLut> action =
        new ComboItemListener<>(FusionAction.LUT, luts) {
          @Override
          public void itemStateChanged(Object object) {
            FusionController.applyLut(object);
          }
        };
    // The map flagged as PT default (an SUVbw preset), else the hot-metal PET palette.
    ColorMapRegistry registry = ColorMapRegistry.getInstance();
    ByteLut preferred =
        registry
            .defaultFor("PT") // NON-NLS
            .or(() -> registry.findById("weasis.dicom.pet")) // NON-NLS
            .map(registry::byteLut)
            .orElse(null);
    for (ByteLut lut : luts) {
      if (lut.equals(preferred)) {
        action.setSelectedItemWithoutTriggerAction(lut);
        break;
      }
    }
    return action;
  }

  /** Gray plus every 2D map that applies to any modality or to the functional modalities. */
  private static ByteLut[] fusionLutList() {
    ColorMapRegistry registry = ColorMapRegistry.getInstance();
    List<ByteLut> lutEntries = new ArrayList<>();
    lutEntries.add(ColorLut.GRAY.getByteLut());
    registry.mapsFor(null).stream().map(registry::byteLut).forEach(lutEntries::add);
    for (String modality : List.of("PT", "NM", "RTDOSE")) { // NON-NLS
      registry.mapsFor(modality).stream()
          .filter(m -> !m.modalities().isEmpty())
          .map(registry::byteLut)
          .filter(l -> !lutEntries.contains(l))
          .forEach(lutEntries::add);
    }
    return lutEntries.toArray(new ByteLut[0]);
  }

  /** The identity and gray LUTs, then every color map that applies to {@code modality}. */
  private static List<ByteLut> lutEntries(String modality) {
    List<ByteLut> lutEntries = new ArrayList<>();
    lutEntries.add(ColorLut.IMAGE.getByteLut());
    lutEntries.add(ColorLut.GRAY.getByteLut());
    lutEntries.addAll(ColorMapRegistry.getInstance().byteLutsFor(modality));
    return lutEntries;
  }

  private String lutMenuModality;
  private int lutMenuRevision = -1;
  private List<ByteLut> lutMenuBase = List.of();
  private ByteLut lutMenuExtra;

  /**
   * The menus follow the displayed modality and the registry, rebuilt only when either changed; the
   * map the view shows is always listed, even when synchronized from another modality.
   */
  private void refreshLutEntries(
      ComboItemListener<ByteLut> action, DicomImageElement image, ByteLut shown) {
    String modality = image == null ? null : TagD.getTagValue(image, Tag.Modality, String.class);
    int revision = ColorMapRegistry.getInstance().revision();
    boolean sameBase = revision == lutMenuRevision && Objects.equals(modality, lutMenuModality);
    if (!sameBase) {
      lutMenuRevision = revision;
      lutMenuModality = modality;
      lutMenuBase = lutEntries(modality);
    }
    ByteLut extra = shown != null && !lutMenuBase.contains(shown) ? shown : null;
    if (sameBase && Objects.equals(extra, lutMenuExtra)) {
      return;
    }
    lutMenuExtra = extra;
    List<ByteLut> entries = new ArrayList<>(lutMenuBase);
    if (extra != null) {
      entries.add(extra);
    }
    action.setDataListWithoutTriggerAction(entries.toArray(ByteLut[]::new));
    if (!sameBase) {
      getAction(FusionAction.LUT)
          .ifPresent(a -> a.setDataListWithoutTriggerAction(fusionLutList()));
    }
  }

  private static ByteLut selectedLut(ComboItemListener<ByteLut> action) {
    return action.getSelectedItem() instanceof ByteLut lut ? lut : null;
  }

  /**
   * Mirrors the selected view's FusionOp state into the fusion controls (see PRESET/LUT pattern).
   */
  private void updateFusionComponentsListener(ViewCanvas<DicomImageElement> view2d) {
    OpManager disOp = view2d.getDisplayOpManager();
    List<MediaSeries<DicomImageElement>> compatible = FusionController.compatibleSeries(view2d);
    boolean available = !compatible.isEmpty();

    getAction(FusionAction.SERIES)
        .ifPresent(
            a -> {
              a.setDataListWithoutTriggerAction(compatible.toArray());
              Object stored =
                  disOp.getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_SERIES).orElse(null);
              if (stored != null && compatible.contains(stored)) {
                a.setSelectedItemWithoutTriggerAction(stored);
              }
            });

    boolean enabled =
        available
            && disOp
                .getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_ENABLED, Boolean.class)
                .orElse(Boolean.FALSE);
    getAction(FusionAction.ENABLE)
        .ifPresent(
            a -> {
              a.enableAction(available);
              a.setSelectedWithoutTriggerAction(enabled);
            });

    getAction(FusionAction.LUT)
        .ifPresent(
            a ->
                disOp
                    .getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_LUT)
                    .ifPresent(a::setSelectedItemWithoutTriggerAction));

    // Title each opacity slider with the real modality of the layer it controls.
    fusionBaseOpacity.setModalityLabel(FusionController.baseModality(view2d));
    fusionBaseOpacity.setSliderValue(
        toFusionPercent(disOp, FusionOp.P_OPACITY_BASE, FusionOp.DEFAULT_BASE_OPACITY), false);
    Object overlay =
        getAction(FusionAction.SERIES).map(ComboItemListener::getSelectedItem).orElse(null);
    fusionOverlayOpacity.setModalityLabel(FusionController.modalityOf(overlay));
    fusionOverlayOpacity.setSliderValue(
        toFusionPercent(disOp, FusionOp.P_OPACITY_OVERLAY, FusionOp.DEFAULT_OVERLAY_OPACITY),
        false);
    syncFusionWindowTop(view2d);

    setFusionControlsEnabled(enabled);
  }

  /**
   * Re-syncs the scale maximum slider with the selected view after its window was set elsewhere
   * (series default, color map, refined volume measure).
   */
  public void refreshFusionWindowControl() {
    syncFusionWindowTop(getSelectedViewPane());
  }

  private void syncFusionWindowTop(ViewCanvas<DicomImageElement> view) {
    if (view != null) {
      fusionWindowTop.sync(FusionController.windowOf(view), FusionController.windowTopLimit(view));
    }
  }

  /** Re-syncs the fusion controls with the selected view (e.g. after MPR inherits fusion). */
  public void refreshFusionControls() {
    ViewCanvas<DicomImageElement> view = getSelectedViewPane();
    if (view != null) {
      updateFusionComponentsListener(view);
    }
  }

  private static int toFusionPercent(OpManager disOp, String param, double def) {
    return (int)
        Math.round(disOp.getParamValue(FusionOp.OP_NAME, param, Double.class).orElse(def) * 100);
  }

  /** Series/LUT/opacity/scale controls are usable only while fusion is enabled. */
  private void setFusionControlsEnabled(boolean enabled) {
    getAction(FusionAction.SERIES).ifPresent(a -> a.enableAction(enabled));
    getAction(FusionAction.LUT).ifPresent(a -> a.enableAction(enabled));
    getAction(FusionAction.BASE_OPACITY).ifPresent(a -> a.enableAction(enabled));
    getAction(FusionAction.OVERLAY_OPACITY).ifPresent(a -> a.enableAction(enabled));
    fusionWindowTop.enableAction(enabled);
  }

  // ---  End of Fusion actions ------------------------------------------------------------------

  // ---  Subtraction actions: the preview toggle turns the selected pane into a live preview of
  // its series minus the mask; the mask and the weight drive that preview, and the next build.

  private ToggleButtonListener newSubtractionPreviewAction() {
    return new ToggleButtonListener(SubtractionAction.PREVIEW, false) {
      @Override
      public void actionPerformed(boolean selected) {
        SubtractionController.setPreview(selected);
      }
    };
  }

  private ComboItemListener<Object> newSubtractionMaskAction() {
    return new ComboItemListener<>(SubtractionAction.MASK, null) {
      @Override
      public void itemStateChanged(Object object) {
        SubtractionController.updatePreview();
      }
    };
  }

  private SliderChangeListener newSubtractionFactorAction() {
    return new SliderChangeListener(SubtractionAction.FACTOR, 0, 100, 100, false) {
      @Override
      public void stateChanged(BoundedRangeModel model) {
        SubtractionController.updatePreview();
      }
    };
  }

  private ToggleButtonListener newSubtractionMotionAction() {
    return new ToggleButtonListener(SubtractionAction.MOTION, false) {
      @Override
      public void actionPerformed(boolean selected) {
        SubtractionController.updatePreview();
      }
    };
  }

  /** The mask of a run moves by quarter pixels, up to five pixels each way. */
  private SliderChangeListener newSubtractionShiftAction(SliderChangeListenerValue action) {
    return new SliderChangeListener(action, -5.0, 5.0, 0.0, false, 0.1, 40) {
      @Override
      public void stateChanged(BoundedRangeModel model) {
        SubtractionController.updatePreview();
      }
    };
  }

  /**
   * Lists the masks the selected series can take (the frames of a run, the series of the study) and
   * proposes the one a reader starts from; a preview view shows its own mask, weight and shift.
   */
  @SuppressWarnings("unchecked")
  private void updateSubtractionComponentsListener(ViewCanvas<DicomImageElement> view2d) {
    List<Object> choices = SubtractionController.maskChoices(view2d);
    boolean available = !choices.isEmpty();
    SubtractionView preview = view2d instanceof SubtractionView v ? v : null;
    boolean run = available && choices.getFirst() instanceof FrameMask;
    getAction(SubtractionAction.MASK)
        .ifPresent(
            a -> {
              a.setDataListWithoutTriggerAction(choices.toArray());
              Object shown =
                  preview == null
                      ? null
                      : preview.getDsa() != null
                          ? FrameMask.find(choices, preview.getDsa())
                          : preview.getMask();
              if (shown != null && choices.contains(shown)) {
                a.setSelectedItemWithoutTriggerAction(shown);
              } else if (run) {
                a.setSelectedItemWithoutTriggerAction(choices.getFirst());
              } else if (available) {
                List<MediaSeries<DicomImageElement>> series =
                    choices.stream()
                        .filter(MediaSeries.class::isInstance)
                        .map(c -> (MediaSeries<DicomImageElement>) c)
                        .toList();
                SubtractionService.proposeMask(view2d.getSeries(), series)
                    .ifPresent(a::setSelectedItemWithoutTriggerAction);
              }
              a.enableAction(available);
            });
    double rows = preview != null && preview.getDsa() != null ? preview.getDsa().shiftRows() : 0;
    double columns =
        preview != null && preview.getDsa() != null ? preview.getDsa().shiftColumns() : 0;
    getAction(SubtractionAction.SHIFT_ROWS)
        .ifPresent(
            a -> {
              a.setRealValue(rows, false);
              a.enableAction(run);
            });
    getAction(SubtractionAction.SHIFT_COLUMNS)
        .ifPresent(
            a -> {
              a.setRealValue(columns, false);
              a.enableAction(run);
            });
    getAction(SubtractionAction.FACTOR)
        .ifPresent(
            a -> {
              if (preview != null) {
                a.setSliderValue((int) Math.round(preview.getFactor() * 100), false);
              }
              a.enableAction(available);
            });
    getAction(SubtractionAction.PREVIEW)
        .ifPresent(
            a -> {
              a.setSelectedWithoutTriggerAction(preview != null);
              a.enableAction(available);
            });
    getAction(SubtractionAction.MOTION)
        .ifPresent(
            a -> {
              if (preview != null) {
                a.setSelectedWithoutTriggerAction(preview.isMotionCorrection());
              }
              a.enableAction(available);
            });
  }

  // ---  End of Subtraction actions ----------------------------------------------------------

  private ToggleButtonListener newKOToggleAction() {
    return new ToggleButtonListener(ActionW.KO_TOGGLE_STATE, false) {
      @Override
      public void actionPerformed(boolean newSelectedState) {

        boolean hasKeyObjectReferenceChanged =
            KOManager.setKeyObjectReference(newSelectedState, getSelectedViewPane());

        if (!hasKeyObjectReferenceChanged) {
          // If KO Toggle State hasn't changed, this action should be reset to its previous state
          this.setSelectedWithoutTriggerAction(
              (Boolean) getSelectedViewPane().getActionValue(ActionW.KO_TOGGLE_STATE.cmd()));
        }
      }
    };
  }

  private ComboItemListener<Object> newKOSelectionAction() {
    return new ComboItemListener<>(
        ActionW.KO_SELECTION, new ActionState.NoneLabel[] {ActionState.NoneLabel.NONE}) {
      @Override
      public void itemStateChanged(Object object) {
        koAction(action, object);
      }
    };
  }

  private ToggleButtonListener newKOFilterAction() {
    return new ToggleButtonListener(ActionW.KO_FILTER, false) {
      @Override
      public void actionPerformed(boolean selected) {
        koAction(action, selected);
      }
    };
  }

  private void koAction(Feature<?> action, Object selected) {
    var viewport = getSelectedViewPortPane();
    if (viewport != null && viewport.isTiled()) {
      // The tiles of a viewport share the KO selection and its filter: the viewport applies them
      // and lays out its tiles again, instead of each tile reacting on its own
      boolean filterSelection = selected instanceof Boolean;
      KOManager.updateKOFilter(
          viewport, filterSelection ? null : selected, filterSelection ? (Boolean) selected : null);
      return;
    }

    firePropertyChange(
        ActionW.SYNCH.cmd(), null, new SynchEvent(getSelectedViewPane(), action.cmd(), selected));
  }

  private ComboItemListener<ByteLut> newLutAction() {
    ColorMapRegistry.getInstance()
        .addListener(
            () ->
                GuiExecutor.execute(
                    () -> {
                      ViewCanvas<DicomImageElement> view = getSelectedViewPane();
                      getAction(ActionW.LUT)
                          .ifPresent(
                              a ->
                                  refreshLutEntries(
                                      a, view == null ? null : view.getImage(), selectedLut(a)));
                    }));
    return new ComboItemListener<>(ActionW.LUT, lutEntries(null).toArray(ByteLut[]::new)) {

      @Override
      public void itemStateChanged(Object object) {
        firePropertyChange(
            ActionW.SYNCH.cmd(), null, new SynchEvent(getSelectedViewPane(), action.cmd(), object));
        if (selectedView2dContainer != null) {
          fireSeriesViewerListeners(
              new SeriesViewerEvent(selectedView2dContainer, null, null, EVENT.LUT));
        }
      }
    };
  }

  private ComboItemListener<SeriesComparator<DicomImageElement>> newSortStackAction() {
    return new ComboItemListener<>(ActionW.SORT_STACK, SortSeriesStack.getValues()) {

      @Override
      public void itemStateChanged(Object object) {
        firePropertyChange(
            ActionW.SYNCH.cmd(), null, new SynchEvent(getSelectedViewPane(), action.cmd(), object));
        realignTiledPanes();
      }
    };
  }

  @Override
  public Optional<Feature<? extends ActionState>> getLeftMouseActionFromKeyEvent(
      int keyEvent, int modifier) {
    Optional<Feature<? extends ActionState>> feature =
        super.getLeftMouseActionFromKeyEvent(keyEvent, modifier);
    if (feature.isEmpty()) {
      return feature;
    }
    // Only return the action if it is enabled
    if (getAction(feature.get()).filter(ActionState::isActionEnabled).isPresent()) {
      return feature;
    } else if (ActionW.KO_TOGGLE_STATE.equals(feature.get())
        && keyEvent == ActionW.KO_TOGGLE_STATE.getKeyCode()) {
      getAction(ActionW.KO_TOGGLE_STATE).ifPresent(b -> b.setSelected(!b.isSelected()));
    }
    return Optional.empty();
  }

  // ---- time axis: the phase of a dynamic series ----

  /** View value: {@link #CINE_AXIS_SPACE} when the loop of the view plays through its slices. */
  public static final String CINE_AXIS = ViewCanvas.CINE_AXIS_CMD;

  public static final String CINE_AXIS_SPACE = "space"; // NON-NLS
  public static final String CINE_AXIS_TIME = "time"; // NON-NLS

  /** True while the player moves the time slider: the move is not a step by hand. */
  private boolean timeDriven;

  private SliderChangeListener newScrollTimeAction() {
    return new SliderChangeListener(ActionW.SCROLL_TIME, 1, 1, 1) {
      @Override
      public void stateChanged(BoundedRangeModel model) {
        ViewCanvas<DicomImageElement> view = getSelectedViewPane();
        if (view == null) {
          return;
        }
        if (!timeDriven && playsOverTime(view) && getCineClock().isPlaying(view)) {
          // A step by hand pauses the loop where the view is
          getCineClock().stop(view);
        }
        setPhase(view, model.getValue());
      }

      @Override
      public String getValueToDisplay() {
        ViewCanvas<DicomImageElement> view = getSelectedViewPane();
        if (view instanceof View2d v && v.getTimeAxis() != null) {
          String label = v.getTimeAxis().label(getSliderValue());
          return getSliderValue() + " / " + getSliderMax() + (label.isEmpty() ? "" : "  " + label);
        }
        return super.getValueToDisplay();
      }

      @Override
      public void mouseWheelMoved(MouseWheelEvent e) {
        if (isActionEnabled() && !e.isConsumed()) {
          setSliderValue(getSliderValue() + e.getWheelRotation());
        }
      }
    };
  }

  /** The time axis a view is navigated along, null when it shows a plain stack. */
  public static TimeAxis timeAxisOf(ViewCanvas<?> view) {
    return view instanceof View2d v ? v.getTimeAxis() : null;
  }

  /** The 1-based phase a view shows, {@code 0} when its series has no time axis. */
  public static int phaseOf(ViewCanvas<?> view) {
    return view instanceof View2d v ? v.getPhase() : 0;
  }

  /**
   * Shows a phase in a view at the slice it is on. The views of the same series linked to it take
   * the same phase, and the controls follow when the view is the selected one.
   *
   * @param phase the 1-based phase, clamped to the axis
   * @return true when the view changed phase
   */
  public boolean setPhase(ViewCanvas<DicomImageElement> view, int phase) {
    if (!(view instanceof View2d v) || v.getTimeAxis() == null) {
      return false;
    }
    int from = v.getPhase();
    int steps = linkedSteps(v, Math.clamp(phase, 1, v.getTimeAxis().size()) - from);
    if (!v.showPhase(from + steps)) {
      return false;
    }
    followInTime(v, steps);
    refreshTimeControls();
    ImageViewerPlugin<DicomImageElement> container =
        WinUtil.getParentOfClass(v, ImageViewerPlugin.class);
    if (container != null) {
      for (ViewCanvas<DicomImageElement> canvas : container.getView2ds()) {
        canvas.getJComponent().repaint();
        if (ViewportPane.getOwner(canvas) instanceof ViewportPane<?> pane
            && pane.getFooter() != null) {
          pane.getFooter().repaint();
        }
      }
    }
    DicomImageElement image = v.getImage();
    if (image != null && view == getSelectedViewPane()) {
      updateKeyObjectComponentsListener(view);
      fireSeriesViewerListeners(
          new SeriesViewerEvent(selectedView2dContainer, v.getSeries(), image, EVENT.SELECT));
    }
    return true;
  }

  /** Moves a view by a number of phases, wrapping around on a gated axis. */
  public boolean stepPhase(ViewCanvas<DicomImageElement> view, int steps) {
    TimeAxis axis = timeAxisOf(view);
    if (axis == null || steps == 0) {
      return false;
    }
    if (view instanceof MprView) {
      // a step by hand pauses the viewer that plays through its phases
      setCineAxis(view, false);
    } else if (playsOverTime(view) && getCineClock().isPlaying(view)) {
      getCineClock().stop(view);
    }
    int target = phaseOf(view) + steps;
    if (axis.kind() == TimeAxis.Kind.CARDIAC) {
      target = Math.floorMod(target - 1, axis.size()) + 1;
    }
    return setPhase(view, target);
  }

  /** The views of the same series that follow a view in time, the tiles of its viewport apart. */
  private List<View2d> linkedInTime(View2d source) {
    ImageViewerPlugin<DicomImageElement> container =
        WinUtil.getParentOfClass(source, ImageViewerPlugin.class);
    TimeAxis axis = source.getTimeAxis();
    if (container == null || axis == null) {
      return List.of();
    }
    List<View2d> linked = new ArrayList<>();
    if (source instanceof MprView) {
      return linked; // the planes of a viewer share its volume: one change for all
    }
    for (ViewCanvas<DicomImageElement> canvas : container.getView2ds()) {
      if (canvas != source
          && canvas instanceof View2d other
          && !(canvas instanceof MprView)
          && other.getTimeAxis() != null
          && !ViewportPane.isSameViewportPane(canvas, source)
          && other.isScrollLinkedWith(source)) {
        linked.add(other);
      }
    }
    return linked;
  }

  /**
   * The steps a view can move by with the views of its series linked to it: they keep their
   * distance in time (the same slice at successive phases, tile over time), so the group stops when
   * one of its views reaches an end of the axis. A gated axis wraps around and stops nothing.
   */
  private int linkedSteps(View2d source, int steps) {
    TimeAxis axis = source.getTimeAxis();
    if (steps == 0 || axis.kind() == TimeAxis.Kind.CARDIAC) {
      return steps;
    }
    int allowed = steps;
    for (View2d other : linkedInTime(source)) {
      if (other.getTimeAxis().series() != axis.series()) {
        continue;
      }
      allowed =
          steps > 0
              ? Math.min(allowed, axis.size() - other.getPhase())
              : Math.max(allowed, 1 - other.getPhase());
    }
    return allowed;
  }

  /**
   * The views linked to this one follow it in time: by the same number of phases for the views of
   * its series, to the nearest time for another dynamic series of the study when that link is on.
   */
  private void followInTime(View2d source, int steps) {
    TimeAxis axis = source.getTimeAxis();
    boolean byTime = Settings.get(CoreSettings.TIME_LINK_BY_TIME);
    for (View2d other : linkedInTime(source)) {
      TimeAxis otherAxis = other.getTimeAxis();
      if (otherAxis.series() == axis.series()) {
        int target = other.getPhase() + steps;
        if (axis.kind() == TimeAxis.Kind.CARDIAC) {
          target = Math.floorMod(target - 1, axis.size()) + 1;
        }
        other.showPhase(target);
      } else if (byTime
          && axis.hasTimes()
          && otherAxis.hasTimes()
          && axis.kind() == otherAxis.kind()
          && sameStudy(axis, otherAxis)) {
        other.showPhase(
            TimeAxisPlay.nearestPhase(otherAxis, axis.offsets()[source.getPhase() - 1]));
      }
    }
  }

  /** The most views a tile over time shows. */
  public static final int MAX_TIME_TILES = 12;

  /**
   * Tile over time: the viewer takes a grid whose views show the series of a view at the same slice
   * and at successive phases, linked so that they scroll through the slices together and keep their
   * distance when one of them changes phase.
   *
   * @param view a view of a series with a time axis
   * @param count the number of views, 2 to {@value #MAX_TIME_TILES} and the phases of the series at
   *     most
   * @param first the phase of the first view, from 1
   * @param step the phases between two views, 1 at least
   * @return the phases shown, empty when the view has no time axis
   */
  public List<Integer> tileOverTime(
      ViewCanvas<DicomImageElement> view, int count, int first, int step) {
    TimeAxis axis = timeAxisOf(view);
    ImageViewerPlugin<DicomImageElement> container =
        view == null
            ? null
            : WinUtil.getParentOfClass(view.getJComponent(), ImageViewerPlugin.class);
    if (axis == null || container == null || view instanceof MprView) {
      return List.of();
    }
    MediaSeries<DicomImageElement> series = view.getSeries();
    DicomImageElement image = view.getImage();
    int slice = image == null ? 0 : Math.max(0, axis.phase(phaseOf(view)).images().indexOf(image));
    int gap = Math.max(1, step);
    int views = Math.clamp(count, 2, Math.min(MAX_TIME_TILES, axis.size()));
    views = Math.min(views, (axis.size() - 1) / gap + 1);
    int start = Math.clamp(first, 1, axis.size() - (views - 1) * gap);
    if (getCineClock().isPlaying(view)) {
      getCineClock().stop(view);
    }
    MigLayoutModel layout = container.getBestDefaultViewLayout(views);
    getAction(ActionW.LAYOUT).ifPresent(a -> a.setSelectedItem(layout));
    List<Integer> shown = new ArrayList<>();
    List<ViewCanvas<DicomImageElement>> canvases = container.getView2ds();
    for (int i = 0; i < canvases.size(); i++) {
      ViewCanvas<DicomImageElement> canvas = canvases.get(i);
      if (i >= views) {
        ViewportPane.assignSeries(canvas, null);
        continue;
      }
      if (canvas.getSeries() != series) {
        ViewportPane.assignSeries(canvas, series);
      }
      if (canvas instanceof View2d v && v.getTimeAxis() != null) {
        int phase = start + i * gap;
        v.showPhase(phase);
        v.showSlice(slice);
        shown.add(v.getPhase());
      }
    }
    getAction(ActionW.SYNCH)
        .ifPresent(
            synch -> {
              for (Object item : synch.getAllItem()) {
                if (item instanceof SynchView mode
                    && SynchView.DEFAULT_STACK.getCommand().equals(mode.getCommand())) {
                  synch.setSelectedItem(mode);
                }
              }
            });
    refreshTimeControls();
    return shown;
  }

  private static boolean sameStudy(TimeAxis a, TimeAxis b) {
    Object study = TagD.getTagValue(a.series(), Tag.StudyInstanceUID);
    return study != null && study.equals(TagD.getTagValue(b.series(), Tag.StudyInstanceUID));
  }

  /** Puts the time slider and the scroll slider in the state of the selected view. */
  public void refreshTimeControls() {
    ViewCanvas<DicomImageElement> view = getSelectedViewPane();
    TimeAxis axis = timeAxisOf(view);
    Optional<SliderChangeListener> time = getAction(ActionW.SCROLL_TIME);
    if (time.isEmpty()) {
      return;
    }
    if (axis == null) {
      time.get().setSliderMinMaxValue(1, 1, 1, false);
      time.get().enableAction(false);
      return;
    }
    time.get().enableAction(true);
    time.get().setSliderMinMaxValue(1, axis.size(), phaseOf(view), false);
    if (!ViewportPane.isTile(view) && !(view instanceof MprView) && view.getSeries() != null) {
      // The tiles of a viewport and the planes of an MPR set the scroll slider themselves
      int count =
          view.getSeries()
              .size((Filter<DicomImageElement>) view.getActionValue(ActionW.FILTERED_SERIES.cmd()));
      int index = view.getFrameIndex();
      getAction(ActionW.SCROLL_SERIES)
          .ifPresent(a -> a.setSliderMinMaxValue(1, Math.max(1, count), index + 1, false));
    }
  }

  /** Whether the loop of a view plays over the phases of its series, at the slice it is on. */
  public boolean playsOverTime(ViewCanvas<DicomImageElement> view) {
    if (timeAxisOf(view) == null) {
      return false;
    }
    if (view instanceof MprView) {
      // every phase is a volume to build: the viewer plays them itself, when asked
      MprContainer container = WinUtil.getParentOfClass(view.getJComponent(), MprContainer.class);
      return container != null && container.isPlayingPhases();
    }
    return !CINE_AXIS_SPACE.equals(view.getActionValue(CINE_AXIS));
  }

  /** Whether the cine loop of a view steps through the phases; never the one of an MPR plane. */
  private boolean loopOverTime(ViewCanvas<DicomImageElement> view) {
    return !(view instanceof MprView) && playsOverTime(view);
  }

  /**
   * The series a volume is built from (MPR, volume rendering): the phase on screen of a series with
   * a time axis, else the series itself after the question on a series of several phases that has
   * no time axis.
   *
   * @return null when the user declined
   */
  public static MediaSeries<DicomImageElement> volumeSeries(MediaSeries<DicomImageElement> series) {
    MediaSeries<DicomImageElement> phase = phaseSeries(series);
    return phase != series || series == null || TimeAxis.phaseOf(series).isPresent()
        ? phase
        : LoadLocalDicom.confirmSplittingMultiPhaseSeries(series);
  }

  /** The phase a view shows of that series: the selected view first, then any open one; else 0. */
  @SuppressWarnings("unchecked")
  private static int shownPhase(MediaSeries<DicomImageElement> series) {
    ViewCanvas<DicomImageElement> selected = getInstance().getSelectedViewPane();
    if (selected != null && selected.getSeries() == series && phaseOf(selected) > 0) {
      return phaseOf(selected);
    }
    for (ViewerPlugin<?> plugin : GuiUtils.getUICore().getViewerPlugins()) {
      if (plugin instanceof View2dContainer container) {
        ViewCanvas<DicomImageElement> first = null;
        for (ViewCanvas<DicomImageElement> view : container.getView2ds()) {
          if (view.getSeries() == series && phaseOf(view) > 0) {
            if (view == container.getSelectedViewCanvas()) {
              return phaseOf(view);
            }
            first = first == null ? view : first;
          }
        }
        if (first != null) {
          return phaseOf(first);
        }
      }
    }
    return 0;
  }

  /**
   * The phase on screen of a series with a time axis, as a series of its own: the phase of the
   * selected view when it shows that series, else the first. Any other series is returned as is.
   */
  public static MediaSeries<DicomImageElement> phaseSeries(MediaSeries<DicomImageElement> series) {
    if (series == null || TimeAxis.phaseOf(series).isPresent()) {
      return series;
    }
    try {
      TimeAxis axis = TimeAxis.of(series);
      if (axis.isNavigable()) {
        return axis.phase(Math.max(1, shownPhase(series))).series();
      }
    } catch (RuntimeException e) {
      LOGGER.warn("Cannot read the time axis of the series", e);
    }
    return series;
  }

  @Override
  public void setCineAxis(ViewCanvas<DicomImageElement> view, String axis) {
    if (timeAxisOf(view) != null && axis != null) {
      setCineAxis(view, !CINE_AXIS_SPACE.equals(axis));
    }
  }

  /** Makes the loop of a view play over time or through its slices. */
  public void setCineAxis(ViewCanvas<DicomImageElement> view, boolean time) {
    if (view == null || playsOverTime(view) == time) {
      return;
    }
    if (view instanceof MprView) {
      MprContainer container = WinUtil.getParentOfClass(view.getJComponent(), MprContainer.class);
      if (container != null) {
        if (time && getCineClock().isPlaying(view)) {
          getCineClock().stop(view);
        }
        container.playPhases(time);
      }
      return;
    }
    boolean playing = getCineClock().isPlaying(view);
    if (playing) {
      getCineClock().stop(view);
    }
    for (ViewCanvas<DicomImageElement> canvas : paneCanvases(view)) {
      canvas.setActionsInView(CINE_AXIS, time ? CINE_AXIS_TIME : CINE_AXIS_SPACE);
    }
    getCineClock().release(view);
    if (view == getSelectedViewPane()) {
      refreshCineControls();
    }
    if (playing) {
      getCineClock().start(view);
    }
  }

  @SuppressWarnings("unchecked")
  private static List<ViewCanvas<DicomImageElement>> paneCanvases(
      ViewCanvas<DicomImageElement> view) {
    if (ViewportPane.isTile(view) && ViewportPane.getOwner(view) instanceof ViewportPane<?> pane) {
      return ((ViewportPane<DicomImageElement>) pane).getAllViewCanvases();
    }
    return List.of(view);
  }

  @Override
  public int cineFrameCount(ViewCanvas<DicomImageElement> view) {
    return loopOverTime(view) ? timeAxisOf(view).size() : super.cineFrameCount(view);
  }

  @Override
  protected int cinePosition(ViewCanvas<DicomImageElement> view) {
    return loopOverTime(view) ? phaseOf(view) - 1 : super.cinePosition(view);
  }

  @Override
  protected void showCinePosition(ViewCanvas<DicomImageElement> view, int position) {
    if (!loopOverTime(view)) {
      super.showCinePosition(view, position);
      return;
    }
    boolean old = timeDriven;
    timeDriven = true;
    try {
      setPhase(view, position + 1);
    } finally {
      timeDriven = old;
    }
  }

  @Override
  protected DicomImageElement cineImage(ViewCanvas<DicomImageElement> view, int position) {
    if (!loopOverTime(view)) {
      return super.cineImage(view, position);
    }
    TimeAxis axis = timeAxisOf(view);
    DicomImageElement image = view.getImage();
    int phase = axis.phaseOf(image);
    if (phase < 1) {
      return null;
    }
    int slice = axis.phase(phase).images().indexOf(image);
    List<DicomImageElement> images = axis.phase(position + 1).images();
    return slice >= 0 && slice < images.size() ? images.get(slice) : null;
  }

  @Override
  protected boolean cinePausesOnScroll(ViewCanvas<DicomImageElement> view) {
    // The reader moves through the slices while the loop plays over time
    return !loopOverTime(view);
  }

  @Override
  public void keyTyped(KeyEvent e) {
    // Do nothing
  }

  @Override
  public void keyPressed(KeyEvent e) {
    if (commonDisplayShortcuts(e) || dicomShortcuts.dispatch(e)) {
      return;
    }
    if (selectedView2dContainer instanceof MprContainer && mprShortcuts.dispatch(e)) {
      return;
    }
    int keyEvent = e.getKeyCode();
    int modifiers = KeyBinding.modifiersOf(e);
    keyPreset(keyEvent, modifiers);
    triggerDrawingToolKeyEvent(keyEvent, modifiers);
  }

  /** Marks the images of interest of the series of the selected view on the scroll slider. */
  void updateInterestMarks(ViewCanvas<DicomImageElement> view2d) {
    if (view2d != null && view2d == getSelectedViewPane()) {
      int[] marks = InterestNavigator.marks(view2d);
      getAction(ActionW.SCROLL_SERIES).ifPresent(a -> a.setSliderMarks(marks));
    }
  }

  private void moveInterest(boolean forward) {
    if (getSelectedViewPane() instanceof View2d view) {
      InterestNavigator.move(view, forward);
    }
  }

  private ShortcutActions buildDicomShortcuts() {
    return new ShortcutActions()
        .on(ShortcutManager.ID_DICOM_PREV_INTEREST, () -> moveInterest(false))
        .on(ShortcutManager.ID_DICOM_NEXT_INTEREST, () -> moveInterest(true))
        .on(ShortcutManager.ID_DICOM_PREV_STUDY, () -> moveStudy(ListPosition.PREVIOUS))
        .on(ShortcutManager.ID_DICOM_NEXT_STUDY, () -> moveStudy(ListPosition.NEXT))
        .on(ShortcutManager.ID_DICOM_PREV_SERIES, () -> moveSeries(ListPosition.PREVIOUS))
        .on(ShortcutManager.ID_DICOM_NEXT_SERIES, () -> moveSeries(ListPosition.NEXT))
        .on(ShortcutManager.ID_DICOM_PREV_PATIENT, () -> movePatient(ListPosition.PREVIOUS))
        .on(ShortcutManager.ID_DICOM_NEXT_PATIENT, () -> movePatient(ListPosition.NEXT))
        .on(ShortcutManager.ID_DICOM_FIRST_STUDY, () -> moveStudy(ListPosition.FIRST))
        .on(ShortcutManager.ID_DICOM_LAST_STUDY, () -> moveStudy(ListPosition.LAST))
        .on(ShortcutManager.ID_DICOM_FIRST_SERIES, () -> moveSeries(ListPosition.FIRST))
        .on(ShortcutManager.ID_DICOM_LAST_SERIES, () -> moveSeries(ListPosition.LAST))
        .on(ShortcutManager.ID_DICOM_FIRST_PATIENT, () -> movePatient(ListPosition.FIRST))
        .on(ShortcutManager.ID_DICOM_LAST_PATIENT, () -> movePatient(ListPosition.LAST))
        .on(
            ShortcutManager.ID_DICOM_TOGGLE_SEG,
            () -> SegComponentFactory.toggleSegmentationsVisibility(selectedView2dContainer))
        .on(ShortcutManager.ID_DICOM_PREV_PHASE, () -> stepPhase(getSelectedViewPane(), -1))
        .on(ShortcutManager.ID_DICOM_NEXT_PHASE, () -> stepPhase(getSelectedViewPane(), 1))
        .on(ShortcutManager.ID_DICOM_PLANE_AXIAL, () -> showPlane(MprView.Plane.AXIAL))
        .on(ShortcutManager.ID_DICOM_PLANE_CORONAL, () -> showPlane(MprView.Plane.CORONAL))
        .on(ShortcutManager.ID_DICOM_PLANE_SAGITTAL, () -> showPlane(MprView.Plane.SAGITTAL))
        .on(
            ShortcutManager.ID_DICOM_HP_NEXT_STEP,
            () -> onProtocolBar(HangingProtocolBar::nextStep))
        .on(
            ShortcutManager.ID_DICOM_HP_PREVIOUS_STEP,
            () -> onProtocolBar(HangingProtocolBar::previousStep))
        .on(
            ShortcutManager.ID_DICOM_HP_HANG_AGAIN,
            () -> onProtocolBar(HangingProtocolBar::hangAgain));
  }

  /** The reading steps are driven through the protocol bar, which shows a step being prepared. */
  private static void onProtocolBar(Consumer<HangingProtocolBar> action) {
    View2dContainer.UI.toolBars.stream()
        .filter(HangingProtocolBar.class::isInstance)
        .map(HangingProtocolBar.class::cast)
        .findFirst()
        .ifPresent(action);
  }

  /**
   * Shows a plane in the selected view. In an orthogonal MPR the view of that plane becomes the
   * selected one, and takes the place of a view that fills the viewer; in a stack the series is
   * shown in that plane, as its reformat or as the acquired series.
   */
  private void showPlane(MprView.Plane plane) {
    ImageViewerPlugin<DicomImageElement> container = selectedView2dContainer;
    if (container == null) {
      return;
    }
    if (container instanceof MprContainer mpr) {
      MprView target = mpr.getMprView(plane);
      if (target != null && target != mpr.getSelectedViewCanvas()) {
        mpr.setSelectedImagePane(target);
        mpr.showInCanvasFullscreen(target);
        target.getJComponent().requestFocusInWindow();
      }
      return;
    }
    ViewCanvas<DicomImageElement> view = container.getSelectedViewCanvas();
    if (ReformatMenu.applies(view)) {
      ReformatService.switchPlane(container, view, plane);
    }
  }

  /** Only dispatched while the selected container is an MPR. */
  private ShortcutActions buildMprShortcuts() {
    return new ShortcutActions()
        .on(ShortcutManager.ID_MPR_RECENTER, () -> onMprView(v -> v.recenterAxis(false)))
        .on(ShortcutManager.ID_MPR_RECENTER_ALL, () -> onMprView(v -> v.recenterAxis(true)))
        .on(ShortcutManager.ID_MPR_TOGGLE_CENTER, () -> onMprView(v -> toggleCrossCenter(v, false)))
        .on(
            ShortcutManager.ID_MPR_TOGGLE_CENTER_ALL,
            () -> onMprView(v -> toggleCrossCenter(v, true)))
        .on(
            ShortcutManager.ID_MPR_TOGGLE_CROSS_LINES,
            () -> onMprView(v -> toggleCrossLines(v, false)))
        .on(
            ShortcutManager.ID_MPR_TOGGLE_CROSS_LINES_ALL,
            () -> onMprView(v -> toggleCrossLines(v, true)))
        .on(ShortcutManager.ID_MPR_CYCLE_MIP, this::cycleSlabMode);
  }

  private void onMprView(Consumer<MprView> action) {
    if (selectedView2dContainer.getSelectedViewCanvas() instanceof MprView mprView) {
      action.accept(mprView);
    }
  }

  private static void toggleCrossCenter(MprView mprView, boolean allViews) {
    boolean showCenter = MprView.getViewProperty(mprView, MprView.SHOW_CROSS_CENTER);
    mprView.showCrossCenter(!showCenter, allViews); // NOSONAR mprView is never null
  }

  private static void toggleCrossLines(MprView mprView, boolean allViews) {
    boolean hidden = MprView.getViewProperty(mprView, MprView.HIDE_CROSSLINES);
    mprView.showCrossLines(hidden, allViews); // NOSONAR mprView is never null
  }

  /** The projection of the selected pane, an MPR view or a MIP of a stack, goes to the next. */
  private void cycleSlabMode() {
    ViewCanvas<DicomImageElement> view = selectedView2dContainer.getSelectedViewCanvas();
    if (view instanceof MprView mprView) {
      cycleMipType(mprView);
    } else if (view instanceof MipView) {
      // A stack keeps a projection: None would put the plain stack back
      Slab.of(view)
          .ifPresent(
              slab -> {
                MipView.Type next =
                    switch (slab.type()) {
                      case MAX -> MipView.Type.MIN;
                      case MIN -> MipView.Type.MEAN;
                      default -> MipView.Type.MAX;
                    };
                slab.apply(next, slab.extent());
              });
    }
  }

  private static void cycleMipType(MprView mprView) {
    MprController controller = mprView.getMprController();
    if (controller != null) {
      ComboItemListener<MipView.Type> mipCombo = controller.getMipTypeOption();
      MipView.Type currentType = (MipView.Type) mipCombo.getSelectedItem();
      MipView.Type[] types = MipView.Type.values();
      mipCombo.setSelectedItemWithoutTriggerAction(
          types[(currentType.ordinal() + 1) % types.length]);
      controller.updateAllViews();
    }
  }

  private DicomExplorer getDicomExplorer() {
    DataExplorerView dicomView = GuiUtils.getUICore().getExplorerPlugin(DicomExplorer.NAME);
    if (dicomView instanceof DicomExplorer dicom) {
      return dicom;
    }
    return null;
  }

  private void moveEntity(
      BiFunction<DicomExplorer, ViewCanvas<DicomImageElement>, MediaSeries<? extends MediaElement>>
          moveFunction) {
    ImageViewerPlugin<DicomImageElement> container = getSelectedView2dContainer();
    if (container == null) {
      return;
    }
    ViewCanvas<DicomImageElement> view = getSelectedViewPane();
    if (view != null) {
      DicomExplorer dicom = getDicomExplorer();
      if (dicom != null) {
        MediaSeries<? extends MediaElement> series = moveFunction.apply(dicom, view);
        if (series != null) {
          fireSeriesViewerListeners(
              new SeriesViewerEvent(container, series, null, EVENT.SELECT_VIEW));
        }
      }
    }
  }

  private void movePatient(ListPosition position) {
    moveEntity((dicom, view) -> dicom.movePatient(view, position));
  }

  private void moveStudy(ListPosition position) {
    moveEntity((dicom, view) -> dicom.moveStudy(view, position));
  }

  private void moveSeries(ListPosition position) {
    moveEntity((dicom, view) -> dicom.moveSeries(view, position));
  }

  @Override
  public void keyReleased(KeyEvent e) {
    // Do nothing
  }

  private void keyPreset(int keyEvent, int modifiers) {
    Optional<? extends ComboItemListener<?>> presetAction = getAction(ActionW.PRESET);
    if (modifiers == 0 && presetAction.isPresent() && presetAction.get().isActionEnabled()) {
      ComboItemListener<?> presetComboListener = presetAction.get();
      DefaultComboBoxModel<?> model = presetComboListener.getModel();
      for (int i = 0; i < model.getSize(); i++) {
        PresetWindowLevel val = (PresetWindowLevel) model.getElementAt(i);
        if (val.getKeyCode() == keyEvent) {
          presetComboListener.setSelectedItem(val);
          return;
        }
      }
    }
  }

  @Override
  public void setSelectedView2dContainer(
      ImageViewerPlugin<DicomImageElement> selectedView2dContainer) {
    if (this.selectedView2dContainer != null) {
      this.selectedView2dContainer.setMouseActions(null);
    }

    ImageViewerPlugin<DicomImageElement> oldContainer = this.selectedView2dContainer;
    this.selectedView2dContainer = selectedView2dContainer;

    if (selectedView2dContainer != null) {
      Optional<ComboItemListener<SynchView>> synchAction = getAction(ActionW.SYNCH);
      Optional<ComboItemListener<MigLayoutModel>> layoutAction = getAction(ActionW.LAYOUT);
      if (oldContainer == null
          || !oldContainer.getClass().equals(selectedView2dContainer.getClass())) {
        layoutAction.ifPresent(
            a ->
                a.setDataListWithoutTriggerAction(
                    selectedView2dContainer.getLayoutList().toArray(new MigLayoutModel[0])));
      }
      if (oldContainer != null) {
        ViewCanvas<DicomImageElement> pane = oldContainer.getSelectedViewCanvas();
        if (pane != null) {
          pane.setFocused(false);
        }
      }
      synchAction.ifPresent(
          a -> a.setSelectedItemWithoutTriggerAction(selectedView2dContainer.getSynchView()));
      layoutAction.ifPresent(
          a ->
              a.setSelectedItemWithoutTriggerAction(
                  selectedView2dContainer.getOriginalLayoutModel()));
      // binds the actions to the selected pane first: the listeners of the synch view (registered
      // at its end) redraw the crosslines with the scroll slider, which must hold the slice of
      // this pane and not the one of the viewer selected before (or both would jump to it)
      if (!updateComponentsListener(selectedView2dContainer.getSelectedViewCanvas())) {
        // a viewer restored or hung while another was selected, its pane without an image yet:
        // the listeners of its synch view are registered against this event manager now
        updateAllListeners(selectedView2dContainer, selectedView2dContainer.getSynchView());
      }
      selectedView2dContainer.setMouseActions(mouseActions);
      ViewCanvas<DicomImageElement> pane = selectedView2dContainer.getSelectedViewCanvas();
      if (pane != null) {
        pane.setFocused(true);
      }
    } else {
      // no viewer left: the lists that named the series of the last one must not keep them
      getAction(FusionAction.SERIES)
          .ifPresent(a -> a.setDataListWithoutTriggerAction(new Object[0]));
      getAction(SubtractionAction.MASK)
          .ifPresent(a -> a.setDataListWithoutTriggerAction(new Object[0]));
    }
  }

  /** process the action events. */
  @Override
  public void actionPerformed(ActionEvent evt) {
    cinePlay(evt.getActionCommand());
  }

  private void cinePlay(String command) {
    if (command != null) {
      if (command.equals(ActionW.CINESTART.cmd())) {
        getAction(ActionW.SCROLL_SERIES).ifPresent(SliderCineListener::start);
      } else if (command.equals(ActionW.CINESTOP.cmd())) {
        getAction(ActionW.SCROLL_SERIES).ifPresent(SliderCineListener::stop);
      }
    }
  }

  @Override
  public String resolvePlaceholders(String template) {
    return DicomExportAction.resolvePlaceholders(template, this);
  }

  @Override
  public void dicomExportAction(Launcher launcher) {
    if (launcher != null && launcher.getConfiguration().isDicomSelectionAction()) {
      DicomExplorer dicom = getDicomExplorer();
      if (dicom != null) {
        DicomModel dicomModel = dicom.getDataExplorerModel();
        DicomExportAction action = new DicomExportAction(launcher, dicomModel);
        try {
          action.execute();
        } catch (IOException e) {
          LOGGER.error("Copy DICOM failed", e);
        }
      }
    }
  }

  @Override
  public void resetDisplay() {
    reset(ResetTools.ALL);
  }

  /** The same tool of the core enumeration, which callers of the base manager pass. */
  @Override
  public void reset(org.weasis.core.ui.editor.image.ResetTools action) {
    reset(ResetTools.valueOf(action.name()));
  }

  public void reset(ResetTools action) { // NOSONAR the DICOM enumeration; the core one is above
    AuditLog.LOGGER.info("reset action:{}", action.name());
    if (ResetTools.ALL.equals(action)) {
      resetAll();
    } else if (ResetTools.ZOOM.equals(action)) {
      // Pass the value 0.0 (convention: default value according the zoom type) directly to the
      // property change, otherwise the value is adjusted by the BoundedRangeModel
      firePropertyChange(
          ActionW.SYNCH.cmd(),
          null,
          new SynchEvent(getSelectedViewPane(), ActionW.ZOOM.cmd(), 0.0));
    } else if (ResetTools.ROTATION.equals(action)) {
      getAction(ActionW.ROTATION).ifPresent(a -> a.setSliderValue(0));
    } else if (ResetTools.WL.equals(action)) {
      resetWindowLevel();
    } else if (ResetTools.PAN.equals(action)) {
      // Broadcast so the selected view and every PAN-synchronized view re-center through the
      // per-action gate. A CENTER point would center the view on the image point (0,0), its
      // corner, which only went unnoticed while the next scroll centered the image again.
      firePropertyChange(
          ActionW.SYNCH.cmd(),
          null,
          new SynchEvent(
              getSelectedViewPane(), ActionW.PAN.cmd(), new PanPoint(PanPoint.State.RESET)));
    }
  }

  private void resetWindowLevel() {
    // Select the default preset: this updates the window/level sliders and the preset combo and
    // propagates the preset to the views that synchronize it.
    Optional<? extends ComboItemListener<?>> presetAction = getAction(ActionW.PRESET);
    presetAction.ifPresent(a -> a.setSelectedItem(a.getFirstItem()));
    SynchEvent event = new SynchEvent(getSelectedViewPane());
    if (presetAction.map(ComboItemListener::getFirstItem).orElse(null)
        instanceof PresetWindowLevel preset) {
      // The values of the preset itself: those of the sliders are rounded to a slider step
      event.put(ActionW.WINDOW.cmd(), preset.getWindow());
      event.put(ActionW.LEVEL.cmd(), preset.getLevel());
    } else {
      getAction(ActionW.WINDOW).ifPresent(a -> event.put(ActionW.WINDOW.cmd(), a.getRealValue()));
      getAction(ActionW.LEVEL).ifPresent(a -> event.put(ActionW.LEVEL.cmd(), a.getRealValue()));
    }
    firePropertyChange(ActionW.SYNCH.cmd(), null, event);
  }

  private void resetAll() {
    ViewCanvas<DicomImageElement> selectedView = getSelectedViewPane();
    // Fusion is an opt-in, container-wide overlay: reset disables it on every pane and updates
    // the fusion controls, so the view returns to the plain base image like any non-fused view.
    getAction(FusionAction.ENABLE)
        .ifPresent(
            a -> {
              if (a.isSelected()) {
                a.setSelected(false);
              }
            });
    // RESET is not a per-view synchronizable action, so linked views filter it out: only the
    // selected (issuing) view performs the full reset here.
    firePropertyChange(
        ActionW.SYNCH.cmd(), null, new SynchEvent(selectedView, ActionW.RESET.cmd(), true));
    if (selectedView == null) {
      return;
    }
    // Propagate the reset of each individually synchronized action to the linked views
    SynchEvent event = new SynchEvent(selectedView);
    event.put(ActionW.ZOOM.cmd(), 0.0);
    event.put(ActionW.ROTATION.cmd(), selectedView.getActionValue(ActionW.ROTATION.cmd()));
    event.put(
        ActionW.FLIP.cmd(),
        LangUtil.nullToFalse((Boolean) selectedView.getActionValue(ActionW.FLIP.cmd())));
    getAction(ActionW.WINDOW).ifPresent(a -> event.put(ActionW.WINDOW.cmd(), a.getRealValue()));
    getAction(ActionW.LEVEL).ifPresent(a -> event.put(ActionW.LEVEL.cmd(), a.getRealValue()));
    // The linked views are back on the default preset too, not on values set by hand
    getAction(ActionW.PRESET)
        .map(ComboItemListener::getSelectedItem)
        .ifPresent(
            preset -> {
              event.put(ActionW.PRESET.cmd(), preset);
              event.put(ActionW.DEFAULT_PRESET.cmd(), true);
            });
    firePropertyChange(ActionW.SYNCH.cmd(), null, event);
  }

  @Override
  public synchronized boolean updateComponentsListener(ViewCanvas<DicomImageElement> view2d) {
    if (view2d == null) {
      return false;
    }

    if (selectedView2dContainer == null
        || view2d != selectedView2dContainer.getSelectedViewCanvas()) {
      return false;
    }

    clearAllPropertyChangeListeners();
    Optional<SliderCineListener> cineAction = getAction(ActionW.SCROLL_SERIES);

    if (view2d.getSourceImage() == null) {
      enableActions(false);
      MediaSeries<DicomImageElement> series = view2d.getSeries();
      if (series != null) {
        // Let scrolling if only one image is corrupted in the series: from the slice of this pane,
        // with the listeners of the synch view (cleared above) so that the slider reaches it
        int maxSlice =
            series.size(
                (Filter<DicomImageElement>) view2d.getActionValue(ActionW.FILTERED_SERIES.cmd()));
        int currentSlice = view2d.getFrameIndex() + 1;
        cineAction.ifPresent(
            a -> {
              a.setSliderMinMaxValue(1, Math.max(1, maxSlice), currentSlice, false);
              a.enableAction(true);
            });
        if (ViewportPane.isTile(view2d)) {
          // A tile past the end of the series: the KO selection and its filter are the ones of
          // the viewport and stay reachable from it
          updateKeyObjectComponentsListener(view2d);
        }
        ComboItemListener<SynchView> synchAction = getAction(ActionW.SYNCH).orElse(null);
        updateAllListeners(
            selectedView2dContainer,
            synchAction == null
                ? SynchView.DEFAULT_STACK
                : (SynchView) synchAction.getSelectedItem());
      }
      View2dContainer.UI.updateDynamicTools(series);
      return false;
    }

    if (!enabledAction) {
      enableActions(true);
    }

    View2dContainer.UI.updateDynamicTools(view2d.getSeries());

    OpManager dispOp = view2d.getDisplayOpManager();

    updateWindowLevelComponentsListener(view2d.getImage(), view2d);

    getAction(ActionW.LUT)
        .ifPresent(
            a -> {
              ByteLut shown =
                  dispOp.getParamValue(PseudoColorOp.OP_NAME, PseudoColorOp.P_LUT).orElse(null)
                          instanceof ByteLut lut
                      ? lut
                      : ColorLut.IMAGE.getByteLut();
              refreshLutEntries(a, view2d.getImage(), shown);
              a.setSelectedItemWithoutTriggerAction(shown);
            });
    getAction(ActionW.INVERT_LUT)
        .ifPresent(
            a ->
                a.setSelectedWithoutTriggerAction(
                    dispOp
                        .getParamValue(
                            PseudoColorOp.OP_NAME, PseudoColorOp.P_LUT_INVERSE, Boolean.class)
                        .orElse(Boolean.FALSE)));
    getAction(ActionW.FILTER)
        .ifPresent(
            a ->
                a.setSelectedItemWithoutTriggerAction(
                    dispOp
                        .getParamValue(FilterOp.OP_NAME, FilterOp.P_KERNEL_DATA)
                        .orElse(KernelData.NONE)));
    getAction(ActionW.ROTATION)
        .ifPresent(
            a -> a.setSliderValue((Integer) view2d.getActionValue(ActionW.ROTATION.cmd()), false));
    getAction(ActionW.FLIP)
        .ifPresent(
            a ->
                a.setSelectedWithoutTriggerAction(
                    LangUtil.nullToFalse((Boolean) view2d.getActionValue(ActionW.FLIP.cmd()))));

    getAction(ActionW.ZOOM)
        .ifPresent(
            a ->
                a.setRealValue(
                    Math.abs((Double) view2d.getActionValue(ActionW.ZOOM.cmd())), false));
    getAction(ActionW.SPATIAL_UNIT)
        .ifPresent(
            a ->
                a.setSelectedItemWithoutTriggerAction(
                    view2d.getActionValue(ActionW.SPATIAL_UNIT.cmd())));

    getAction(ActionW.LENS)
        .ifPresent(
            a ->
                a.setSelectedWithoutTriggerAction(
                    (Boolean) view2d.getActionValue(ActionW.LENS.cmd())));
    Double lensZoom = (Double) view2d.getLensActionValue(ActionW.ZOOM.cmd());
    if (lensZoom != null) {
      getAction(ActionW.LENS_ZOOM).ifPresent(a -> a.setRealValue(Math.abs(lensZoom), false));
    }

    boolean isMprOrOblique =
        selectedView2dContainer instanceof MprContainer c
            && c.getMprController().getVolume() != null;
    MediaSeries<DicomImageElement> series = view2d.getSeries();
    int maxSlice;
    int currentSlice;
    if (isMprOrOblique && view2d instanceof MprView mprView) {
      MprContainer mprContainer = (MprContainer) selectedView2dContainer;
      MprController controller = mprContainer.getMprController();
      Volume<?, ?> volume = controller.getVolume();
      maxSlice = volume.getSliceSize();
      MprAxis axis = controller.getMprAxis(mprView.getPlane());
      currentSlice = axis.getSliceIndex();
    } else {
      maxSlice =
          series.size(
              (Filter<DicomImageElement>) view2d.getActionValue(ActionW.FILTERED_SERIES.cmd()));
      currentSlice = view2d.getFrameIndex() + 1;
    }
    cineAction.ifPresent(a -> a.setSliderMinMaxValue(1, maxSlice, currentSlice, false));
    updateInterestMarks(view2d);
    TimeAxis timeAxis = timeAxisOf(view2d);
    getAction(ActionW.SCROLL_TIME)
        .ifPresent(
            a -> {
              a.enableAction(timeAxis != null);
              a.setSliderMinMaxValue(
                  1, timeAxis == null ? 1 : timeAxis.size(), Math.max(1, phaseOf(view2d)), false);
            });

    getAction(ActionW.SORT_STACK)
        .ifPresent(
            a ->
                a.setSelectedItemWithoutTriggerAction(
                    view2d.getActionValue(ActionW.SORT_STACK.cmd())));
    getAction(ActionW.INVERSE_STACK)
        .ifPresent(
            a ->
                a.setSelectedWithoutTriggerAction(
                    (Boolean) view2d.getActionValue(ActionW.INVERSE_STACK.cmd())));
    boolean volume = isMprOrOblique || series.isSuitableFor3d();
    getAction(ActionW.VOLUME).ifPresent(a -> a.enableAction(volume));
    var viewport = getSelectedViewPortPane();
    boolean tiled = viewport != null && viewport.isTiled();
    getAction(MipMenu.AVAILABLE).ifPresent(a -> a.enableAction(volume && !tiled));

    getAction(ActionW.CROSSHAIR).ifPresent(a -> a.enableAction(!isMprOrOblique));
    updateKeyObjectComponentsListener(view2d);
    updateFusionComponentsListener(view2d);
    updateSubtractionComponentsListener(view2d);

    // register all actions for the selected view and for the other views register according to
    // synchview.
    ComboItemListener<SynchView> synchAction = getAction(ActionW.SYNCH).orElse(null);
    updateAllListeners(
        selectedView2dContainer,
        synchAction == null ? SynchView.DEFAULT_STACK : (SynchView) synchAction.getSelectedItem());
    // After the links are rebuilt: in a group of linked views the selected one takes the loop
    bindCine(view2d);

    view2d.updateGraphicSelectionListener(selectedView2dContainer);
    return true;
  }

  /** A multi-frame object of a modality listed in the setting plays when it is opened. */
  @Override
  public boolean startsCineByDefault(ViewCanvas<DicomImageElement> view) {
    String listed = Settings.get(CoreSettings.CINE_AUTO_START);
    DicomImageElement image = view.getImage();
    if (!StringUtil.hasText(listed) || image == null || cineFrameCount(view) < 2) {
      return false;
    }
    Integer frames = TagD.getTagValue(image, Tag.NumberOfFrames, Integer.class);
    String modality = TagD.getTagValue(view.getSeries(), Tag.Modality, String.class);
    if (frames == null || frames < 2 || modality == null) {
      return false;
    }
    for (String m : listed.split(",")) {
      if (modality.equalsIgnoreCase(m.trim())) {
        return true;
      }
    }
    return false;
  }

  @Override
  public double getCineFallbackRate() {
    double rate = Settings.get(CoreSettings.CINE_FALLBACK_RATE);
    return CineTimeline.isValidRate(rate) ? rate : super.getCineFallbackRate();
  }

  /**
   * The loop of a view: the timing of the multi-frame object it shows, or the fallback rate over a
   * stack of images.
   */
  @Override
  protected CineTimeline cineTimeline(ViewCanvas<DicomImageElement> view) {
    int count = cineFrameCount(view);
    if (count < 1) {
      return null;
    }
    if (loopOverTime(view)) {
      return TimeAxisPlay.timeline(timeAxisOf(view), Settings.get(CoreSettings.TIME_CINE_RATE));
    }
    DicomImageElement image = view.getImage();
    if (image != null
        && view.playsUnselected()
        && image.getTagValue(CineTiming.TAG) instanceof CineTiming timing) {
      return timing.timeline(count, getCineFallbackRate());
    }
    return CineTiming.fallback(count, getCineFallbackRate());
  }

  public void updateKeyObjectComponentsListener(ViewCanvas<DicomImageElement> view2d) {
    if (view2d != null) {
      Optional<? extends ComboItemListener<Object>> koSelectionAction =
          getAction(ActionW.KO_SELECTION);
      Optional<ToggleButtonListener> koToggleAction = getAction(ActionW.KO_TOGGLE_STATE);
      Optional<ToggleButtonListener> koFilterAction = getAction(ActionW.KO_FILTER);
      if (LangUtil.nullToFalse((Boolean) view2d.getActionValue("no.ko"))) {
        koToggleAction.ifPresent(a -> a.enableAction(false));
        koFilterAction.ifPresent(a -> a.enableAction(false));
        koSelectionAction.ifPresent(a -> a.enableAction(false));
      } else {
        koToggleAction.ifPresent(
            a ->
                a.setSelectedWithoutTriggerAction(
                    (Boolean) view2d.getActionValue(ActionW.KO_TOGGLE_STATE.cmd())));
        koFilterAction.ifPresent(
            a ->
                a.setSelectedWithoutTriggerAction(
                    (Boolean) view2d.getActionValue(ActionW.KO_FILTER.cmd())));

        Object[] kos = KOManager.getKOElementListWithNone(view2d).toArray();
        boolean enable = kos.length > 1;
        if (enable) {
          koSelectionAction.ifPresent(a -> a.setDataListWithoutTriggerAction(kos));
          koSelectionAction.ifPresent(
              a ->
                  a.setSelectedItemWithoutTriggerAction(
                      view2d.getActionValue(ActionW.KO_SELECTION.cmd())));
        }
        koFilterAction.ifPresent(a -> a.enableAction(enable));
        koSelectionAction.ifPresent(a -> a.enableAction(enable));
      }
    }
  }

  void updateWindowLevelComponentsListener(
      DicomImageElement image, ViewCanvas<DicomImageElement> view2d) {

    Optional<ImageOpNode> node = view2d.getDisplayOpManager().getNode(WindowOp.OP_NAME);
    if (node.isPresent()) {
      ImageOpNode n = node.get();
      PlanarImage pixels = image.getImage();
      if (pixels == null) {
        // The pixel data cannot be read: there is no value range to set up
        return;
      }
      int imageDataType = ImageConversion.convertToDataType(pixels.type());
      PresetWindowLevel preset = (PresetWindowLevel) n.getParam(ActionW.PRESET.cmd());
      boolean defaultPreset =
          LangUtil.nullToTrue((Boolean) n.getParam(ActionW.DEFAULT_PRESET.cmd()));
      Double windowValue = (Double) n.getParam(ActionW.WINDOW.cmd());
      Double levelValue = (Double) n.getParam(ActionW.LEVEL.cmd());
      LutShape lutShapeItem = (LutShape) n.getParam(ActionW.LUT_SHAPE.cmd());
      boolean pixelPadding =
          LangUtil.nullToTrue((Boolean) n.getParam(ActionW.IMAGE_PIX_PADDING.cmd()));
      PrDicomObject prDicomObject = PRManager.getWindowState(view2d, image);
      DefaultWlPresentation wlp = new DefaultWlPresentation(prDicomObject, pixelPadding);

      getAction(ActionW.DEFAULT_PRESET)
          .ifPresent(a -> a.setSelectedWithoutTriggerAction(defaultPreset));

      Optional<SliderChangeListener> windowAction = getAction(ActionW.WINDOW);
      Optional<SliderChangeListener> levelAction = getAction(ActionW.LEVEL);
      if (windowAction.isPresent() && levelAction.isPresent()) {
        double window;
        double minLevel;
        double maxLevel;
        if (windowValue == null) {
          windowValue = windowAction.get().getRealValue();
        }
        if (levelValue == null) {
          levelValue = levelAction.get().getRealValue();
        }
        Double levelMin = (Double) n.getParam(ActionW.LEVEL_MIN.cmd());
        Double levelMax = (Double) n.getParam(ActionW.LEVEL_MAX.cmd());
        double levelLow = Math.min(levelValue - windowValue / 2.0, image.getMinValue(wlp));
        double levelHigh = Math.max(levelValue + windowValue / 2.0, image.getMaxValue(wlp));
        if (levelMin == null || levelMax == null) {
          minLevel = levelLow;
          maxLevel = levelHigh;
        } else {
          minLevel = Math.min(levelMin, levelLow);
          maxLevel = Math.max(levelMax, levelHigh);
        }
        window = Math.max(windowValue, maxLevel - minLevel);

        windowAction
            .get()
            .setRealMinMaxValue(
                imageDataType >= DataBuffer.TYPE_FLOAT ? 0.00001 : 1.0, window, windowValue, false);
        levelAction.get().setRealMinMaxValue(minLevel, maxLevel, levelValue, false);
      }

      List<PresetWindowLevel> presetList = image.getPresetList(wlp);
      if (prDicomObject != null) {
        List<PresetWindowLevel> prPresets =
            (List<PresetWindowLevel>) view2d.getActionValue(PRManager.PR_PRESETS);
        if (prPresets != null && !prPresets.isEmpty()) {
          presetList = prPresets;
        }
      }

      Optional<ComboItemListener<Object>> presetAction = getAction(ActionW.PRESET);
      if (presetAction.isPresent()) {
        presetAction
            .get()
            .setDataListWithoutTriggerAction(presetList == null ? null : presetList.toArray());
        presetAction.get().setSelectedItemWithoutTriggerAction(preset);
      }

      Optional<? extends ComboItemListener<Object>> lutShapeAction = getAction(ActionW.LUT_SHAPE);
      if (lutShapeAction.isPresent()) {
        Collection<LutShape> lutShapeList =
            imageDataType >= DataBuffer.TYPE_INT
                ? Collections.singletonList(LutShape.LINEAR)
                : image.getLutShapeCollection(wlp);
        if (prDicomObject != null
            && lutShapeList != null
            && lutShapeItem != null
            && !lutShapeList.contains(lutShapeItem)) {
          // Make a copy of the image list
          ArrayList<LutShape> newList = new ArrayList<>(lutShapeList.size() + 1);
          newList.add(lutShapeItem);
          newList.addAll(lutShapeList);
          lutShapeList = newList;
        }
        lutShapeAction
            .get()
            .setDataListWithoutTriggerAction(lutShapeList == null ? null : lutShapeList.toArray());
        lutShapeAction.get().setSelectedItemWithoutTriggerAction(lutShapeItem);
      }
    }
  }

  @Override
  protected boolean isCompatible(
      MediaSeries<DicomImageElement> series1, MediaSeries<DicomImageElement> series2) {
    // Have the two series the same image plane orientation
    return ImageOrientation.hasSameOrientation(series1, series2);
  }

  public void savePreferences() {
    String plugInId = GuiUtils.getUICore().getPluginManager().getPluginId(this.getClass());
    Preferences prefs = BundlePreferences.getDefaultPreferences(plugInId);
    zoomSetting.savePreferences(prefs);
    // Mouse buttons preferences
    mouseActions.savePreferences(prefs);
    if (prefs != null) {
      // Mouse sensitivity
      Preferences prefNode = prefs.node("mouse.sensivity");
      setSliderPreference(prefNode, ActionW.WINDOW);
      setSliderPreference(prefNode, ActionW.LEVEL);
      setSliderPreference(prefNode, ActionW.SCROLL_SERIES);
      setSliderPreference(prefNode, ActionW.ROTATION);
      setSliderPreference(prefNode, ActionW.ZOOM);

      prefNode = prefs.node("other"); // NON-NLS
      BundlePreferences.putBooleanPreferences(
          prefNode,
          WindowOp.P_APPLY_WL_COLOR,
          options.getBooleanProperty(WindowOp.P_APPLY_WL_COLOR, true));
      BundlePreferences.putBooleanPreferences(
          prefNode,
          WindowOp.P_INVERSE_LEVEL,
          options.getBooleanProperty(WindowOp.P_INVERSE_LEVEL, true));
      BundlePreferences.putBooleanPreferences(
          prefNode, PRManager.PR_APPLY, options.getBooleanProperty(PRManager.PR_APPLY, false));

      BundlePreferences.putIntPreferences(
          prefNode, View2d.P_CROSSHAIR_MODE, options.getIntProperty(View2d.P_CROSSHAIR_MODE, 1));
      BundlePreferences.putIntPreferences(
          prefNode,
          View2d.P_CROSSHAIR_CENTER_GAP,
          options.getIntProperty(View2d.P_CROSSHAIR_CENTER_GAP, 40));

      Preferences containerNode =
          prefs.node(View2dContainer.UI.clazz.getSimpleName().toLowerCase());
      InsertableUtil.savePreferences(View2dContainer.UI.toolBars, containerNode, Type.TOOLBAR);
      InsertableUtil.savePreferences(View2dContainer.UI.tools, containerNode, Type.TOOL);

      InsertableUtil.savePreferences(
          MprContainer.UI.toolBars,
          prefs.node(MprContainer.class.getSimpleName().toLowerCase()),
          Type.TOOLBAR);
    }
  }

  private void setSliderPreference(
      Preferences prefNode, Feature<? extends SliderChangeListener> action) {
    getAction(action)
        .ifPresent(
            s ->
                BundlePreferences.putDoublePreferences(
                    prefNode, action.cmd(), s.getMouseSensitivity()));
  }

  private void getSliderPreference(
      Preferences prefNode, Feature<? extends SliderChangeListener> action, double defVal) {
    getAction(action)
        .ifPresent(s -> s.setMouseSensitivity(prefNode.getDouble(action.cmd(), defVal)));
  }

  public MediaSeries<DicomImageElement> getSelectedSeries() {
    ViewCanvas<DicomImageElement> pane = getSelectedViewPane();
    if (pane != null) {
      return pane.getSeries();
    }
    return null;
  }

  public MediaSeries<DicomImageElement> getSelectedOriginalSeries() {
    ViewCanvas<DicomImageElement> pane = getSelectedViewPane();
    if (pane instanceof MprView mprView) {
      return mprView.getMprController().getVolume().getStack().getSeries();
    }
    if (pane == null) {
      return null;
    }
    return pane.getSeries();
  }

  public JMenu getResetMenu(String prop) {
    JMenu menu = null;
    if (isMenuEnabled(prop)) {
      ButtonGroup group = new ButtonGroup();
      menu = new JMenu(ActionW.RESET.getTitle());
      menu.setIcon(ResourceUtil.getIcon(ActionIcon.RESET));
      GuiUtils.applySelectedIconEffect(menu);
      menu.setEnabled(getSelectedSeries() != null);

      if (menu.isEnabled()) {
        for (final ResetTools action : ResetTools.values()) {
          final JMenuItem item = new JMenuItem(action.toString());
          if (ResetTools.ALL.equals(action)) {
            item.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
          }
          item.addActionListener(e -> reset(action));
          menu.add(item);
          group.add(item);
        }
      }
    }
    return menu;
  }

  public JMenu getPresetMenu(String prop) {
    JMenu menu = null;
    if (isMenuEnabled(prop)) {
      Optional<? extends ComboItemListener<?>> presetAction = getAction(ActionW.PRESET);
      if (presetAction.isPresent()) {
        menu =
            presetAction
                .get()
                .createUnregisteredRadioMenu(ActionW.PRESET.getTitle(), ActionW.WINLEVEL.getIcon());
        GuiUtils.applySelectedIconEffect(menu);
        for (Component mitem : menu.getMenuComponents()) {
          RadioMenuItem ritem = (RadioMenuItem) mitem;
          PresetWindowLevel preset = (PresetWindowLevel) ritem.getUserObject();
          if (preset.getKeyCode() > 0) {
            ritem.setAccelerator(KeyStroke.getKeyStroke(preset.getKeyCode(), 0));
          }
        }
        menu.addSeparator();
        menu.add(WindowPresetActions.saveCurrentItem(this, menu));
      }
    }
    return menu;
  }

  public JMenu getLutShapeMenu(String prop) {
    JMenu menu = null;
    if (isMenuEnabled(prop)) {
      Optional<? extends ComboItemListener<?>> lutShapeAction = getAction(ActionW.LUT_SHAPE);
      if (lutShapeAction.isPresent()) {
        menu =
            LutNames.translate(
                lutShapeAction.get().createUnregisteredRadioMenu(ActionW.LUT_SHAPE.getTitle()));
      }
    }
    return menu;
  }

  public JMenu getZoomMenu(String prop) {
    JMenu menu = null;
    if (isMenuEnabled(prop)) {
      Optional<SliderChangeListener> zoomAction = getAction(ActionW.ZOOM);
      if (zoomAction.isPresent()) {
        menu = new JMenu(ActionW.ZOOM.getTitle());
        menu.setIcon(ActionW.ZOOM.getIcon());
        GuiUtils.applySelectedIconEffect(menu);
        menu.setEnabled(zoomAction.get().isActionEnabled());

        if (zoomAction.get().isActionEnabled()) {
          for (JMenuItem jMenuItem : ZoomToolBar.getZoomListMenuItems(this)) {
            menu.add(jMenuItem);
          }
        }
      }
    }
    return menu;
  }

  public JMenu getOrientationMenu(String prop) {
    JMenu menu = null;
    if (isMenuEnabled(prop)) {
      Optional<SliderChangeListener> rotateAction = getAction(ActionW.ROTATION);
      if (rotateAction.isPresent()) {
        menu = new JMenu(Messages.common("orientation"));
        menu.setIcon(ActionW.ROTATION.getIcon());
        GuiUtils.applySelectedIconEffect(menu);
        menu.setEnabled(rotateAction.get().isActionEnabled());

        if (rotateAction.get().isActionEnabled()) {
          ShortcutManager sm = ShortcutManager.getInstance();
          JMenuItem menuItem = new JMenuItem(ActionW.RESET.getTitle());
          menuItem.addActionListener(e -> rotateAction.get().setSliderValue(0));
          menu.add(menuItem);
          menuItem = new JMenuItem(Messages.common("rotate_ccw"));
          menuItem.setIcon(ResourceUtil.getIcon(ActionIcon.ROTATE_COUNTERCLOCKWISE));
          GuiUtils.applySelectedIconEffect(menuItem);
          menuItem.setAccelerator(sm.getKeyStroke(ShortcutManager.ID_VIEWER_ROTATE_LEFT));
          menuItem.addActionListener(
              e ->
                  rotateAction
                      .get()
                      .setSliderValue((rotateAction.get().getSliderValue() + 270) % 360));
          menu.add(menuItem);
          menuItem = new JMenuItem(Messages.common("rotate_cw"));
          menuItem.setIcon(ResourceUtil.getIcon(ActionIcon.ROTATE_CLOCKWISE));
          GuiUtils.applySelectedIconEffect(menuItem);
          menuItem.setAccelerator(sm.getKeyStroke(ShortcutManager.ID_VIEWER_ROTATE_RIGHT));
          menuItem.addActionListener(
              e ->
                  rotateAction
                      .get()
                      .setSliderValue((rotateAction.get().getSliderValue() + 90) % 360));
          menu.add(menuItem);
          menuItem = new JMenuItem(Messages.common("rotate_180"));
          menuItem.addActionListener(
              e ->
                  rotateAction
                      .get()
                      .setSliderValue((rotateAction.get().getSliderValue() + 180) % 360));
          menu.add(menuItem);

          Optional<ToggleButtonListener> flipAction = getAction(ActionW.FLIP);
          if (flipAction.isPresent()) {
            menu.add(new JSeparator());
            menuItem =
                flipAction
                    .get()
                    .createUnregisteredJCCheckBoxMenuItem(
                        Messages.getString("View2dContainer.flip_h"),
                        ResourceUtil.getIcon(ActionIcon.FLIP));
            GuiUtils.applySelectedIconEffect(menuItem);
            menuItem.setAccelerator(sm.getKeyStroke(ShortcutManager.ID_VIEWER_FLIP_HORIZONTAL));
            menu.add(menuItem);
          }
        }
      }
    }
    return menu;
  }

  public JMenu getCineMenu(String prop) {
    JMenu menu = null;
    if (isMenuEnabled(prop)) {
      Optional<SliderCineListener> scrollAction = getAction(ActionW.SCROLL_SERIES);
      if (scrollAction.isPresent()) {
        menu = new JMenu(Messages.common("cine"));
        GuiUtils.applySelectedIconEffect(menu);
        menu.setEnabled(scrollAction.get().isActionEnabled());

        if (scrollAction.get().isActionEnabled()) {
          boolean playing = scrollAction.get().isCining();
          BasicActionStateValue action = playing ? ActionW.CINESTOP : ActionW.CINESTART;
          JMenuItem menuItem = new JMenuItem(action.getTitle());
          menuItem.setIcon(ResourceUtil.getIcon(playing ? ActionIcon.PAUSE : ActionIcon.EXECUTE));
          GuiUtils.applySelectedIconEffect(menuItem);
          menuItem.setActionCommand(action.cmd());
          menuItem.setAccelerator(
              ShortcutManager.getInstance().getKeyStroke(ActionW.CINESTART.cmd()));
          menuItem.addActionListener(EventManager.getInstance());
          menu.add(menuItem);

          // Every view of the viewer: the ones that hold more than one image
          boolean anyPlaying = isAnyCinePlaying(selectedView2dContainer);
          if (anyPlaying || cineViews(selectedView2dContainer).size() > 1) {
            JMenuItem all =
                new JMenuItem(
                    anyPlaying
                        ? org.weasis.core.Messages.getString("Cine.stop_all")
                        : org.weasis.core.Messages.getString("Cine.play_all"));
            all.setAccelerator(
                ShortcutManager.getInstance().getKeyStroke(ShortcutManager.ID_VIEWER_CINE_ALL));
            all.addActionListener(_ -> toggleAllCine());
            menu.add(all);
          }

          Optional<ToggleButtonListener> sweepAction = getAction(ActionW.CINE_SWEEP);
          if (sweepAction.isPresent()) {
            menu.add(new JSeparator());
            menuItem =
                sweepAction
                    .get()
                    .createUnregisteredJCCheckBoxMenuItem(
                        ActionW.CINE_SWEEP.getTitle(), ResourceUtil.getIcon(ActionIcon.LOOP));
            GuiUtils.applySelectedIconEffect(menuItem);
            menu.add(menuItem);
          }
          addCinePlayerItems(menu, scrollAction.get());
          ViewCanvas<DicomImageElement> view = getSelectedViewPane();
          if (timeAxisOf(view) != null) {
            menu.add(new JSeparator());
            JCheckBoxMenuItem overTime =
                new JCheckBoxMenuItem(Messages.getString("Cine.over_time"), playsOverTime(view));
            overTime.addActionListener(_ -> setCineAxis(view, overTime.isSelected()));
            menu.add(overTime);
          }
        }
      }
    }
    return menu;
  }

  /** The options of the loop of the selected view: every image, and the part that is played. */
  private void addCinePlayerItems(JMenu menu, SliderCineListener scroll) {
    ViewCanvas<DicomImageElement> view = getSelectedViewPane();
    CineClock<ViewCanvas<DicomImageElement>> clock = getCineClock();
    ViewCanvas<DicomImageElement> playing = clock.playingView(view);
    ViewCanvas<DicomImageElement> owner = playing == null ? view : playing;
    CinePlayer player = clock.player(owner);
    if (player == null) {
      return;
    }
    JCheckBoxMenuItem everyFrame =
        new JCheckBoxMenuItem(
            org.weasis.core.Messages.getString("Cine.every_frame"), player.isEveryFrame());
    everyFrame.addActionListener(_ -> player.setEveryFrame(everyFrame.isSelected()));
    menu.add(everyFrame);

    menu.add(new JSeparator());
    CineTimeline timeline = player.getTimeline();
    int current = cinePosition(view);
    JMenuItem from = new JMenuItem(org.weasis.core.Messages.getString("Cine.loop_from"));
    from.setEnabled(current < timeline.last());
    from.addActionListener(_ -> setCineRange(owner, player, current, player.getTimeline().last()));
    menu.add(from);
    JMenuItem to = new JMenuItem(org.weasis.core.Messages.getString("Cine.loop_to"));
    to.setEnabled(current > timeline.first());
    to.addActionListener(_ -> setCineRange(owner, player, player.getTimeline().first(), current));
    menu.add(to);
    JMenuItem whole = new JMenuItem(org.weasis.core.Messages.getString("Cine.loop_whole"));
    whole.setEnabled(player.getUserRange() != null);
    whole.addActionListener(_ -> setCineRange(owner, player, -1, -1));
    menu.add(whole);
  }

  private void setCineRange(
      ViewCanvas<DicomImageElement> view, CinePlayer player, int first, int last) {
    player.setUserRange(first < 0 ? null : new int[] {first, last}, getCineClock().now());
    getCineClock().adjustTimer();
    view.getJComponent().repaint();
  }

  public JMenu getSortStackMenu(String prop) {
    JMenu menu = null;
    if (isMenuEnabled(prop)) {
      Optional<ComboItemListener<SeriesComparator<?>>> sortStackAction =
          getAction(ActionW.SORT_STACK);
      if (sortStackAction.isPresent()) {
        menu =
            sortStackAction
                .get()
                .createUnregisteredRadioMenu(Messages.getString("View2dContainer.sort_stack"));
        Optional<ToggleButtonListener> inverseStackAction = getAction(ActionW.INVERSE_STACK);
        if (inverseStackAction.isPresent()) {
          menu.add(new JSeparator());
          menu.add(
              inverseStackAction
                  .get()
                  .createUnregisteredJCCheckBoxMenuItem(
                      Messages.getString("View2dContainer.inv_stack")));
        }
      }
    }
    return menu;
  }

  public JMenu getLutMenu(String prop) {
    JMenu menu = null;
    if (isMenuEnabled(prop)) {
      Optional<ComboItemListener<ByteLut>> lutAction = getAction(ActionW.LUT);
      if (lutAction.isPresent()) {
        ViewCanvas<DicomImageElement> view = getSelectedViewPane();
        DicomImageElement image = view == null ? null : view.getImage();
        ColorMapRadioMenu radioMenu = new ColorMapRadioMenu();
        radioMenu.setModel(lutAction.get().getModel());
        radioMenu.setModality(
            image == null ? null : TagD.getTagValue(image, Tag.Modality, String.class));
        menu = radioMenu.createMenu(ActionW.LUT.getTitle(), ResourceUtil.getIcon(ActionIcon.LUT));
        menu.setEnabled(lutAction.get().isActionEnabled());
        menu.addSeparator();
        GuiUtils.addItemToMenu(menu, radioMenu.createFavoriteItem());
        menu.add(LutToolBar.buildEditMapsItem(this, view == null ? null : view.getJComponent()));
      }
    }
    return menu;
  }

  public JCheckBoxMenuItem getLutInverseMenu(String prop) {
    JCheckBoxMenuItem menu = null;
    if (isMenuEnabled(prop)) {
      Optional<ToggleButtonListener> inverseLutAction = getAction(ActionW.INVERT_LUT);
      if (inverseLutAction.isPresent()) {
        menu =
            inverseLutAction
                .get()
                .createUnregisteredJCCheckBoxMenuItem(
                    ActionW.INVERT_LUT.getTitle(), ResourceUtil.getIcon(ActionIcon.INVERSE_LUT));
      }
    }
    return menu;
  }

  public JMenu getFilterMenu(String prop) {
    JMenu menu = null;
    if (isMenuEnabled(prop)) {
      Optional<ComboItemListener<KernelData>> filterAction = getAction(ActionW.FILTER);
      if (filterAction.isPresent()) {
        menu =
            filterAction
                .get()
                .createUnregisteredRadioMenu(
                    Messages.common("filter"), ResourceUtil.getIcon(ActionIcon.FILTER));
      }
    }
    return menu;
  }
}
