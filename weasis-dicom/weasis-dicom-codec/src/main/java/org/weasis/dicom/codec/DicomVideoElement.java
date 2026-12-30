/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.function.Predicate;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.BulkData;
import org.dcm4che3.data.Fragments;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.util.StreamUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.image.OpManager;
import org.weasis.core.util.StreamUtil;
import org.weasis.opencv.data.PlanarImage;

public class DicomVideoElement extends DicomImageElement implements FileExtractor {
  private static final Logger LOGGER = LoggerFactory.getLogger(DicomVideoElement.class);

  /**
   * What gives the pictures of a video. The codec does not decode video: a player registers itself
   * here, and the element then has an image as any other, the frame the player is on.
   */
  public interface FrameSource {
    /**
     * The frame to show for this video, or null when it cannot be decoded. The first call may wait
     * for the stream to be opened, as reading an image waits for its decoding.
     */
    PlanarImage currentFrame(DicomVideoElement video);
  }

  private static volatile FrameSource frameSource; // NOSONAR replaced as a whole

  private static volatile Predicate<String> streaming = syntax -> false; // NOSONAR set as a whole

  private File videoFile = null;

  /**
   * Tells which videos the player can play while they are left on their server, reading the stream
   * by pieces. Such a video is then loaded by its header only.
   *
   * @param byTransferSyntax whether a video of this transfer syntax plays that way on this
   *     computer; null when none does
   */
  public static void setStreaming(Predicate<String> byTransferSyntax) {
    streaming = byTransferSyntax == null ? syntax -> false : byTransferSyntax;
  }

  /**
   * Whether a video of this transfer syntax can be left on its server, see {@link #setStreaming}.
   */
  public static boolean canStream(String transferSyntax) {
    return frameSource != null && streaming.test(transferSyntax);
  }

  /**
   * Gives the file of a video that was left on its server, once its whole stream was fetched: what
   * a player outside Weasis opens. The file belongs to the caller, which may delete it later.
   */
  public void setFetchedFile(File file) {
    synchronized (this) {
      videoFile = file;
    }
  }

  /** Whether the stream of this video is on its server: there is no file of it here. */
  public boolean isOnServer() {
    return getMediaReader() instanceof DicomMediaIO reader && reader.isHeaderOnly();
  }

  /** Sets the player of the videos, or null when it goes away. */
  public static void setFrameSource(FrameSource source) {
    frameSource = source;
  }

  /** Whether the videos can be shown in a view: a player is there. */
  public static boolean hasFrameSource() {
    return frameSource != null;
  }

  /**
   * The frame the player is on: the pixel data of a video is a stream, never read as an image and
   * never kept in the image cache.
   */
  @Override
  public synchronized PlanarImage getImage(OpManager manager, boolean findMinMax) {
    FrameSource source = frameSource;
    PlanarImage frame = source == null ? null : source.currentFrame(this);
    if (frame == null || frame.width() <= 0) {
      return null;
    }
    if (findMinMax) {
      findMinMaxValues(frame, true);
    }
    if (manager != null) {
      if (manager.getFirstNodeInputImage().orElse(null) != frame || manager.needProcessing()) {
        manager.setFirstNode(frame);
        PlanarImage processed = manager.process().orElse(null);
        if (processed != null) {
          return processed;
        }
      } else {
        return manager.getLastNodeOutputImage().orElse(frame);
      }
    }
    return frame;
  }

  @Override
  public boolean isReadable() {
    return frameSource != null;
  }

  public DicomVideoElement(DicomMediaIO mediaIO, Object key) {
    super(mediaIO, key);
  }

  @Override
  public File getExtractFile() {
    synchronized (this) {
      if ((videoFile == null || !videoFile.exists()) && getMediaReader() != null && !isOnServer()) {
        Attributes dcm = getMediaReader().getDicomObject();
        if (dcm != null) {
          VR.Holder holder = new VR.Holder();
          Object pixelData = dcm.getValue(Tag.PixelData, holder);
          if (pixelData instanceof Fragments fragments) {
            readFragments(fragments);
          }
        }
      }
      // The file fetched for a video on its server goes away with its player
      return videoFile != null && videoFile.exists() ? videoFile : null;
    }
  }

  private void readFragments(Fragments fragments) {
    // Should have only 2 fragments: 1) compression marker 2) video stream
    // One fragment shall contain the whole video stream.
    // see http://dicom.nema.org/medical/dicom/current/output/chtml/part05/sect_8.2.5.html
    String extension = videoExtension(TagD.getTagValue(this, Tag.TransferSyntaxUID, String.class));
    for (Object data : fragments) {
      if (data instanceof BulkData bulkData) {
        InputStream in = null;
        FileOutputStream out = null;
        try {
          File file =
              File.createTempFile(
                  "video_", extension, AppProperties.FILE_CACHE_DIR.toFile()); // NON-NLS
          in = new BufferedInputStream(bulkData.openStream());
          out = new FileOutputStream(file);
          StreamUtils.copy(in, out, bulkData.length());
          videoFile = file;
        } catch (Exception e) {
          LOGGER.error("Cannot extract video stream", e);
        } finally {
          StreamUtil.safeClose(out);
          StreamUtil.safeClose(in);
        }
      }
    }
  }

  /** Extension of the stream container: MPEG-2 program stream or MP4 (H.264 and HEVC). */
  static String videoExtension(String tsuid) {
    if (tsuid == null) {
      return ".mp4"; // NON-NLS
    }
    return switch (tsuid) {
      case UID.MPEG2MPML, UID.MPEG2MPMLF, UID.MPEG2MPHL, UID.MPEG2MPHLF -> ".mpg"; // NON-NLS
      default -> ".mp4"; // NON-NLS
    };
  }

  @Override
  public Attributes saveToFile(File output, DicomExportParameters params) {
    return DicomSpecialElement.saveToFile(this, output, params.dicomEditors());
  }
}
