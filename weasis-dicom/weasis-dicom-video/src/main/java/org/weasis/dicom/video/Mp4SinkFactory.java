/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.IOException;
import java.nio.file.Path;
import org.weasis.core.api.media.data.MaskingProfile;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.api.util.LocalizedIOException;
import org.weasis.core.ui.editor.image.export.FrameSink;
import org.weasis.core.ui.editor.image.export.FrameSinkFactory;
import org.weasis.core.ui.editor.image.export.FrameSinks;
import org.weasis.dicom.video.player.VideoBackends;
import org.weasis.dicom.video.player.VideoEncoder;

/**
 * The MP4 format of the export of an animation and of a recording: the pictures are encoded as they
 * come with the encoder of the system, so a recording has no length limit. It is offered only where
 * an encoder is found.
 *
 * <p>The pictures are what the capture gives, already masked by its profile: the file holds no
 * identity of its own.
 */
public final class Mp4SinkFactory implements FrameSinkFactory {

  public static final String EXTENSION = "mp4"; // NON-NLS

  private static final long MILLI = 1_000_000L;

  /** Offers the format when this computer has an encoder, and takes it away when it has none. */
  public static void register() {
    if (VideoBackends.encoder() != null) {
      FrameSinks.register(new Mp4SinkFactory());
    } else {
      FrameSinks.unregister(EXTENSION);
    }
  }

  @Override
  public String title() {
    return Messages.getString("VideoRecord.title");
  }

  @Override
  public String extension() {
    return EXTENSION;
  }

  @Override
  public String advice() {
    return Messages.getString("VideoRecord.advice");
  }

  @Override
  public boolean buffersRawFrames() {
    return false;
  }

  @Override
  public FrameSink create(Path file, MaskingProfile profile) throws IOException {
    if (VideoBackends.encoder() == null) {
      String key = "VideoRecord.no_encoder"; // NON-NLS
      throw new LocalizedIOException(Bundles.english(Messages.class, key), Messages.getString(key));
    }
    return new Sink(file, VideoSettings.recordQuality());
  }

  /** The largest common divisor, to tell a rate as a short fraction. */
  static int gcd(int a, int b) {
    return b == 0 ? Math.max(1, a) : gcd(b, a % b);
  }

  private static final class Sink implements FrameSink {
    private final Path file;
    private final VideoEncoder.Quality quality;
    private VideoEncoder encoder;
    private BufferedImage picture;
    private int width;
    private int height;

    Sink(Path file, VideoEncoder.Quality quality) {
      this.file = file;
      this.quality = quality;
    }

    @Override
    public void open(int w, int h) {
      // The encoders take even sizes only: a column or a row of black is added, nothing is scaled
      width = w + (w & 1);
      height = h + (h & 1);
    }

    @Override
    public void write(BufferedImage frame, int durationMs) throws IOException {
      int duration = Math.max(1, durationMs);
      if (encoder == null) {
        if (width <= 0 || height <= 0) {
          open(frame.getWidth(), frame.getHeight());
        }
        // The rate of the source, told by its first picture
        int divisor = gcd(1000, duration);
        encoder =
            VideoBackends.openEncoder(
                file, width, height, 1000 / divisor, duration / divisor, quality);
        picture = new BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR);
      }
      Graphics2D g = picture.createGraphics();
      try {
        g.drawImage(frame, 0, 0, null);
      } finally {
        g.dispose();
      }
      byte[] pixels = ((DataBufferByte) picture.getRaster().getDataBuffer()).getData();
      encoder.write(pixels, duration * MILLI);
    }

    @Override
    public void close() throws IOException {
      if (encoder == null) {
        throw new IOException("no picture"); // NON-NLS
      }
      encoder.close();
    }

    @Override
    public void abort() {
      if (encoder != null) {
        encoder.abort();
      }
    }
  }
}
