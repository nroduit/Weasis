/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.tag;

import com.formdev.flatlaf.FlatClientProperties;
import java.awt.BorderLayout;
import java.beans.PropertyChangeListener;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import net.miginfocom.swing.MigLayout;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.ui.docking.PluginTool;
import org.weasis.core.ui.docking.SidePanel;
import org.weasis.core.ui.docking.ToolVisibility;
import org.weasis.core.ui.editor.SeriesViewer;
import org.weasis.core.ui.editor.SeriesViewerEvent;
import org.weasis.core.ui.editor.SeriesViewerEvent.EVENT;
import org.weasis.core.ui.editor.SeriesViewerListener;
import org.weasis.core.ui.editor.ViewContext;
import org.weasis.core.ui.editor.ViewContexts;
import org.weasis.core.ui.editor.image.ImageViewerEventManager;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.print.SeriesPages;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.compare.SeriesProfiles;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.DicomViewerPlugin;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.compare.ComparisonReports;
import org.weasis.dicom.explorer.tag.ShownObject.Content;
import org.weasis.dicom.explorer.tag.ShownObject.Source;

/**
 * The DICOM information of the selected view, whichever DICOM viewer holds it: one tool for all of
 * them, which follows the image scrolled to, the view and the viewer selected. The user may pin the
 * shown object, or ask for a series of the explorer that no view shows. It opens beside the views,
 * and stays where the user puts it: another side of them, a tab, a window or the tools side.
 */
public final class DicomInformationTool extends PluginTool implements SeriesViewerListener {

  public static final String ID = "dicom-information"; // NON-NLS

  private static DicomInformationTool instance;

  private final transient ShownObject shown = new ShownObject();
  private final JLabel title = GuiUtils.disableHtml(new JLabel());
  private final JLabel note = GuiUtils.disableHtml(new JLabel());
  private final JToggleButton pin = new JToggleButton(ResourceUtil.getIcon(ActionIcon.PIN));
  private final DicomFieldsView fields;
  private final transient Consumer<ViewContext> contextListener =
      context -> GuiExecutor.execute(() -> contextChanged(context));
  private final transient PropertyChangeListener modelListener =
      evt -> {
        if (evt instanceof ObservableEvent event
            && event.getActionCommand() == ObservableEvent.BasicAction.REMOVE
            && event.getNewValue() instanceof MediaSeriesGroup group) {
          GuiExecutor.execute(() -> removed(group));
        }
      };

  private transient DicomViewerPlugin viewer;
  private transient DicomModel model;

  private DicomInformationTool() {
    super(ID, Messages.getString("DicomFieldsView.component"), Type.TOOL_EXT, 50);
    setIcon(ResourceUtil.getIcon(ActionIcon.METADATA));
    setDockableWidth(300);
    setLayout(new BorderLayout());
    this.fields =
        new DicomFieldsView(this::getViewer) {
          @Override
          protected void rendering(MediaSeries<?> series, MediaElement media) {
            updateHeader();
          }
        };
    pin.setToolTipText(Messages.getString("DicomInformationTool.pin"));
    pin.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    pin.addActionListener(
        _ -> {
          shown.setPinned(pin.isSelected());
          refresh();
        });
    note.putClientProperty(FlatClientProperties.STYLE_CLASS, "small"); // NON-NLS
    note.setForeground(GuiUtils.getMenuHintColor());
    JPanel header =
        new JPanel(new MigLayout("ins 4 8 0 4, fillx, hidemode 3, gapy 0", "[grow,fill][]"));
    header.add(title, "wmin 0"); // NON-NLS
    header.add(pin, "spany 2, top, wrap"); // NON-NLS
    header.add(note, "wmin 0"); // NON-NLS
    add(header, BorderLayout.NORTH);
    add(fields, BorderLayout.CENTER);
    updateHeader();
    ViewContexts.addListener(contextListener);
    contextChanged(ViewContexts.current());
  }

  /** The attributes are a long list with long values: more than a slot of the side can show. */
  @Override
  public boolean opensBesideViews() {
    return true;
  }

  static synchronized DicomInformationTool getInstance() {
    if (instance == null) {
      instance = new DicomInformationTool();
    }
    return instance;
  }

  /** Whether the tool has something to do: a DICOM viewer to follow, or a series to show. */
  static boolean isOffered(ViewContext context) {
    return context.viewer() instanceof DicomViewerPlugin
        || (instance != null && instance.shown.source() == Source.EXPLORER);
  }

  // ---- opening

  /** Brings the information of the selected view into sight. */
  public static void open() {
    SidePanel side = offer();
    if (side != null) {
      side.revealByUser(ID);
    }
  }

  /** Shows the first object of a series, opened in a viewer or not, until a view is selected. */
  public static void open(MediaSeries<?> series) {
    MediaElement media = firstObject(series);
    if (media != null) {
      DicomInformationTool tool = getInstance();
      tool.shown.showFromExplorer(series, media);
      tool.refresh();
      open();
    }
  }

  /** The side with the tool on it, null when the site hides the tool. */
  private static SidePanel offer() {
    DicomInformationTool tool = getInstance();
    if (!ToolVisibility.isVisible(tool) && !ToolVisibility.setVisible(tool, true)) {
      return null;
    }
    tool.showDockable();
    return GuiUtils.getUICore().getSidePanel(tool.getRole());
  }

