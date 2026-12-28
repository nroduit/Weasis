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

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;
import org.dcm4che3.data.Tag;
import org.opencv.core.CvType;
import org.opencv.core.Scalar;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.dicom.codec.DicomVideoElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.video.player.VideoPlayer;
import org.weasis.dicom.video.stream.StreamedVideo;
import org.weasis.opencv.data.ImageCV;
import org.weasis.opencv.data.PlanarImage;

/**
 * The player of one video object, shared by the views that show it: they see the same frame, as two
 * views of one image see the same image. The session lives while a view shows the video.
 *
 * <p>It is also what gives the image of a {@link DicomVideoElement}: the frame the player is on, or
 * a black picture of the size the object tells while no player has a frame.
 */
public final class VideoSession implements VideoPlayer.Listener {

  /** A view of the video. Every call is made on the event dispatch thread. */
  public interface Client {
    /** The stream is open and its first frame is there. */
    void opened();

    void failed(String reason);

    /** Another frame is to be shown. */
    void frame();

    /** Playing, the position or what the stream can do has changed. */
    void state();
  }

  private static final Logger LOGGER = LoggerFactory.getLogger(VideoSession.class);

  private static final Map<DicomVideoElement, VideoSession> SESSIONS = new ConcurrentHashMap<>();
  private static final Map<Long, PlanarImage> BLANKS = new ConcurrentHashMap<>();

  /** What the codec asks for the image of a video. */
  public static final DicomVideoElement.FrameSource FRAME_SOURCE = VideoSession::imageOf;

  private final DicomVideoElement video;
  private final List<Client> clients = new CopyOnWriteArrayList<>();
  private final AtomicBoolean showing = new AtomicBoolean();
  private VideoPlayer player;

  /** The stream of a video left on its server, null for a video that is a file. */
  private StreamedVideo streamed;

  /** Whether the stream was fetched whole after the player could not read it by pieces. */
  private boolean fetched;

  private int users;
  private volatile boolean opened;
  private volatile String failure;

  private VideoSession(DicomVideoElement video) {
    this.video = video;
  }

  /** The session of this video for one more view, started when it is the first. */
  public static VideoSession acquire(DicomVideoElement video, Client client) {
    synchronized (SESSIONS) {
      VideoSession session = SESSIONS.computeIfAbsent(video, VideoSession::new);
      session.users++;
      session.clients.add(client);
      if (session.player == null && session.failure == null) {
        session.start();
      }
      return session;
    }
  }

  /** The view has finished with the video; the player stops with the last view. */
  public void release(Client client) {
    VideoPlayer toClose = null;
    StreamedVideo toEnd = null;
    synchronized (SESSIONS) {
      if (clients.remove(client) && --users <= 0) {
        SESSIONS.remove(video, this);
        toClose = player;
        player = null;
        toEnd = streamed;
        streamed = null;
      }
    }
    if (toClose != null) {
      toClose.close();
    }
    if (toEnd != null) {
      toEnd.close();
    }
  }

  private void start() {
    double[] timing = nominalTiming(video);
    if (video.isOnServer()) {
      try {
        streamed = StreamedVideo.open(video);
      } catch (IOException | RuntimeException e) {
        LOGGER.warn("Cannot read the video from its server", e);
        failure = Messages.getString("VideoView.no_stream");
        return;
      }
      player = new VideoPlayer(streamed.location(), this, timing[0], (long) timing[1]);
      player.start();
      return;
    }
    File file = video.getExtractFile();
    if (file == null || !file.canRead()) {
      failure = Messages.getString("VideoView.no_file");
      return;
    }
    double[] nominal = nominalTiming(video);
    player = new VideoPlayer(file.toPath(), this, nominal[0], (long) nominal[1]);
    player.start();
  }

  public DicomVideoElement video() {
    return video;
  }

  /** The player, or null when the video has no readable file. */
  public VideoPlayer player() {
    return player;
  }

  public boolean isOpened() {
    return opened;
  }

  /** Why the video cannot be played, or null. */
  public String failure() {
    return failure;
  }

  /** The image of a video: the frame its player is on, else a black picture of its size. */
  static PlanarImage imageOf(DicomVideoElement video) {
    VideoSession session = SESSIONS.get(video);
    VideoPlayer p = session == null ? null : session.player;
    PlanarImage frame = p == null || p.isClosed() ? null : p.frame();
    return frame != null ? frame : blank(video);
  }

