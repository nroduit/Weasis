/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.exp;

import java.awt.Paint;
import java.awt.geom.Point2D;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.media.data.TagW.TagType;
import org.weasis.core.ui.model.FrameGraphics;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.graphic.GraphicLabel;
import org.weasis.core.ui.model.graphic.imp.AnnotationGraphic;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.DicomSpecialElement;
import org.weasis.dicom.codec.KOSpecialElement;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.items.ObjectItem;

/**
 * What is <i>new</i>: the objects made in the session and not stored on an archive yet. An object
 * built in memory (a key object, a capture added to the study) is new until a send stores it, and
 * again when it is modified; the graphics of an image are new while they differ from what the last
 * send stored for that image; the presentation state is written for the series, so a series with
 * one such image is sent again with all its graphics. A local export stores nothing on an archive
 * and changes nothing here.
 */
public final class NewObjects {

  /** The {@link #signature} of the graphics of an image when a send last stored them. */
  static final TagW StoredGraphics = new TagW("StoredGraphics", TagType.OBJECT);

  private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<>();

  private NewObjects() {}

  /** Whether a series holds objects built in memory that no send has stored. */
  public static boolean isNew(MediaSeries<?> series) {
    if (series == null || series.getTagValue(CheckTreeModel.SourceSeriesForPR) != null) {
      return false;
    }
    return Boolean.TRUE.equals(series.getTagValue(TagW.ObjectToSave)) && !isEmptyKeyObject(series);
  }

  // A key object without any image is the selection the user has not started: nothing to store
  private static boolean isEmptyKeyObject(MediaSeries<?> series) {
    if (!(series instanceof DicomSeries dicomSeries) || series.size(null) > 0) {
      return false;
    }
    List<DicomSpecialElement> elements = dicomSeries.getAllDicomSpecialElement();
    return elements != null
        && !elements.isEmpty()
        && elements.stream().allMatch(e -> e instanceof KOSpecialElement ko && ko.isEmpty());
  }

  /**
   * Whether a series of graphics of the export tree has something no send has stored: the graphics
   * of its source series are new or were changed since.
   */
  public static boolean isGraphicsToSend(MediaSeries<?> graphicsSeries) {
    return graphicsSeries != null
        && graphicsSeries.getTagValue(TagW.ObjectToSave) != null
        && graphicsSeries.getTagValue(CheckTreeModel.SourceSeriesForPR) instanceof MediaSeries<?> s
        && hasNewGraphics(s);
  }

  /** Whether the graphics of an image differ from what the last send stored for it. */
  public static boolean hasNewGraphics(MediaElement image) {
    return image != null
        && hasGraphics(image)
        && !Objects.equals(signature(image), image.getTagValue(StoredGraphics));
  }

  /**
   * Whether the graphics of a series differ from what the last send stored: the presentation state
   * of the series is written for all its images, so one image with new graphics is enough, as is
   * one image whose stored graphics were all removed while other images keep some.
   */
  public static boolean hasNewGraphics(MediaSeries<?> series) {
    if (series == null) {
      return false;
    }
    boolean changed = false;
    boolean any = false;
    synchronized (series) { // NOSONAR the series is the lock of its own list
      for (Object media : series.getMedias(null, null)) {
        if (media instanceof MediaElement image) {
          boolean graphics = hasGraphics(image);
          any |= graphics;
          changed |= graphics ? hasNewGraphics(image) : image.getTagValue(StoredGraphics) != null;
        }
      }
    }
    return any && changed;
  }

  private static boolean hasGraphics(MediaElement image) {
    return !FrameGraphics.modelsOf(image).isEmpty();
  }

  /**
   * A send stored the presentation state of a series: the images that lost all their graphics since
   * the send before are no longer in it.
   */
  static void forgetRemovedGraphics(MediaSeries<?> series) {
    if (series == null) {
      return;
    }
    synchronized (series) { // NOSONAR the series is the lock of its own list
      for (Object media : series.getMedias(null, null)) {
        if (media instanceof MediaElement image && !hasGraphics(image)) {
          image.setTag(StoredGraphics, null);
        }
      }
    }
  }

  /**
   * How many objects a send of the new objects of a patient would store: the objects built in
   * memory, and one presentation state for each series whose graphics are new.
   */
  public static int count(DicomModel model, MediaSeriesGroup patient) {
    if (model == null || patient == null) {
      return 0;
    }
    int count = 0;
    for (MediaSeriesGroup study : model.getChildren(patient)) {
      for (MediaSeriesGroup item : model.getChildren(study)) {
        if (item instanceof MediaSeries<?> series) {
          count += isNew(series) ? objectCount(series) : 0;
          count += hasNewGraphics(series) ? 1 : 0;
        }
      }
    }
    return count;
  }

  /**
   * How many rows the tree of the new objects of a patient has: the objects built in memory, and
   * each image with graphics of a series whose graphics are new. It changes when the tree must.
   */
  static int parts(DicomModel model, MediaSeriesGroup patient) {
    if (model == null || patient == null) {
      return 0;
    }
    int count = 0;
    for (MediaSeriesGroup study : model.getChildren(patient)) {
      for (MediaSeriesGroup item : model.getChildren(study)) {
        if (item instanceof MediaSeries<?> series) {
          count += isNew(series) ? objectCount(series) : 0;
          if (hasNewGraphics(series)) {
            synchronized (series) { // NOSONAR the series is the lock of its own list
              for (Object media : series.getMedias(null, null)) {
                count += media instanceof MediaElement image && hasGraphics(image) ? 1 : 0;
              }
            }
          }
        }
      }
    }
    return count;
  }

