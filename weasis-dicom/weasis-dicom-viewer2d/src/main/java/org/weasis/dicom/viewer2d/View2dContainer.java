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

import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.prefs.Preferences;
import javax.swing.Action;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JSeparator;
import javax.swing.SwingUtilities;
import org.dcm4che3.data.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.explorer.DataExplorerView;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.explorer.model.DataExplorerModel;
import org.weasis.core.api.gui.Insertable.Type;
import org.weasis.core.api.gui.InsertableFactory;
import org.weasis.core.api.gui.InsertableUtil;
import org.weasis.core.api.gui.layout.MigLayoutModel;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.ComboItemListener;
import org.weasis.core.api.gui.util.Filter;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.ShortcutManager;
import org.weasis.core.api.gui.util.SliderChangeListener;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.media.data.SeriesEvent;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.service.BundlePreferences;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.api.util.ResourceUtil.OtherIcon;
import org.weasis.core.ui.docking.DockableTool;
import org.weasis.core.ui.docking.PluginTool;
import org.weasis.core.ui.docking.ToolContribution;
import org.weasis.core.ui.editor.SeriesViewerEvent;
import org.weasis.core.ui.editor.SeriesViewerEvent.EVENT;
import org.weasis.core.ui.editor.SeriesViewerFactory;
import org.weasis.core.ui.editor.SeriesViewerListener;
import org.weasis.core.ui.editor.SeriesViewerUI;
import org.weasis.core.ui.editor.ViewContext;
import org.weasis.core.ui.editor.ViewContexts;
import org.weasis.core.ui.editor.ViewerOpenOptions;
import org.weasis.core.ui.editor.ViewerPlacement;
import org.weasis.core.ui.editor.ViewerPluginBuilder;
import org.weasis.core.ui.editor.image.DefaultView2d;
import org.weasis.core.ui.editor.image.ImageViewerEventManager;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.MeasureToolBar;
import org.weasis.core.ui.editor.image.RotationToolBar;
import org.weasis.core.ui.editor.image.SynchView;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewState;
import org.weasis.core.ui.editor.image.ViewerToolBar;
import org.weasis.core.ui.editor.image.ViewportPane;
import org.weasis.core.ui.editor.image.ZoomToolBar;
import org.weasis.core.ui.editor.image.dockable.MeasureTool;
import org.weasis.core.ui.editor.image.dockable.MiniTool;
import org.weasis.core.ui.model.graphic.imp.seg.SegRegion;
import org.weasis.core.ui.pref.LauncherToolBar;
import org.weasis.core.ui.util.ColorLayerUI;
import org.weasis.core.ui.util.DefaultAction;
import org.weasis.core.ui.util.PrintDialog;
import org.weasis.core.ui.util.SegRegionTool;
import org.weasis.core.ui.util.Toolbar;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.DicomSpecialElement;
import org.weasis.dicom.codec.KOSpecialElement;
import org.weasis.dicom.codec.PRSpecialElement;
import org.weasis.dicom.codec.PresentationStateReader;
import org.weasis.dicom.codec.SpecialElementOverlay;
import org.weasis.dicom.codec.SpecialElementRegion;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.DicomViewerPlugin;
import org.weasis.dicom.explorer.main.DicomExplorer;
import org.weasis.dicom.explorer.print.DicomPrintDestination;
import org.weasis.dicom.viewer2d.dockable.DisplayTool;
import org.weasis.dicom.viewer2d.dockable.HangingWhyTool;
import org.weasis.dicom.viewer2d.dockable.ImageTool;
import org.weasis.dicom.viewer2d.dockable.SegmentationTool;
import org.weasis.dicom.viewer2d.fusion.FusionController;
import org.weasis.dicom.viewer2d.subtraction.SubtractionController;

public class View2dContainer extends DicomViewerPlugin implements PropertyChangeListener {
  private static final Logger LOGGER = LoggerFactory.getLogger(View2dContainer.class);

  public static final MigLayoutModel VIEWS_2x1_r1xc2_dump =
      new MigLayoutModel(
          View2dContainer.class.getResourceAsStream("/config/layoutModel.properties"), // NON-NLS
          "layout_dump", // NON-NLS
          Messages.getString("View2dContainer.layout_dump"));
  public static final MigLayoutModel VIEWS_2x1_r1xc2_histo =
      new MigLayoutModel(
          View2dContainer.class.getResourceAsStream(
              "/config/layoutModelHisto.properties"), // NON-NLS
          "layout_histo", // NON-NLS
          Messages.common("histogram"));

