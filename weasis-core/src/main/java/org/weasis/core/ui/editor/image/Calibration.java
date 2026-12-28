/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image;

import java.awt.geom.Point2D;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.weasis.core.Messages;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.image.util.Unit;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.media.data.TagW.TagType;
import org.weasis.core.ui.model.graphic.imp.line.LineGraphic;

/**
 * The manual calibration of an image, or of its series, from a line of known length: what the
 * calibration dialog applies, as one service the {@code measure:calibrate} verb calls too.
 */
public final class Calibration {
  /** What the file said before a person changed it. */
  public static final String MODIFIED_BY_USER = "Modified by user"; // NON-NLS

  /** Calibration description of a pixel spacing that comes from a presentation state. */
  public static final String FROM_STATE = "From DICOM PR"; // NON-NLS

  /** Where the size of the pixels of an image comes from. */
  public enum Source {
    /** No calibration: the measurements are in pixels. */
    PIXELS("Calibration.source.pixels"), // NON-NLS
    /** The pixel spacing of the image file. */
    FILE("Calibration.source.file"), // NON-NLS
    /** The pixel spacing of the presentation state applied to the view. */
    STATE("Calibration.source.state"), // NON-NLS
    /** The calibration made by the user from a line of known length; it is not saved. */
    USER("Calibration.source.user"); // NON-NLS

    private final String key;

    Source(String key) {
      this.key = key;
    }

    @Override
    public String toString() {
      return Messages.getString(key);
    }
  }

  /** The calibration the user made on an image, kept while another source is in use. */
  public record UserValue(double pixelSize, Unit unit) {}

  /** Tag of an image: its {@link UserValue}. */
  public static final TagW USER_VALUE = new TagW("UserCalibration", TagType.OBJECT);

  /**
   * Tag of an image: the {@link Source} the user chose for it. A presentation state does not set
   * its calibration again over a choice of another source.
   */
  public static final TagW CHOICE = new TagW("CalibrationChoice", TagType.OBJECT);

  /** The source of the calibration an image has now. */
  public static Source current(ImageElement image) {
    if (image == null || image.getPixelSpacingUnit() == null) {
      return Source.PIXELS;
    }
    if (image.isPixelSizeModifiedByUser()) {
      return Source.USER;
    }
    if (FROM_STATE.equals(image.getPixelSizeCalibrationDescription())) {
      return Source.STATE;
    }
    return Unit.PIXEL.equals(image.getPixelSpacingUnit()) ? Source.PIXELS : Source.FILE;
  }

  /**
   * The sources the image shown by the view can take its calibration from, the current included.
   */
  public static List<Source> sources(ViewCanvas<?> view) {
    ImageElement image = view == null ? null : view.getImage();
    if (image == null) {
      return List.of();
    }
    Set<Source> sources = EnumSet.of(Source.PIXELS, current(image));
    if (image.hasOwnPixelSpacing()) {
      sources.add(Source.FILE);
    }
    if (view.hasStateCalibration(image)) {
      sources.add(Source.STATE);
    }
    if (image.getTagValue(USER_VALUE) instanceof UserValue) {
      sources.add(Source.USER);
    }
    return List.copyOf(sources);
  }

  /**
   * Whether a presentation state may set its calibration on an image: not over the calibration of
   * the user, nor over another source the user chose.
   */
  public static boolean acceptsStateCalibration(ImageElement image) {
    Object choice = image.getTagValue(CHOICE);
    return choice == null ? !image.isPixelSizeModifiedByUser() : choice == Source.STATE;
  }

  /**
   * Takes the calibration of the image shown by the view from another source, and the one of the
   * other images of its series with {@code series}. The calibration of the user stays available.
   *
   * @return false when the source is not one of {@link #sources}
   */
  public static boolean select(ViewCanvas<?> view, Source source, boolean series) {
    ImageElement image = view == null ? null : view.getImage();
    if (image == null || source == null || !sources(view).contains(source)) {
      return false;
    }
    if (series) {
      MediaSeries<?> medias = view.getSeries();
      if (medias != null) {
        synchronized (medias) {
          for (Object media : medias.getMedias(null, null)) {
            if (media instanceof ImageElement img && media != image) {
              select(view, img, source);
            }
          }
        }
      }
    }
    select(view, image, source);
    refresh(view, image.getPixelSpacingUnit());
    return true;
  }

