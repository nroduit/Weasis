/*
 * Copyright (c) 2012 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer3d.vr;

import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.util.function.Consumer;
import javax.swing.JProgressBar;
import org.joml.Vector3i;
import org.opencv.core.CvType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeries.MEDIA_POSITION;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.ui.editor.PromptPolicy;
import org.weasis.core.ui.editor.image.ViewProgress;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.viewer2d.Messages;
import org.weasis.dicom.viewer2d.mpr.BuildContext;
import org.weasis.dicom.viewer2d.mpr.MPRGenerator;
import org.weasis.dicom.viewer2d.mpr.MprView.Plane;
import org.weasis.dicom.viewer2d.mpr.ObliqueMpr;
import org.weasis.dicom.viewer2d.mpr.OriginalStack;
import org.weasis.dicom.viewer2d.mpr.Volume;
import org.weasis.dicom.viewer2d.mpr.VolumeService;
import org.weasis.dicom.viewer3d.View3DFactory;
import org.weasis.dicom.viewer3d.vr.TextureData.PixelFormat;

public class DicomVolTextureFactory {
  private static final Logger LOGGER = LoggerFactory.getLogger(DicomVolTextureFactory.class);

  public static final String FULLY_LOADED = "texture.fully.loaded";
  public static final String PARTIALLY_LOADED = "texture.partially.loaded";
  public static final String LOAD_FAILED = "texture.load.failed";

  private final PropertyChangeSupport changeSupport;

  public DicomVolTextureFactory() {
    this.changeSupport = new PropertyChangeSupport(this);
  }

  /**
   * Builds the texture of {@code series}; {@code policy} settles the rectification questions and
   * every question raised goes to {@code warnings}, asked or not.
   */
  public DicomVolTexture createImageSeries(
      final MediaSeries<DicomImageElement> series,
      ViewProgress progress,
      PromptPolicy policy,
      Consumer<String> warnings) {
    DicomImageElement middle = series.getMedia(MEDIA_POSITION.MIDDLE, null, null);
    if (middle == null) {
      throw new IllegalStateException("No image");
    }

    OriginalStack stack =
        new OriginalStack(Plane.getAcquisitionPlane(middle), series, null) {
          @Override
          public void generate(BuildContext context) {
            // Only the geometry of the stack is read: no reformatted series is built
          }
        };

    if (stack.getWidth() == 0 || stack.getHeight() == 0)
      throw new IllegalStateException("No image");

    JProgressBar bar = ObliqueMpr.createProgressBar(progress, stack.getSourceStack().size());
    GuiExecutor.invokeAndWait(
        () -> {
          bar.setValue(0);
          progress.repaint();
        });
    bar.addChangeListener(
        e -> {
          if (bar.getValue() == bar.getMaximum()) {
            progress.setProgressBar(null);
          }
          progress.repaint();
        });

    // The volume comes from the service, built once for the MPR, the rendering and the derived
    // series; the question of the rectification is asked here, the service builds what is decided
    boolean rectified = true;
    if (Volume.getSharedVolume(stack) == null) {
      try {
        String question = null;
        if (stack.isNonParallelSlices()) {
          question = Messages.getString("SeriesBuilder.orientation_varying");
        } else if (stack.isVariableSliceSpacing()) {
          question = Messages.getString("SeriesBuilder.space");
        } else if (stack.isTooFewSlicesForTransformation()) {
          question = Messages.getString("SeriesBuilder.too_few_slices");
        }
        if (question != null) {
          warnings.accept(question);
          MPRGenerator.confirmMessage(bar, policy, question);
        }
      } catch (IllegalStateException e) {
        // If the user selects no then a basic volume with no rectification is generated
        rectified = false;
      }
    }
    VolumeService.Lease lease = VolumeService.getInstance().acquire(series, rectified, bar);
    Volume<?, ?> volume;
    try {
      volume = lease.volume();
    } catch (RuntimeException e) {
      lease.close();
      throw e;
    }

    WProperties localPersistence = GuiUtils.getUICore().getLocalPersistence();
    int maxTexSize = View3DFactory.getMax3dTextureSize();
    int maxSizeXY = localPersistence.getIntProperty(RenderingLayer.P_MAX_TEX_XY, maxTexSize);
    int maxSizeZ = localPersistence.getIntProperty(RenderingLayer.P_MAX_TEX_Z, maxTexSize);
    int width = volume.getSizeX();
    int height = volume.getSizeY();
    int depth = volume.getSizeZ();
    if (depth > maxSizeZ) {
      depth = maxSizeZ;
    }
    if (width > maxSizeXY || height > maxSizeXY) {
      double ratio = (double) maxSizeXY / Math.max(width, height);
      width = (int) (ratio * width);
      height = (int) (ratio * height);
    }

    if (width % 2 != 0) {
      width -= 1;
    }
    if (height % 2 != 0) {
      height -= 1;
    }

    LOGGER.info("Build volume {}x{}x{}", width, height, depth);

    PixelFormat imageDataPixFormat = getImageDataFormat(volume.getCvType());
    if (imageDataPixFormat == null) {
      lease.close();
      throw new IllegalArgumentException("Pixel format not supported");
    }

    DicomVolTexture texture =
        new DicomVolTexture(
            new Vector3i(width, height, depth), volume, imageDataPixFormat, changeSupport);
    texture.hold(lease);
    return texture;
  }

  public void addPropertyChangeListener(PropertyChangeListener listener) {
    changeSupport.addPropertyChangeListener(listener);
  }

  public void removePropertyChangeListener(PropertyChangeListener listener) {
    changeSupport.removePropertyChangeListener(listener);
  }

  private static PixelFormat getImageDataFormat(int cvType) {
    int depth = CvType.depth(cvType);
    int channels = CvType.channels(cvType);
    return switch (depth) {
      case CvType.CV_8U, CvType.CV_8S -> {
        if (channels == 3) yield PixelFormat.RGB8;
        if (channels == 1) yield PixelFormat.BYTE;
        yield null;
      }
      case CvType.CV_16U -> PixelFormat.UNSIGNED_SHORT;
      case CvType.CV_16S -> PixelFormat.SIGNED_SHORT;
      case CvType.CV_32F, CvType.CV_32S, CvType.CV_64F -> PixelFormat.FLOAT;
      default -> null;
    };
  }
}