  // Unmodifiable list of the default layout elements
  /**
   * The grids of the layout menu, the same on every screen. Any other uniform grid is reached by
   * its id {@code <rows>x<cols>} (commands, hanging protocols) or made by the user as a custom
   * layout.
   */
  public static final List<MigLayoutModel> DEFAULT_LAYOUT_LIST =
      List.of(
          VIEWS_1x1,
          VIEWS_1x2,
          VIEWS_2x1,
          VIEWS_1x3,
          VIEWS_2x2_f2,
          VIEWS_2x2,
          VIEWS_2x3,
          VIEWS_2x1_r1xc2_dump,
          VIEWS_2x1_r1xc2_histo);

  public static final SeriesViewerUI UI = new SeriesViewerUI(View2dContainer.class);

  public View2dContainer() {
    this(VIEWS_1x1, null, View2dFactory.NAME, ResourceUtil.getIcon(OtherIcon.XRAY), null);
  }

  public View2dContainer(
      MigLayoutModel layoutModel, String uid, String pluginName, Icon icon, String tooltips) {
    super(EventManager.getInstance(), layoutModel, uid, pluginName, icon, tooltips);

    SynchView syncView = SynchView.DEFAULT_STACK;
    synchView.resetSynchData();
    setSynchView(syncView);
    addComponentListener(
        new ComponentAdapter() {

          @Override
          public void componentResized(ComponentEvent e) {
            ImageViewerPlugin<DicomImageElement> container =
                EventManager.getInstance().getSelectedView2dContainer();
            if (container == View2dContainer.this) {
              Optional<ComboItemListener<MigLayoutModel>> layoutAction =
                  EventManager.getInstance().getAction(ActionW.LAYOUT);
              layoutAction.ifPresent(
                  a ->
                      a.setDataListWithoutTriggerAction(
                          getLayoutList().toArray(new MigLayoutModel[0])));
            }
          }
        });

    if (!UI.init.getAndSet(true)) {
      List<Toolbar> toolBars = UI.toolBars;

      // Add standard toolbars
      String plugInId = GuiUtils.getUICore().getPluginManager().getPluginId(this.getClass());
      if (plugInId == null) {
        LOGGER.error("Cannot get BundleContext");
        return;
      }
      ImageViewerEventManager<DicomImageElement> evtMg = getEventManager();

      String componentName = InsertableUtil.getCName(this.getClass());
      String key = "enable"; // NON-NLS
      WProperties preferences = GuiUtils.getUICore().getSystemPreferences();

      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(ViewerToolBar.class),
          key,
          true)) {
        toolBars.add(
            new ViewerToolBar<>(
                evtMg, evtMg.getMouseActions().getActiveButtons(), preferences, 10));
      }
      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(MeasureToolBar.class),
          key,
          true)) {
        toolBars.add(new MeasureToolBar(evtMg, 11));
      }
      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(ZoomToolBar.class),
          key,
          true)) {
        toolBars.add(new ZoomToolBar(evtMg, 20, true));
      }
      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(RotationToolBar.class),
          key,
          true)) {
        toolBars.add(new RotationToolBar(evtMg, 30));
      }
      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(LutToolBar.class),
          key,
          true)) {
        toolBars.add(new LutToolBar(evtMg, 40));
      }
      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(RedactionToolBar.class),
          key,
          true)) {
        toolBars.add(new RedactionToolBar(evtMg, 45));
      }
      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(Basic3DToolBar.class),
          key,
          true)) {
        toolBars.add(new Basic3DToolBar(50));
      }
      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(CineToolBar.class),
          key,
          true)) {
        toolBars.add(new CineToolBar(80));
      }
      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(KeyObjectToolBar.class),
          key,
          true)) {
        toolBars.add(new KeyObjectToolBar(90));
      }
      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(HangingProtocolBar.class),
          key,
          true)) {
        toolBars.add(new HangingProtocolBar(95));
      }
      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(LauncherToolBar.class),
          key,
          true)) {
        toolBars.add(new LauncherToolBar(evtMg, 130));
      }

      List<DockableTool> tools = UI.tools;
      PluginTool tool;

      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(MiniTool.class),
          key,
          true)) {
        tool = miniTool(eventManager);
        tools.add(tool);
      }

      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(ImageTool.class),
          key,
          true)) {
        tool = new ImageTool(ImageTool.BUTTON_NAME);
        tools.add(tool);
      }

      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(DisplayTool.class),
          key,
          true)) {
        tool = new DisplayTool(DisplayTool.BUTTON_NAME);
        tools.add(tool);
        eventManager.addSeriesViewerListener((SeriesViewerListener) tool);
      }

      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(MeasureTool.class),
          key,
          true)) {
        tool = new MeasureTool(eventManager);
        tools.add(tool);
      }

      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(HangingWhyTool.class),
          key,
          true)) {
        tool = new HangingWhyTool();
        tools.add(tool);
        eventManager.addSeriesViewerListener((SeriesViewerListener) tool);
      }

      InsertableUtil.sortInsertable(tools);

      // Send event to synchronize the series selection.
      DataExplorerView dicomView = GuiUtils.getUICore().getExplorerPlugin(DicomExplorer.NAME);
      if (dicomView != null) {
        eventManager.addSeriesViewerListener((SeriesViewerListener) dicomView);
      }

      Preferences prefs = BundlePreferences.getDefaultPreferences(plugInId);
      if (prefs != null) {
        InsertableUtil.applyPreferences(toolBars, prefs, plugInId, componentName, Type.TOOLBAR);
        InsertableUtil.applyPreferences(tools, prefs, plugInId, componentName, Type.TOOL);
      }
    }
  }

  @Override
  public void setSelectedImagePaneFromFocus(ViewCanvas<DicomImageElement> viewCanvas) {
    setSelectedImagePane(viewCanvas);
    if (viewCanvas != null && viewCanvas.getSeries() instanceof DicomSeries series) {
      DicomSeries.startPreloading(
          series,
          series.copyOfMedias(
              (Filter<DicomImageElement>) viewCanvas.getActionValue(ActionW.FILTERED_SERIES.cmd()),
              viewCanvas.getCurrentSortComparator()),
          viewCanvas.getFrameIndex());
    }
  }

  @Override
  public JMenu fillSelectedPluginMenu(JMenu menuRoot) {
    if (menuRoot != null) {
      menuRoot.removeAll();
      if (eventManager instanceof EventManager manager) {
        MediaSeries<DicomImageElement> series = EventManager.getInstance().getSelectedSeries();
        if (series != null) {
          JMenu menu = new JMenu(Messages.getString("open.new.tab"));
          List<SeriesViewerFactory> plugins =
              GuiUtils.getUICore().getViewerFactoryList(new String[] {series.getMimeType()});
          for (final SeriesViewerFactory viewerFactory : plugins) {
            if (viewerFactory.canReadSeries(series)) {
              JMenuItem menuFactory = new JMenuItem(viewerFactory.getUIName());
              menuFactory.setIcon(viewerFactory.getIcon());
              GuiUtils.applySelectedIconEffect(menuFactory);
              menuFactory.addActionListener(
                  e ->
                      new ViewerPluginBuilder(
                              viewerFactory,
                              List.of(series),
                              (DataExplorerModel) series.getTagValue(TagW.ExplorerModel),
                              ViewerOpenOptions.builder()
                                  .placement(ViewerPlacement.newTab())
                                  .build())
                          .open());
              menu.add(menuFactory);
            }
          }

          menuRoot.add(menu);
        }
        // The same menus as the context menu of the selected view (View2d.displayMenus), always
        // shown here; the editor of the slab opens in the middle of that view
        View2d view = getSelectedViewCanvas() instanceof View2d v ? v : null;
        int x = view == null ? 0 : view.getWidth() / 2;
        int y = view == null ? 0 : view.getHeight() / 2;
        for (List<JMenuItem> group :
            View2d.displayMenus(manager, view, name -> null, false, x, y)) {
          if (menuRoot.getMenuComponentCount() > 0) {
            menuRoot.add(new JSeparator());
          }
          group.forEach(menuRoot::add);
        }
      }
    }
    return menuRoot;
  }

  @Override
  public void addSeries(MediaSeries<DicomImageElement> sequence) {
    if (DicomModel.isHiddenModality(sequence)) {
      return;
    }
    ViewCanvas<DicomImageElement> pane = getSelectedViewCanvas();
    super.addSeries(sequence);
    if (pane != null && pane.getSeries() == sequence) {
      // A run whose DICOM asks for the subtracted display opens as its subtraction preview
      SubtractionController.previewIfRecommended(this, pane);
    }
  }

  @Override
  public void close() {
    View2dFactory.closeSeriesViewer(this);
    super.close();
  }

  /** Takes the time axis of the series again once a burst of loaded images settles. */
  private final javax.swing.Timer timeAxisRefresh = newTimeAxisRefresh();

  private javax.swing.Timer newTimeAxisRefresh() {
    javax.swing.Timer timer = new javax.swing.Timer(400, _ -> refreshTimeAxes());
    timer.setRepeats(false);
    return timer;
  }

  private void refreshTimeAxes() {
    boolean changed = false;
    for (ViewCanvas<DicomImageElement> v : getAllCanvasesIncludingPanes()) {
      if (v instanceof View2d view && view.refreshTimeAxis()) {
        changed = true;
        v.getJComponent().repaint();
      }
    }
    ViewCanvas<DicomImageElement> selected = getSelectedViewCanvas();
    if (changed && selected != null) {
      eventManager.updateComponentsListener(selected);
    }
  }

  @Override
  public void propertyChange(PropertyChangeEvent evt) {

    if (evt instanceof ObservableEvent event) {
      ObservableEvent.BasicAction action = event.getActionCommand();
      Object newVal = event.getNewValue();

      if (newVal instanceof SeriesEvent event2) {

        SeriesEvent.Action action2 = event2.getActionCommand();
        Object source = event2.getSource();
        Object param = event2.getParam();

        if (ObservableEvent.BasicAction.ADD.equals(action)) {

          if (SeriesEvent.Action.ADD_IMAGE.equals(action2)) {
            if (source instanceof DicomSeries series) {
              // The tiles of a viewport keep their images and fill up as a whole
              for (ViewportPane<DicomImageElement> pane : getViewportPanes()) {
                if (pane.isTiled() && pane.getSelectedCanvas().getSeries() == series) {
                  if (pane.getSelectedCanvas().getImage() == null && series.size(null) > 0) {
                    // The pane opened on the series before its download brought an image
                    pane.setSeries(series);
                  } else {
                    pane.realignTiles();
                  }
                }
              }
              // The phases of a series still loading change with its images
              timeAxisRefresh.restart();
              for (ViewCanvas<DicomImageElement> v : getAllCanvasesIncludingPanes()) {
                if (v.getSeries() == series) {
                  if (v.getImage() == null && series.size(null) > 0 && !ViewportPane.isTile(v)) {
                    // The view opened on the series before its download brought an image: a
                    // series downloaded on demand shows its first image as it lands
                    v.setSeries(series, null);
                  }
                  ViewState.repositionPending(v, false); // a restore waiting for its slice
                }
              }
              ViewCanvas<DicomImageElement> view2DPane = eventManager.getSelectedViewPane();
              if (view2DPane != null && !ViewportPane.isTile(view2DPane)) {
                DicomImageElement img = view2DPane.getImage();
                if (img != null && view2DPane.getSeries() == series) {
                  eventManager
                      .getAction(ActionW.SCROLL_SERIES)
                      .ifPresent(
                          s -> {
                            Filter<DicomImageElement> filter =
                                (Filter<DicomImageElement>)
                                    view2DPane.getActionValue(ActionW.FILTERED_SERIES.cmd());
                            int imgIndex =
                                series.getImageIndex(
                                    img, filter, view2DPane.getCurrentSortComparator());
                            if (imgIndex < 0) {
                              imgIndex = 0;
                              // add again the series for registering listeners
                              // (require at least one image)
                              view2DPane.setSeries(series, null);
                            }
                            int max = series.size(filter);
                            if (max > 0) {
                              s.setSliderMinMaxValue(1, max, imgIndex + 1);
                            }
                          });
                }
              }
            }
          } else if (SeriesEvent.Action.UPDATE_IMAGE.equals(action2)) {
            if (source instanceof DicomImageElement dcm) {
              for (ViewCanvas<DicomImageElement> v : getAllCanvasesIncludingPanes()) {
                if (dcm == v.getImage()) {
                  // Force to repaint the same image
                  if (v.getImageLayer().getDisplayImage() == null) {
                    v.setActionsInView(ActionW.PROGRESSION.cmd(), param);
                    // Set image to null for getting correct W/L values
                    v.getImageLayer().setImage(null, null);
                    // Keep the image: without it a stack would jump back to its first image
                    v.setSeries(v.getSeries(), dcm);
                  } else {
                    v.propertyChange(
                        new PropertyChangeEvent(dcm, ActionW.PROGRESSION.cmd(), null, param));
                  }
                }
              }
            }
          } else if (SeriesEvent.Action.PRELOADING.equals(action2)
              && source instanceof DicomSeries dcm) {
            for (ViewCanvas<DicomImageElement> v : getAllCanvasesIncludingPanes()) {
              if (dcm == v.getSeries()) {
                v.getJComponent().repaint(v.getInfoLayer().getPreloadingProgressBound());
              }
            }
          }
        } else if (ObservableEvent.BasicAction.UPDATE.equals(action)
            && SeriesEvent.Action.UPDATE.equals(action2)) {
          if (source instanceof KOSpecialElement) {
            setKOSpecialElement((KOSpecialElement) source, null, false);
          } else if (source instanceof DicomSeries dcm) {
            ViewCanvas<DicomImageElement> view = getSelectedViewCanvas();
            if (view != null && view.getSeries() == dcm) {
              eventManager.updateComponentsListener(view);
            }
          }
        }
      } else if (ObservableEvent.BasicAction.LOADING_STOP.equals(action)) {
        for (ViewCanvas<DicomImageElement> v : getAllCanvasesIncludingPanes()) {
          ViewState.repositionPending(v, true);
        }
      } else if (ObservableEvent.BasicAction.ADD.equals(action)
          && newVal instanceof Series<?> addedSeries) {
        // The special element joins its series right after this event
        SwingUtilities.invokeLater(() -> refreshOverlays(addedSeries));
      } else if (ObservableEvent.BasicAction.REMOVE.equals(action)) {
        if (newVal instanceof MediaSeriesGroup group) {
          removeViews(this, group, event);
          if (group instanceof Series<?> removedSeries) {
            // A fusion whose overlay leaves the explorer loses it, and its volume with it
            FusionController.dropOverlay(getAllCanvasesIncludingPanes(), removedSeries);
            if (hasOverlay(removedSeries)) {
              SwingUtilities.invokeLater(this::refreshOverlays);
            }
          }
        }
      } else if (ObservableEvent.BasicAction.REPLACE.equals(action)) {
        if (newVal instanceof Series series) {
          for (ViewCanvas<DicomImageElement> v : getAllCanvasesIncludingPanes()) {
            MediaSeries<DicomImageElement> s = v.getSeries();
            if (series.equals(s)) {
              /*
               * Set to null to be sure that all parameters from the view are applied again to the Series
               * (for instance it is the same series with more images)
               */
              v.setSeries(null);
              v.setSeries(series, null);
            }
          }
        }
      } else if (ObservableEvent.BasicAction.UPDATE.equals(action)) {

        DicomSpecialElement specialElement = null;

        // When a dicom KO element is loaded an ObservableEvent.BasicAction.Update is sent
        // Either it's a new DicomObject or it's content is updated

        // TODO - a choice should be done about sending either a DicomSpecialElement or a Series
        // object as the
        // new value for this event. A DicomSpecialElement seems to be a better choice since a
        // Series of
        // DicomSpecialElement do not necessarily concerned the series in the Viewer2dContainer

        if (newVal instanceof Series series) {
          specialElement = DicomModel.getFirstSpecialElement(series, DicomSpecialElement.class);
        } else if (newVal instanceof DicomSpecialElement dicomSpecialElement) {
          specialElement = dicomSpecialElement;
        }

        if (specialElement instanceof PRSpecialElement prSpecialElement) {
          for (ViewCanvas<DicomImageElement> view : getAllCanvasesIncludingPanes()) {
            if (view instanceof View2d view2d
                && PresentationStateReader.isImageApplicable(prSpecialElement, view.getImage())) {
              view2d.updatePR();
            }
          }
        } else if (specialElement instanceof SpecialElementRegion region) {
          ViewCanvas<DicomImageElement> pane = getSelectedViewCanvas();
          for (ViewCanvas<DicomImageElement> view : getAllCanvasesIncludingPanes()) {
            if (view instanceof View2d view2d) {
              // Also refresh views with a pending build: when it ends without producing a volume
              // the region may no longer match the image, and the loading message would stay.
              if (view2d.hasPendingSegLoading()
                  || region.containsSopInstanceUIDReference(view.getImage())) {
                view2d.requestSegmentationUpdate();
              }
              if (view2d == pane) {
                UI.updateDynamicTools(view2d.getSeries());
                if (!UI.dynamicTools.isEmpty()) {
                  eventManager.fireSeriesViewerListeners(
                      new SeriesViewerEvent(this, view2d.getSeries(), null, EVENT.SELECT_VIEW));
                }
              }
            }
          }
        } else if (specialElement instanceof KOSpecialElement koSpecialElement) {
          // Update if necessary all the views with the KOSpecialElement
          setKOSpecialElement(koSpecialElement, null, false);
        } else if (specialElement instanceof SpecialElementOverlay) {
          refreshOverlays();
        }
      } else if (ObservableEvent.BasicAction.SELECT.equals(action)
          && newVal instanceof KOSpecialElement koSpecialElement) {
        // Match using UID of the plugin window and the source event
        if (this.viewId().equals(evt.getSource())) {
          setKOSpecialElement(koSpecialElement, true, true);
        }
      } else if (ObservableEvent.BasicAction.SELECT.equals(action)
          && newVal instanceof PRSpecialElement pr) {
        // A report asked to show an image with the presentation state it references
        if (this.viewId().equals(evt.getSource())) {
          applyPresentationState(pr);
        }
      } else if (ObservableEvent.BasicAction.SELECT.equals(action)
          && newVal instanceof SegRegion<?> region) {
        // A report asked to show a segment of a segmentation object
        if (this.viewId().equals(evt.getSource())) {
          showSegment(region);
        }
      }
    }
  }

  public static void removeViews(
      ImageViewerPlugin<?> viewerPlugin, MediaSeriesGroup group, ObservableEvent event) {
    // Patient Group
    if (TagD.getUID(Level.PATIENT).equals(group.getTagID())) {
      if (group.equals(viewerPlugin.getGroupID())) {
        // Close the content of the plug-in
        viewerPlugin.close();
        viewerPlugin.handleFocusAfterClosing();
      }
    }
    // Study Group
    else if (TagD.getUID(Level.STUDY).equals(group.getTagID())) {
      if (event.getSource() instanceof DicomModel model) {
        for (ViewCanvas<?> v : viewerPlugin.getImagePanels()) {
          if (group.equals(model.getParent(v.getSeries(), DicomModel.study))) {
            v.setSeries(null);
            if (viewerPlugin.closeIfNoContent()) {
              return;
            }
          }
        }
      }
    }
    // Series Group
    else if (TagD.getUID(Level.SERIES).equals(group.getTagID())) {
      for (ViewCanvas<?> v : viewerPlugin.getImagePanels()) {
        if (group.equals(v.getSeries())) {
          v.setSeries(null);
          if (viewerPlugin.closeIfNoContent()) {
            return;
          }
        }
      }
    }
  }

  private void setKOSpecialElement(
      KOSpecialElement updatedKOSelection, Boolean enableFilter, boolean forceUpdate) {

    var selectedView = getSelectedViewCanvas();

    if (updatedKOSelection != null && selectedView instanceof View2d) {
      // The tiles of a viewport share the KO selection and its filter: each tiled viewport is
      // updated as a whole, whether it holds the selected view or not
      Set<ViewCanvas<DicomImageElement>> tiles = Collections.newSetFromMap(new IdentityHashMap<>());
      for (ViewportPane<DicomImageElement> pane : getViewportPanes()) {
        if (!pane.isTiled()) {
          continue;
        }
        tiles.addAll(pane.getAllViewCanvases());
        if (forceUpdate) {
          KOManager.updateKOFilter(pane, updatedKOSelection, enableFilter);
        } else if (updatedKOSelection
            == pane.getSelectedCanvas().getActionValue(ActionW.KO_SELECTION.cmd())) {
          KOManager.updateKOFilter(pane, null, enableFilter);
        } else {
          for (ViewCanvas<DicomImageElement> tile : pane.getAllViewCanvases()) {
            if (tile instanceof View2d view2d) {
              view2d.updateKOButtonVisibleState();
            }
          }
        }
      }

      /*
       * Set the selected view at the end of the list to trigger the synchronization of the SCROLL_SERIES
       * action at the end of the process
       */
      List<ViewCanvas<DicomImageElement>> viewList = getImagePanels(true);

      for (ViewCanvas<DicomImageElement> view : viewList) {

        if (tiles.contains(view)
            || !(view.getSeries() instanceof DicomSeries dicomSeries)
            || !(view instanceof View2d)) {
          continue;
        }
        updateKoView(updatedKOSelection, enableFilter, forceUpdate, view);

        String seriesInstanceUID =
            TagD.getTagValue(dicomSeries, Tag.SeriesInstanceUID, String.class);

        if (!updatedKOSelection.containsSeriesInstanceUIDReference(seriesInstanceUID)) {
          continue;
        }

        ((View2d) view).updateKOButtonVisibleState();
      }

      EventManager.getInstance().updateKeyObjectComponentsListener(selectedView);
    }
  }

  private static void updateKoView(
      KOSpecialElement updatedKOSelection,
      Boolean enableFilter,
      boolean forceUpdate,
      ViewCanvas<DicomImageElement> view) {
    if (forceUpdate || updatedKOSelection == view.getActionValue(ActionW.KO_SELECTION.cmd())) {
      KOManager.updateKOFilter(view, forceUpdate ? updatedKOSelection : null, enableFilter);
    }
  }

  @Override
  public int getViewTypeNumber(MigLayoutModel layout, Class<?> defaultClass) {
    return View2dFactory.getViewTypeNumber(layout, defaultClass);
  }

  @Override
  public boolean isViewType(Class<?> defaultClass, String type) {
    if (defaultClass != null) {
      try {
        Class<?> clazz = Class.forName(type);
        return defaultClass.isAssignableFrom(clazz);
      } catch (Exception e) {
        LOGGER.error("Checking view", e);
      }
    }
    return false;
  }

  @Override
  public DefaultView2d<DicomImageElement> createDefaultView(String classType) {
    return new View2d(eventManager);
  }

  @Override
  public JComponent createComponent(String clazz) {
    if (isViewType(DefaultView2d.class, clazz)) {
      return createDefaultView(clazz);
    }

    try {
      // FIXME use classloader.loadClass or injection
      return buildInstance(Class.forName(clazz));
    } catch (Exception e) {
      LOGGER.error("Cannot create {}", clazz, e);
    }
    return null;
  }

  @Override
  public SeriesViewerUI getSeriesViewerUI() {
    return UI;
  }

  @Override
  public Class<?> getSeriesViewerClass() {
    return VIEWPORT_CLASS;
  }

  @Override
  public MigLayoutModel getDefaultLayoutModel() {
    return VIEWS_1x1;
  }

  @Override
  public List<Action> getExportActions() {
    var selected = getSelectedViewCanvas();
    return selected == null ? null : selected.getExportActions();
  }

  @Override
  public List<Action> getPrintActions() {
    ArrayList<Action> actions = new ArrayList<>(2);
    final String title = Messages.getString("View2dContainer.print_layout");
    DefaultAction printStd =
        new DefaultAction(
            title,
            ResourceUtil.getIcon(ActionIcon.PRINT),
            event -> {
              ColorLayerUI layer = ColorLayerUI.createTransparentLayerUI(View2dContainer.this);
              PrintDialog<DicomImageElement> dialog =
                  new PrintDialog<>(
                      SwingUtilities.getWindowAncestor(View2dContainer.this), title, eventManager);
              ColorLayerUI.showCenterScreen(dialog, layer);
            });
    printStd.putValue(
        Action.ACCELERATOR_KEY,
        ShortcutManager.getInstance().getKeyStroke(ShortcutManager.ID_VIEWER_PRINT));
    actions.add(printStd);

    final String title2 = Messages.getString("View2dContainer.dcm_print");
    DefaultAction printStd2 =
        new DefaultAction(
            title2,
            null,
            event -> {
              ColorLayerUI layer = ColorLayerUI.createTransparentLayerUI(View2dContainer.this);
              PrintDialog<DicomImageElement> dialog =
                  new PrintDialog<>(
                      SwingUtilities.getWindowAncestor(View2dContainer.this),
                      title2,
                      eventManager,
                      DicomPrintDestination.ID_PREFIX);
              ColorLayerUI.showCenterScreen(dialog, layer);
            });
    actions.add(printStd2);
    return actions;
  }

  @Override
  public List<MigLayoutModel> getLayoutList() {
    return getLayoutList(this, DEFAULT_LAYOUT_LIST);
  }

  @Override
  protected boolean offersAnyGrid() {
    return true;
  }

  private void applyPresentationState(PRSpecialElement pr) {
    ViewCanvas<DicomImageElement> view = getSelectedViewCanvas();
    if (view instanceof View2d view2d
        && PresentationStateReader.isImageApplicable(pr, view2d.getImage())) {
      view2d.setPresentationState(pr, false);
    }
  }

  private void showSegment(SegRegion<?> region) {
    ViewCanvas<DicomImageElement> view = getSelectedViewCanvas();
    MediaSeries<DicomImageElement> series = view == null ? null : view.getSeries();
    if (series != null) {
      // The segmentation tool is a dynamic tool: create it for the series just opened
      UI.updateDynamicTools(series);
    }
    SegRegionTool segTool = findSegRegionTool(ViewContexts.of(this, series));
    if (segTool == null) {
      LOGGER.warn("No segmentation tool to show the segment {}", region.getLabel());
      return;
    }
    if (segTool instanceof SegmentationTool tool) {
      // The tree is otherwise filled only on the next view selection event
      tool.initTreeValues(view);
    }
    segTool.updateVisibleNode();
    segTool.show(region);
  }

  /**
   * Finds the tool that can locate a segment. The 2D segmentation tool is contributed by a dynamic
   * tool factory ({@link ToolContribution}), so it is not in the static tools of the viewer.
   */
  static SegRegionTool findSegRegionTool(ViewContext context) {
    SegRegionTool found = null;
    for (InsertableFactory factory : UI.dynamicTools) {
      if (factory instanceof ToolContribution contribution
          && contribution.appliesTo(context)
          && contribution.isRelevant(context)
          && contribution.tool(context) instanceof SegRegionTool segTool) {
        if (segTool instanceof SegmentationTool) {
          return segTool;
        }
        if (found == null) {
          found = segTool;
        }
      }
    }
    if (found == null) {
      for (DockableTool tool : UI.tools) {
        if (tool instanceof SegRegionTool segTool) {
          return segTool;
        }
      }
    }
    return found;
  }

  private static boolean hasOverlay(Series<?> series) {
    return DicomModel.getFirstSpecialElement(series, SpecialElementOverlay.class) != null;
  }

  private void refreshOverlays(Series<?> series) {
    if (hasOverlay(series)) {
      refreshOverlays();
    }
  }

  /** Rebuilds the SR overlays of every view of this container. */
  private void refreshOverlays() {
    for (ViewCanvas<DicomImageElement> view : getAllCanvasesIncludingPanes()) {
      if (view instanceof View2d view2d) {
        view2d.updateOverlays();
      }
    }
  }

  /**
   * The tool lives in the list shared by every container of this type, for as long as the
   * application: built here, without an enclosing container, it does not keep the first container
   * opened (its views, its series) after it is closed.
   */
  private static MiniTool miniTool(ImageViewerEventManager<?> manager) {
    return new MiniTool(MiniTool.BUTTON_NAME) {

      @Override
      public SliderChangeListener[] getActions() {
        ArrayList<SliderChangeListener> listeners = new ArrayList<>(3);
        manager.getAction(ActionW.SCROLL_SERIES).ifPresent(listeners::add);
        manager.getAction(ActionW.ZOOM).ifPresent(listeners::add);
        manager.getAction(ActionW.ROTATION).ifPresent(listeners::add);
        return listeners.toArray(new SliderChangeListener[0]);
      }
    };
  }
}
