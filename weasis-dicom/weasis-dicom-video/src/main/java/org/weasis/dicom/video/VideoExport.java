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

import com.formdev.flatlaf.util.SystemFileChooser;
import com.formdev.flatlaf.util.SystemFileChooser.FileNameExtensionFilter;
import java.awt.Component;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.ui.editor.image.export.CaptureFileName;
import org.weasis.dicom.codec.DicomVideoElement;
import org.weasis.dicom.video.player.VideoBackends;

/**
 * Writes the video of a DICOM object as a file of its own: the stream as it is in the object, not
 * decoded and not encoded again, so nothing of its quality is lost and the file is written at the
 * speed of a copy.
 *
 * <p>The file gets the extension of what the stream really is, read from its first bytes: a DICOM
 * object may hold an MP4 file, an MPEG-2 program or transport stream, or a bare H.264 or HEVC
 * stream, and a player picks its reader from the extension.
 */
public final class VideoExport {
  private static final Logger LOGGER = LoggerFactory.getLogger(VideoExport.class);

  private static final String PREF_DIR = "video.export.dir"; // NON-NLS

  private VideoExport() {}

  /**
   * The extension, without dot, of the file a stream is written to.
   *
   * @param head the first bytes of the stream, at least 12 and 189 to know a transport stream
   * @param coding the coding the transfer syntax tells (MPEG-2, H.264, HEVC), or null
   */
  static String extension(byte[] head, String coding) {
    if (head != null && head.length >= 12) {
      String box = new String(head, 4, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
      if (box.equals("ftyp") // NON-NLS
          || box.equals("styp") // NON-NLS
          || box.equals("moov") // NON-NLS
          || box.equals("mdat") // NON-NLS
          || box.equals("free")) { // NON-NLS
        return "mp4"; // NON-NLS
      }
      if (head[0] == 0x47 && (head.length <= 188 || head[188] == 0x47)) {
        return "ts"; // NON-NLS
      }
      if (head[0] == 0 && head[1] == 0 && head[2] == 1) {
        int code = head[3] & 0xFF;
        if (code == 0xBA) {
          return "mpg"; // NON-NLS
        }
        if (code == 0xB3) {
          return "m2v"; // NON-NLS
        }
        return bare(coding);
      }
      if (head[0] == 0 && head[1] == 0 && head[2] == 0 && head[3] == 1) {
        return bare(coding);
      }
    }
    return "MPEG-2".equals(coding) ? "mpg" : "mp4"; // NON-NLS
  }

  /** A stream without container, as an encoder writes it. */
  private static String bare(String coding) {
    if ("HEVC".equals(coding)) { // NON-NLS
      return "h265"; // NON-NLS
    }
    return "MPEG-2".equals(coding) ? "m2v" : "h264"; // NON-NLS
  }

  static String extension(Path stream, String coding) {
    byte[] head = new byte[189];
    int length = 0;
    try (InputStream in = Files.newInputStream(stream)) {
      length = in.readNBytes(head, 0, head.length);
    } catch (IOException e) {
      LOGGER.debug("Reading the head of {}", stream, e);
    }
    return extension(length == head.length ? head : java.util.Arrays.copyOf(head, length), coding);
  }

  /** The file with the extension added when the user typed none of the stream. */
  static Path withExtension(Path chosen, String extension) {
    String name = chosen.getFileName().toString();
    return name.toLowerCase(Locale.ROOT).endsWith("." + extension)
        ? chosen
        : chosen.resolveSibling(name + "." + extension);
  }

  /**
   * Asks where to write the video and writes it, off the event thread.
   *
   * @param notice told on the event thread what happened, for the view to show
   */
  public static void export(
      Component parent, DicomVideoElement video, String coding, Consumer<String> notice) {
    Path stream = video.getExtractFile() == null ? null : video.getExtractFile().toPath();
    if (stream == null || !Files.isReadable(stream)) {
      notice.accept(Messages.getString("VideoExport.failed"));
      return;
    }
    String extension = extension(stream, coding);
    WProperties prefs = GuiUtils.getUICore().getLocalPersistence();
    SystemFileChooser chooser = new SystemFileChooser(prefs.getProperty(PREF_DIR));
    chooser.setDialogTitle(Messages.getString("VideoExport.action"));
    chooser.setFileFilter(
        new FileNameExtensionFilter(extension.toUpperCase(Locale.ROOT), extension));
    chooser.setSelectedFile(
        new java.io.File(CaptureFileName.of("video") + "." + extension)); // NON-NLS
    if (chooser.showSaveDialog(parent) != SystemFileChooser.APPROVE_OPTION
        || chooser.getSelectedFile() == null) {
      return;
    }
    Path target = withExtension(chooser.getSelectedFile().toPath(), extension);
    if (target.getParent() != null) {
      prefs.setProperty(PREF_DIR, target.getParent().toString());
    }
    Thread writer =
        new Thread(
            () -> {
              String message;
              try {
                write(stream, target);
                message = Messages.format("VideoExport.done", target.getFileName().toString());
              } catch (IOException e) {
                LOGGER.error("Writing the video to {}", target, e);
                message = Messages.getString("VideoExport.failed");
              }
              String told = message;
              SwingUtilities.invokeLater(() -> notice.accept(told));
            },
            "video-export"); // NON-NLS
    writer.setDaemon(true);
    writer.start();
  }

  /** Whether a clip can be cut out of this video without decoding it: an MP4 file only. */
  public static boolean canCutClip(DicomVideoElement video, String coding) {
    if (!VideoBackends.canCutClips() || video.getExtractFile() == null) {
      return false;
    }
    return "mp4".equals(extension(video.getExtractFile().toPath(), coding)); // NON-NLS
  }

  /**
   * Asks where to write the clip between two frames and writes it, off the event thread. The clip
   * is cut without decoding, so it begins on the key frame at or before {@code start}.
   *
   * @param start time of the first frame asked for, in nanoseconds
   * @param stop time of the last frame asked for
   * @param notice told on the event thread what happened, for the view to show
   */
  public static void exportClip(
      Component parent,
      DicomVideoElement video,
      long start,
      long stop,
      long frameDuration,
      boolean sound,
      Consumer<String> notice) {
    Path stream = video.getExtractFile() == null ? null : video.getExtractFile().toPath();
    if (stream == null || !Files.isReadable(stream) || stop < start) {
      notice.accept(Messages.getString("VideoExport.clip_failed"));
      return;
    }
    WProperties prefs = GuiUtils.getUICore().getLocalPersistence();
    SystemFileChooser chooser = new SystemFileChooser(prefs.getProperty(PREF_DIR));
    chooser.setDialogTitle(Messages.getString("VideoExport.clip_title"));
    chooser.setFileFilter(new FileNameExtensionFilter("MP4", "mp4")); // NON-NLS
    chooser.setSelectedFile(new java.io.File(CaptureFileName.of("clip") + ".mp4")); // NON-NLS
    if (chooser.showSaveDialog(parent) != SystemFileChooser.APPROVE_OPTION
        || chooser.getSelectedFile() == null) {
      return;
    }
    Path target = withExtension(chooser.getSelectedFile().toPath(), "mp4"); // NON-NLS
    if (target.getParent() != null) {
      prefs.setProperty(PREF_DIR, target.getParent().toString());
    }
    Thread writer =
        new Thread(
            () -> {
              String told = cutClip(stream, target, start, stop, frameDuration, sound);
              SwingUtilities.invokeLater(() -> notice.accept(told));
            },
            "video-clip"); // NON-NLS
    writer.setDaemon(true);
    writer.start();
  }

  /** Cuts the clip, without its sound when the sound cannot go into an MP4 file. */
  static String cutClip(
      Path stream, Path target, long start, long stop, long frameDuration, boolean sound) {
    try {
      VideoBackends.Clip clip;
      boolean silent = false;
      try {
        clip = VideoBackends.cutClip(stream, target, start, stop, frameDuration, sound);
      } catch (IOException e) {
        if (!sound) {
          throw e;
        }
        LOGGER.info("Clip with its sound not written ({}), trying without", e.getMessage());
        clip = VideoBackends.cutClip(stream, target, start, stop, frameDuration, false);
        silent = true;
      }
      if (clip.frames() == 0) {
        return Messages.getString("VideoExport.clip_failed");
      }
      String range =
          VideoControls.clockText(clip.first() / 1_000_000)
              + " \u2013 " // NON-NLS
              + VideoControls.clockText(clip.last() / 1_000_000);
      return Messages.format(
          silent ? "VideoExport.clip_done_silent" : "VideoExport.clip_done",
          target.getFileName().toString(),
          range,
          String.valueOf(clip.frames()));
    } catch (IOException | RuntimeException e) {
      LOGGER.error("Writing a clip to {}", target, e);
      return Messages.getString("VideoExport.clip_failed");
    }
  }

  /** Copies the stream; a file that could not be written whole is not left behind. */
  static void write(Path stream, Path target) throws IOException {
    try {
      Files.copy(stream, target, StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException e) {
      try {
        Files.deleteIfExists(target);
      } catch (IOException ignored) {
        // the first failure is the one told
      }
      throw e;
    }
  }
}