  static int objectCount(MediaSeries<?> series) {
    List<DicomSpecialElement> special =
        series instanceof DicomSeries dicomSeries ? dicomSeries.getAllDicomSpecialElement() : null;
    return series.size(null) + (special == null ? 0 : special.size());
  }

  /** What the graphics of an image say once written, on all its frames for a video. */
  public static long signature(MediaElement image) {
    List<GraphicModel> models = FrameGraphics.modelsOf(image);
    if (models.size() == 1) {
      return signature(models.getFirst());
    }
    // A video has the graphics of each of its frames
    long hash = 17;
    for (GraphicModel model : models) {
      hash = 31 * hash + FrameGraphics.frameOf(model);
      hash = 31 * hash + signature(model);
    }
    return hash;
  }

  /**
   * What the graphics of a model say once written: their shapes, styles and texts. A selection or a
   * measured value, which follows the unit shown, changes nothing to it.
   */
  public static long signature(GraphicModel model) {
    long hash = 17;
    for (Graphic graphic : model.getModels()) {
      if (graphic.getLayer() == null
          || !Boolean.TRUE.equals(graphic.getLayer().getSerializable())
          || graphic.getPts().isEmpty()) {
        continue;
      }
      hash = 31 * hash + graphic.getClass().getName().hashCode();
      for (Point2D point : graphic.getPts()) {
        hash = 31 * hash + (point == null ? 0 : point.hashCode());
      }
      Paint paint = graphic.getColorPaint();
      hash = 31 * hash + Objects.hash(paint, graphic.getLineThickness(), graphic.getFillOpacity());
      hash = 31 * hash + Objects.hash(graphic.getLabelVisible(), graphic.getFilled());
      GraphicLabel label = graphic.getGraphicLabel();
      if (label != null) {
        hash = 31 * hash + Objects.hash(label.getOffsetX(), label.getOffsetY());
        if (graphic instanceof AnnotationGraphic) {
          hash = 31 * hash + Arrays.hashCode(label.getLabels());
        }
      }
    }
    return hash;
  }

  /** Records that a send stored the objects of a series built in memory. */
  static void markStored(MediaSeries<?> series) {
    series.setTag(TagW.ObjectToSave, Boolean.FALSE);
    synchronized (series) { // NOSONAR the series is the lock of its own list
      for (Object media : series.getMedias(null, null)) {
        if (media instanceof MediaElement element) {
          element.setTag(TagW.ObjectToSave, Boolean.FALSE);
        }
      }
    }
  }

  /** Records that a send stored the graphics of an image, as they were when written. */
  static void markGraphicsStored(MediaElement image, long signature) {
    image.setTag(StoredGraphics, signature);
  }

  /** An object built in memory was modified after a send stored it: it is new again. */
  public static void modified(MediaSeries<?> series) {
    if (series != null && Boolean.FALSE.equals(series.getTagValue(TagW.ObjectToSave))) {
      series.setTag(TagW.ObjectToSave, Boolean.TRUE);
      fireChanged();
    }
  }

  /** A key object or another object built in memory was modified: its series is new again. */
  public static void modified(DicomModel model, DicomSpecialElement element) {
    if (model == null || element == null || !element.getMediaReader().isEditableDicom()) {
      return;
    }
    for (MediaSeriesGroup patient : model.getChildren(MediaSeriesGroupNode.rootNode)) {
      for (MediaSeriesGroup study : model.getChildren(patient)) {
        for (MediaSeriesGroup item : model.getChildren(study)) {
          if (item instanceof DicomSeries series
              && series.getAllDicomSpecialElement() != null
              && series.getAllDicomSpecialElement().contains(element)) {
            modified(series);
            return;
          }
        }
      }
    }
  }

  /** The series built in memory that holds the object of an explorer item, when it is new. */
  public static Optional<DicomSeries> newSeriesOf(DicomModel model, ObjectItem item) {
    if (model == null
        || item == null
        || !(model.getSeriesNode(item.seriesUID()) instanceof DicomSeries series)
        || !isNew(series)) {
      return Optional.empty();
    }
    List<DicomSpecialElement> elements = series.getAllDicomSpecialElement();
    return elements != null && elements.contains(item.element())
        ? Optional.of(series)
        : Optional.empty();
  }

  /** Whether the object of an explorer item was made here and no archive has it yet. */
  public static boolean isNew(DicomModel model, ObjectItem item) {
    return newSeriesOf(model, item).isPresent();
  }

  /** Told on the event thread when the set of new objects may have changed. */
  public static void addListener(Runnable listener) {
    LISTENERS.add(Objects.requireNonNull(listener));
  }

  public static void removeListener(Runnable listener) {
    LISTENERS.remove(listener);
  }

  /** Tells the listeners; called from any thread. */
  public static void fireChanged() {
    GuiExecutor.execute(() -> LISTENERS.forEach(Runnable::run));
  }
}