  private static PlanarImage blank(DicomVideoElement video) {
    Integer rows = TagD.getTagValue(video, Tag.Rows, Integer.class);
    Integer columns = TagD.getTagValue(video, Tag.Columns, Integer.class);
    int height = rows == null || rows <= 0 ? 480 : rows;
    int width = columns == null || columns <= 0 ? 640 : columns;
    return BLANKS.computeIfAbsent(
        ((long) width << 32) | height,
        k -> new ImageCV(height, width, CvType.CV_8UC3, new Scalar(0, 0, 0)));
  }

  /**
   * The frame rate and the duration in nanoseconds that the DICOM object tells, for a stream that
   * tells neither; 0 and -1 when the object does not tell.
   */
  static double[] nominalTiming(DicomVideoElement video) {
    double rate = 0;
    double duration = -1;
    Double frameTime = TagD.getTagValue(video, Tag.FrameTime, Double.class);
    Integer cineRate = TagD.getTagValue(video, Tag.CineRate, Integer.class);
    Integer frames = TagD.getTagValue(video, Tag.NumberOfFrames, Integer.class);
    if (frameTime != null && frameTime > 0) {
      rate = 1000.0 / frameTime;
    } else if (cineRate != null && cineRate > 0) {
      rate = cineRate;
    }
    if (rate > 0 && frames != null && frames > 1) {
      duration = frames / rate * 1e9;
    }
    return new double[] {rate, duration};
  }

  // ------------------------------------------------------------ what the player tells

  @Override
  public void opened(VideoPlayer source) {
    SwingUtilities.invokeLater(
        () -> {
          if (source == player) {
            // Pixels that are not square are a property of the picture, as for any image
            double par = source.pixelAspectRatio();
            if (par > 0 && Math.abs(par - 1.0) > 1e-3) {
              video.setPixelSize(par, 1.0);
            }
            opened = true;
            clients.forEach(Client::opened);
          }
        });
  }

  /**
   * A video left on its server that the player could not open by pieces is fetched whole and played
   * as a file: what a system does that does not read an address after all.
   *
   * @return true when the video is being fetched, and the failure is not one yet
   */
  private boolean playWhole(String reason) {
    StreamedVideo stream;
    synchronized (SESSIONS) {
      stream = streamed;
      if (stream == null || fetched || opened) {
        return false;
      }
      fetched = true;
    }
    LOGGER.info("The video is fetched whole, as it cannot be read by pieces: {}", reason);
    Thread fetch =
        new Thread(
            () -> {
              try {
                java.nio.file.Path file = stream.download();
                // Whatever the player makes of it, a player outside Weasis can open this file
                video.setFetchedFile(file.toFile());
                double[] timing = nominalTiming(video);
                VideoPlayer before;
                synchronized (SESSIONS) {
                  if (streamed != stream) {
                    // The views left meanwhile
                    return;
                  }
                  before = player;
                  player = new VideoPlayer(file, this, timing[0], (long) timing[1]);
                  player.start();
                }
                if (before != null) {
                  before.close();
                }
              } catch (IOException | RuntimeException e) {
                LOGGER.warn("Cannot fetch the video from its server", e);
                failed(Messages.getString("VideoView.no_stream"));
              }
            },
            "video-fetch"); // NON-NLS
    fetch.setDaemon(true);
    fetch.start();
    return true;
  }

  @Override
  public void failed(String reason) {
    if (playWhole(reason)) {
      return;
    }
    SwingUtilities.invokeLater(
        () -> {
          failure = reason;
          clients.forEach(c -> c.failed(reason));
        });
  }

  @Override
  public void frameReady() {
    showing.set(true);
    SwingUtilities.invokeLater(
        () -> {
          try {
            if (opened) {
              clients.forEach(Client::frame);
            }
          } finally {
            showing.set(false);
          }
        });
  }

  /** The player keeps the frame being displayed: it passes the next ones until it is shown. */
  @Override
  public boolean readyForFrame() {
    return !showing.get();
  }

  @Override
  public void stateChanged() {
    SwingUtilities.invokeLater(() -> clients.forEach(Client::state));
  }
}