  private static void select(ViewCanvas<?> view, ImageElement image, Source source) {
    image.setTag(CHOICE, source);
    switch (source) {
      case PIXELS -> image.setPixelUnits();
      case FILE -> image.initPixelConfiguration();
      case STATE -> {
        image.initPixelConfiguration();
        // the state of the view is read for the image it shows; another image gets it when shown
        if (image == view.getImage()) {
          view.applyStateCalibration(image);
        }
      }
      case USER -> {
        if (image.getTagValue(USER_VALUE) instanceof UserValue(double size, Unit unit)) {
          calibrate(image, size, unit);
        } else {
          // this image was not calibrated by the user: it keeps what it has
          image.setTag(CHOICE, null);
        }
      }
    }
  }

  /**
   * Gives an image the calibration of its file back, then the source the user chose when it is the
   * pixels or the user's own calibration: what a view does when it stops applying a state.
   */
  public static void resetToChoice(ImageElement image) {
    Object choice = image.getTagValue(CHOICE);
    image.initPixelConfiguration();
    if (choice == Source.PIXELS) {
      image.setPixelUnits();
    } else if (choice == Source.USER
        && image.getTagValue(USER_VALUE) instanceof UserValue(double size, Unit unit)) {
      calibrate(image, size, unit);
    }
  }

  private Calibration() {}

  /** The pixel size that gives {@code line} the real length {@code length}; 1 pixel at least. */
  public static double ratio(LineGraphic line, double length) {
    Point2D a = line.getStartPoint();
    Point2D b = line.getEndPoint();
    double pixels = a == null || b == null ? 1.0 : a.distance(b);
    return length / Math.max(pixels, 1.0);
  }

  /**
   * Calibrates the image shown by {@code view}, and every other image of its series with {@code
   * series}, to {@code ratio} units of {@code unit} per pixel; the view's unit and labels follow.
   *
   * @return false when the view shows no image
   */
  public static boolean apply(ViewCanvas<?> view, double ratio, Unit unit, boolean series) {
    ImageElement image = view.getImage();
    if (image == null || unit == null || Unit.PIXEL.equals(unit) || !(ratio > 0)) {
      return false;
    }
    if (series) {
      MediaSeries<?> medias = view.getSeries();
      if (Objects.nonNull(medias)) {
        synchronized (medias) {
          for (Object media : medias.getMedias(null, null)) {
            if (media instanceof ImageElement img && media != image) {
              calibrate(img, ratio, unit);
            }
          }
        }
      }
    }
    calibrate(image, ratio, unit);
    refresh(view, unit);
    return true;
  }

  private static void calibrate(ImageElement image, double ratio, Unit unit) {
    image.setPixelSpacingUnit(unit);
    image.setPixelSize(ratio);
    image.setPixelSizeCalibrationDescription(MODIFIED_BY_USER);
    image.setPixelSizeModifiedByUser(true);
    image.setTag(USER_VALUE, new UserValue(ratio, unit));
    image.setTag(CHOICE, Source.USER);
  }

  /** Drops the user's calibration of the image, and of its series with {@code series}. */
  public static boolean remove(ViewCanvas<?> view, boolean series) {
    ImageElement image = view.getImage();
    if (image == null) {
      return false;
    }
    if (series) {
      MediaSeries<?> medias = view.getSeries();
      if (medias != null) {
        synchronized (medias) {
          for (Object media : medias.getMedias(null, null)) {
            if (media instanceof ImageElement img && media != image) {
              img.setTag(CHOICE, null);
              view.restoreCalibration(img);
            }
          }
        }
      }
    }
    image.setTag(CHOICE, null);
    view.restoreCalibration(image);
    refresh(view, image.getPixelSpacingUnit());
    return true;
  }

  private static void refresh(ViewCanvas<?> view, Unit unit) {
    ImageViewerEventManager<?> manager = view.getEventManager();
    if (manager != null && manager.getSelectedViewPane() == view) {
      manager.getAction(ActionW.SPATIAL_UNIT).ifPresent(c -> c.setSelectedItem(unit));
    }
    view.getGraphicManager().updateLabels(Boolean.TRUE, view);
  }
}
