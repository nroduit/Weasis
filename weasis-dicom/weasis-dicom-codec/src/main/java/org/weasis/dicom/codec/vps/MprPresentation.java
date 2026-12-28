/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.vps;

import java.util.List;
import java.util.Objects;
import org.weasis.core.api.image.op.ByteLutCollection;
import org.weasis.opencv.op.lut.colormap.ColorMap;
import org.weasis.opencv.op.lut.colormap.ColorMapCompiler;

/**
 * One view of an MPR as a planar MPR volumetric presentation state describes it (PS3.3 A.80), free
 * of both the DICOM sequences and the space of the volume a viewer builds.
 *
 * @param name the name given by the user
 * @param collectionUID shared by the views saved together, null for a view alone
 * @param frameOfReferenceUID the frame of reference of every coordinate
 * @param input the images of the volume
 * @param geometry the plane, the area shown and the slab
 * @param projection how a slab is projected, null for a thin plane
 * @param display the gray levels and the colors
 * @param annotations the drawings
 * @param payload what Weasis adds for itself, never needed to show the view
 */
public record MprPresentation(
    String name,
    String collectionUID,
    String frameOfReferenceUID,
    VolumeInput input,
    MprViewGeometry geometry,
    Projection projection,
    Display display,
    List<VolumetricAnnotation> annotations,
    Payload payload) {

  /** The projection of a slab, the defined terms of Rendering Method (0070,120D). */
  public enum Projection {
    MAXIMUM_IP,
    MINIMUM_IP,
    AVERAGE_IP
  }

  /**
   * The gray levels of the view, and the colors they are shown in.
   *
   * @param window the window width, null when the state gives none
   * @param level the window center, null when the state gives none
   * @param function VOI LUT Function, null for the linear one
   * @param inverse whether the gray levels, or the colors, are taken in the reverse order
   * @param colorMap the colors, null for gray levels; a map of plain gray levels is no color map
   */
  public record Display(
      Double window, Double level, String function, boolean inverse, ColorMap colorMap) {
    private static final int ENTRIES = 256;

    /** Two versions may round a color differently. */
    private static final int SAME_COLOR = 2;

    public Display {
      if (colorMap != null && isGrayRamp(ColorMapCompiler.toBgr(colorMap, ENTRIES))) {
        colorMap = null;
      }
    }

    /** A view in gray levels. */
    public Display(Double window, Double level, String function, boolean inverse) {
      this(window, level, function, inverse, null);
    }

    /**
     * The color of each gray level as it is shown, from black to white: 256 entries in B, G, R
     * order, in the reverse order for an inverse view. Null for a view in gray levels.
     */
    public byte[][] palette() {
      if (colorMap == null) {
        return null;
      }
      byte[][] bgr = ColorMapCompiler.toBgr(colorMap, ENTRIES);
      return inverse ? ByteLutCollection.invert(bgr) : bgr;
    }

    /** Whether both show a gray level the same way, whatever the names of the color maps. */
    public boolean hasColorsOf(Display other) {
      byte[][] colors = palette();
      byte[][] others = other.palette();
      if (colors == null || others == null) {
        return colors == others && inverse == other.inverse;
      }
      for (int band = 0; band < colors.length; band++) {
        for (int i = 0; i < ENTRIES; i++) {
          int difference =
              Byte.toUnsignedInt(colors[band][i]) - Byte.toUnsignedInt(others[band][i]);
          if (Math.abs(difference) > SAME_COLOR) {
            return false;
          }
        }
      }
      return true;
    }

    private static boolean isGrayRamp(byte[][] bgr) {
      for (byte[] band : bgr) {
        for (int i = 0; i < ENTRIES; i++) {
          if (Byte.toUnsignedInt(band[i]) != i) {
            return false;
          }
        }
      }
      return true;
    }
  }

  /**
   * The private part of an object written by Weasis.
   *
   * @param state the state of the viewer, as JSON
   * @param graphics the graphic model, as XML
   */
  public record Payload(String state, String graphics) {
    public static final Payload NONE = new Payload(null, null);
  }

  public MprPresentation {
    Objects.requireNonNull(frameOfReferenceUID, "No frame of reference");
    Objects.requireNonNull(input, "No volume");
    Objects.requireNonNull(geometry, "No plane");
    Objects.requireNonNull(display);
    annotations = annotations == null ? List.of() : List.copyOf(annotations);
    payload = payload == null ? Payload.NONE : payload;
  }
}