  // ---- following

  private SeriesViewer<?> getViewer() {
    return viewer;
  }

  private void contextChanged(ViewContext context) {
    DicomViewerPlugin selected = context.viewer() instanceof DicomViewerPlugin v ? v : null;
    if (selected != viewer) {
      listenTo(viewer, false);
      viewer = selected;
      listenTo(viewer, true);
      shown.viewSelected();
    }
    if (context.isEmpty()) {
      // nothing is left to go back to: a pinned object would come back with the next study
      if (shown.source() == Source.PINNED) {
        shown.setPinned(false);
      }
    }
    follow();
  }

  private void listenTo(DicomViewerPlugin plugin, boolean listen) {
    ImageViewerEventManager<?> manager = plugin == null ? null : plugin.getEventManager();
    if (manager != null) {
      if (listen) {
        manager.addSeriesViewerListener(this);
      } else {
        manager.removeSeriesViewerListener(this);
      }
    }
  }

  @Override
  public void changingViewContentEvent(SeriesViewerEvent event) {
    EVENT type = event.getEventType();
    if (viewer != null
        && event.getSeriesViewer() == viewer
        && (type == EVENT.SELECT || type == EVENT.SELECT_VIEW || type == EVENT.LAYOUT)) {
      if (type == EVENT.SELECT_VIEW) {
        shown.viewSelected();
      }
      follow();
    }
  }

  /** Reads what the selected view shows; a view without an image stands for its series. */
  private void follow() {
    ViewCanvas<?> view = viewer == null ? null : viewer.getSelectedViewCanvas();
    MediaSeries<?> series = view == null ? null : view.getSeries();
    MediaElement media = view == null ? null : view.getImage();
    if (viewer != null && view == null) {
      List<? extends MediaSeries<?>> open = viewer.getOpenSeries();
      series = open == null || open.isEmpty() ? null : open.getFirst();
    }
    shown.follow(series, media == null ? firstObject(series) : media);
    refresh();
  }

  static MediaElement firstObject(MediaSeries<?> series) {
    List<MediaElement> objects = series == null ? List.of() : SeriesProfiles.objectsOf(series);
    return objects.isEmpty() ? null : objects.getFirst();
  }

  private void removed(MediaSeriesGroup group) {
    shown.remove(series -> isGone(series, group));
    follow();
  }

  /**
   * The group is removed before or after its event is handled: a series without parents is gone.
   */
  private boolean isGone(MediaSeries<?> series, MediaSeriesGroup group) {
    MediaSeriesGroup study = model.getParent(series, DicomModel.study);
    MediaSeriesGroup patient = study == null ? null : model.getParent(series, DicomModel.patient);
    return patient == null || series.equals(group) || study.equals(group) || patient.equals(group);
  }

  private void listenToModel(MediaSeries<?> series) {
    DicomModel current =
        series != null && series.getTagValue(TagW.ExplorerModel) instanceof DicomModel m
            ? m
            : model;
    if (current != model) {
      if (model != null) {
        model.removePropertyChangeListener(modelListener);
      }
      model = current;
      model.addPropertyChangeListener(modelListener);
    }
  }

  // ---- display

  private void refresh() {
    Content content = shown.get();
    listenToModel(content.series());
    fields.showObject(content.series(), content.media());
    updatePin(content);
    if (!isOffered(ViewContexts.current())) {
      closeDockable();
    }
  }

  private void updatePin(Content content) {
    pin.setSelected(content.source() == Source.PINNED);
    pin.setEnabled(!content.isEmpty());
  }

  /** Rendered with the attributes, so that both always speak of the same object. */
  private void updateHeader() {
    Content content = shown.get();
    String text =
        content.isEmpty() ? Messages.getString("DicomInformationTool.nothing") : labelOf(content);
    title.setText(text);
    title.setToolTipText(GuiUtils.plainText(text));
    String origin = content.isEmpty() ? null : noteOf(content);
    note.setText(origin);
    note.setToolTipText(GuiUtils.plainText(origin));
    note.setVisible(origin != null);
  }

  /** A report or a recording is named by its series alone: it is no image to be numbered. */
  private String labelOf(Content content) {
    return content.media() instanceof ImageElement
        ? ComparisonReports.imageLabel(content.series(), content.media(), order(content))
        : ComparisonReports.seriesLabel(content.series());
  }

  /** The images in the order of the view, for the number to be the one written on the image. */
  private List<? extends MediaElement> order(Content content) {
    ViewCanvas<? extends ImageElement> view =
        viewer == null ? null : viewer.getSelectedViewCanvas();
    return view != null && view.getSeries() == content.series() && view.getImage() != null
        ? SeriesPages.frames(view)
        : SeriesProfiles.objectsOf(content.series());
  }

  private static String noteOf(Content content) {
    return switch (content.source()) {
      case PINNED -> Messages.getString("DicomInformationTool.pinned");
      case EXPLORER -> Messages.getString("DicomInformationTool.from_explorer");
      case VIEW ->
          content.media() instanceof ImageElement image
                  && !(image.getMediaReader() instanceof DicomMediaIO)
              ? Messages.getString("DicomInformationTool.computed")
              : null;
    };
  }
}
