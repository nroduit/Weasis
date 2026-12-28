/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.items;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.SeriesImporter;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.media.data.TagW.TagType;
import org.weasis.core.ui.docking.ws.WorkspaceManager;
import org.weasis.core.ui.docking.ws.WorkspaceView;
import org.weasis.core.ui.editor.SeriesViewerFactory;
import org.weasis.core.ui.editor.ViewerOpenOptions;
import org.weasis.core.ui.editor.ViewerPlacement;
import org.weasis.core.ui.editor.ViewerPluginBuilder;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.KOSpecialElement;
import org.weasis.dicom.codec.ObjectDescriptor;
import org.weasis.dicom.codec.PRSpecialElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.VolumetricPrSpecialElement;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.VolumetricPrTarget;
import org.weasis.dicom.explorer.main.ThumbnailMouseAndKeyAdapter;

/**
 * The actions of the explorer items as headless services: what a button of the study content panel,
 * a row of the list or a {@code dicom:} verb runs. Opening an object means opening what it refers
 * to: the key images of a key object selection, the referenced series with a presentation state
 * applied, the referenced series of a segmentation or an RT object (their tools follow the series).
 */
public final class ItemActions {

  /**
   * Set on a series before it is opened: the presentation state the next 2D view of the series
   * applies instead of its default choice, then cleared by that view.
   */
  public static final TagW REQUESTED_PR =
      new TagW("RequestedPresentationState", TagType.OBJECT); // NON-NLS

  /** The type id of the viewer of the planar MPR presentation states. */
  private static final String MPR_VIEWER = "mpr"; // NON-NLS

  private ItemActions() {}

  /** The referenced series of an object that are loaded, in the order the object names them. */
  public static List<DicomSeries> referencedLoadedSeries(ObjectItem item, DicomModel model) {
    List<DicomSeries> loaded = new ArrayList<>();
    for (String uid : item.descriptor().referencedSeriesUIDs()) {
      if (model.getSeriesNode(uid) instanceof DicomSeries series) {
        loaded.add(series);
      }
    }
    return loaded;
  }

  /**
   * Opens what the object refers to.
   *
   * @return the referenced series the viewer shows, null when none of them is loaded
   */
  public static DicomSeries open(ObjectItem item, DicomModel model) {
    Objects.requireNonNull(item);
    Objects.requireNonNull(model);
    List<DicomSeries> loaded = referencedLoadedSeries(item, model);
    DicomSeries first = loaded.isEmpty() ? null : loaded.getFirst();
    if (item.element() instanceof KOSpecialElement ko) {
      MediaSeriesGroup patient = model.getParent(item.study(), DicomModel.patient);
      if (patient != null) {
        // the parts of a split series that hold the selected images, the first one shown
        List<DicomSeries> shown = model.openRelatedSeries(ko, patient);
        return shown.isEmpty() ? first : shown.getFirst();
      }
    }
    if (first == null) {
      return null;
    }
    if (item.element() instanceof VolumetricPrSpecialElement view) {
      return openVolumetric(view, first, model);
    }
    if (item.element() instanceof PRSpecialElement pr) {
      first.setTag(REQUESTED_PR, pr);
    } else {
      // the tool of the object (RT, segmentation) shows itself with it
      first.setTag(ObjectDescriptor.REQUESTED_OBJECT, item.element());
    }
    ThumbnailMouseAndKeyAdapter.openSeriesInDefaultPlugin(first, model);
    return first;
  }

  /** Whether a viewer can show the object: none shows the volume renderings yet. */
  public static boolean isShowable(ObjectItem item) {
    return !(item.element() instanceof VolumetricPrSpecialElement view) || view.isPlanarMpr();
  }

  /**
   * Goes to the view in the MPR that already shows its volume, else opens one, which takes the
   * request once its volume is built.
   */
  private static DicomSeries openVolumetric(
      VolumetricPrSpecialElement view, DicomSeries referenced, DicomModel model) {
    if (!view.isPlanarMpr()) {
      throw new UnsupportedOperationException(
          "No viewer shows the volume rendering presentation states yet");
    }
    DicomSeries series = partOf(view, referenced, model);
    Optional<WorkspaceView> open = volumeViewOf(series);
    if (open.isPresent() && open.get() instanceof VolumetricPrTarget target) {
      GuiUtils.getUICore().getWorkspaceManager().select(open.get());
      target.showVolumetricPr(view);
      return series;
    }
    SeriesViewerFactory factory =
        GuiUtils.getUICore().getSeriesViewerFactories().stream()
            .filter(f -> MPR_VIEWER.equals(f.getViewerTypeId()))
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("The MPR viewer is not available"));
    series.setTag(ObjectDescriptor.REQUESTED_OBJECT, view);
    ViewerOpenOptions options =
        ViewerOpenOptions.builder().placement(ViewerPlacement.newTab()).build();
    new ViewerPluginBuilder(factory, List.of(series), model, options).open();
    return series;
  }

  /** The open view that shows the volume of a series and takes its presentation states. */
  public static Optional<WorkspaceView> volumeViewOf(DicomSeries series) {
    WorkspaceManager manager = GuiUtils.getUICore().getWorkspaceManager();
    return manager == null
        ? Optional.empty()
        : manager.getViews().stream()
            .filter(v -> v instanceof VolumetricPrTarget t && t.showsVolumeOf(series))
            .findFirst();
  }

  /** The part of a split series that holds most of the images of the volume. */
  private static DicomSeries partOf(
      VolumetricPrSpecialElement view, DicomSeries first, DicomModel model) {
    Object uid = TagD.getTagValue(first, Tag.SeriesInstanceUID);
    MediaSeriesGroup study = model.getParent(first, DicomModel.study);
    if (study == null || uid == null) {
      return first;
    }
    Set<String> wanted = view.getReferencedImages();
    DicomSeries best = first;
    long most = -1;
    for (MediaSeriesGroup node : model.getChildren(study)) {
      if (node instanceof DicomSeries part
          && uid.equals(TagD.getTagValue(part, Tag.SeriesInstanceUID))) {
        long count =
            part.copyOfMedias(null, null).stream()
                .filter(m -> wanted.contains(TagD.getTagValue(m, Tag.SOPInstanceUID, String.class)))
                .count();
        if (count > most) {
          most = count;
          best = part;
        }
      }
    }
    return best;
  }

  /** Starts the download of the series whose transfer is attached but not running. */
  public static int download(Collection<SeriesItem> items) {
    int started = 0;
    for (SeriesItem item : items) {
      if (item.downloadState().isWaiting()
          && item.series().getSeriesLoader() instanceof SeriesImporter loader) {
        loader.resume();
        started++;
      }
    }
    return started;
  }

  /** Starts every pending download of a study. */
  public static int downloadAll(StudyContents contents) {
    return download(contents.notDownloaded());
  }

  /** Stops the download of a series; false when nothing was running. */
  public static boolean stop(SeriesItem item) {
    return item.downloadState() == DownloadState.DOWNLOADING
        && item.series().getSeriesLoader() instanceof SeriesImporter loader
        && loader.stop();
  }
}
