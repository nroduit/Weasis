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

import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseWheelEvent;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JToggleButton;
import javax.swing.Timer;
import org.dcm4che3.data.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.SeriesThumbnail;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.api.util.ResourceUtil.OtherIcon;
import org.weasis.core.ui.model.layer.imp.RenderedImageLayer;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomVideoElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.video.player.VideoPlayer;
import org.weasis.dicom.viewer2d.SeriesPlaybackProvider;
import org.weasis.dicom.viewer2d.View2d;

/**
 * The transport bar of a video shown in a view of the image viewer (start, back, previous frame,
 * play or pause, next frame, forward, end, position, time, speed, loop, sound), and the link
 * between the player and the view: each frame the player gives becomes the image of the view, so
 * that zoom, rotation, window, drawings and key images apply to a video as to an image.
 *
 * <p>The bar lies over the bottom of the view while the pointer is in the view, and leaves the
 * picture and its corner texts free otherwise.
 */
public class VideoControls extends JPanel
    implements SeriesPlaybackProvider.Playback, VideoSession.Client {
  private static final Logger LOGGER = LoggerFactory.getLogger(VideoControls.class);

  private static final long MILLI = 1_000_000L;
  private static final double[] RATES = {0.25, 0.5, 1.0, 2.0, 4.0};

  /** A video opens without sound, as a reading room expects, until the reader turns it on. */
  static final String P_SOUND = "weasis.video.sound"; // NON-NLS

  static final String P_VOLUME = "weasis.video.volume"; // NON-NLS
  static final String P_LOOP = "weasis.video.loop"; // NON-NLS
  private static final long JUMP = 5_000_000_000L;

  /** How long the bar stays after the video opens or a key is used, in milliseconds. */
  private static final long SHOWN_AFTER_USE = 3000;

  private final View2d view;
  private final DicomVideoElement video;
  private final VideoSession session;

  private final JButton start = button(ActionIcon.SKIP_START, "VideoView.start");
  private final JButton back = button(ActionIcon.CHEVRON_DOUBLE_LEFT, "VideoView.back");
  private final JButton previous = button(ActionIcon.PREVIOUS, "VideoView.previous_frame");
  private final JButton play = button(ActionIcon.EXECUTE, "VideoView.play");
  private final JButton next = button(ActionIcon.NEXT, "VideoView.next_frame");
  private final JButton forward = button(ActionIcon.CHEVRON_DOUBLE_RIGHT, "VideoView.forward");
  private final JButton end = button(ActionIcon.SKIP_END, "VideoView.end");
  private final JButton capture = button(ActionIcon.SCREENSHOT, "VideoView.capture");
  private final JSlider progress =
      new JSlider(0, 1000, 0) {
        @Override
        protected void paintComponent(java.awt.Graphics g) {
          super.paintComponent(g);
          paintClipMarks(g, this);
        }
      };

  /** Times of the two ends of the clip to export, in nanoseconds; -1 when not set. */
  private long clipStart = -1;

  private long clipEnd = -1;
  private final JLabel time = new JLabel(timeText(0, 0));
  private final JComboBox<String> speed = new JComboBox<>();
  private final JToggleButton loop =
      new JToggleButton(ResourceUtil.getToolBarIcon(ActionIcon.LOOP));
  private final JToggleButton soundOn =
      new JToggleButton(ResourceUtil.getToolBarIcon(OtherIcon.AUDIO));
  private final JSlider volume = new JSlider(0, 100, 100);
  private final JLabel message = new JLabel();
  private VideoFallbackPanel fallback;
  private final Timer timer = new Timer(100, e -> tick());
  private final ComponentAdapter resized =
      new ComponentAdapter() {
        @Override
        public void componentResized(ComponentEvent e) {
          if (fallback != null) {
            fallback.center(view);
          }
          place();
        }
      };
  private boolean hasSound;
  private boolean updating;
  private boolean detached;
  private boolean playWhenOpened;
  private int[] shownKeys;
  private final String coding;
  private long shownUntil;

  public VideoControls(View2d view, DicomVideoElement video) {
    this.view = view;
    this.video = video;
    this.coding = codingOf(TagD.getTagValue(video, Tag.TransferSyntaxUID, String.class));
    // absolute side: the time of a video runs from left to right in every language
    setLayout(new javax.swing.BoxLayout(this, javax.swing.BoxLayout.X_AXIS));
    setBorder(GuiUtils.getEmptyBorder(4, 8, 4, 8));
    setCursor(Cursor.getDefaultCursor());

    for (double rate : RATES) {
      speed.addItem(rateText(rate));
    }
    speed.setSelectedIndex(2);
    speed.setToolTipText(Messages.getString("VideoView.rate"));
    speed.setFocusable(false);
    // In a box layout a list takes all the width left: keep it at the size of its content
    speed.setMaximumSize(speed.getPreferredSize());

    // Kept on this computer for the user: what is heard in a room is not a setting of a site
    WProperties persistence = GuiUtils.getUICore().getLocalPersistence();
    soundOn.setSelected(persistence.getBooleanProperty(P_SOUND, false));
    volume.setValue(Math.clamp(persistence.getIntProperty(P_VOLUME, 100), 0, 100));
    loop.setSelected(persistence.getBooleanProperty(P_LOOP, false));
    loop.setToolTipText(Messages.getString("VideoView.loop"));
    loop.setFocusable(false);
    soundOn.setToolTipText(Messages.getString("VideoView.sound"));
    soundOn.setFocusable(false);
    volume.setToolTipText(Messages.getString("VideoView.volume"));
    volume.setFocusable(false);
    progress.setFocusable(false);
    Dimension size = volume.getPreferredSize();
    size.width = GuiUtils.getScaleLength(80);
    volume.setPreferredSize(size);
    volume.setMaximumSize(size);
    size = progress.getPreferredSize();
    size.width = GuiUtils.getScaleLength(60);
    progress.setMinimumSize(size);
    progress.setPreferredSize(size);

    Component[] order = {
      start, back, previous, play, next, forward, end, progress, time, speed, loop, capture,
      soundOn, volume, message
    };
    for (Component c : order) {
      add(c);
      add(javax.swing.Box.createHorizontalStrut(GuiUtils.getScaleLength(4)));
    }
    message.setVisible(false);

    start.addActionListener(e -> toEdge(false));
    previous.addActionListener(e -> stepFrame(false));
    play.addActionListener(e -> togglePlaying());
    next.addActionListener(e -> stepFrame(true));
    end.addActionListener(e -> toEdge(true));
    capture.addActionListener(e -> captureFrame());
    back.addActionListener(e -> jump(-JUMP));
    forward.addActionListener(e -> jump(JUMP));
    progress.addChangeListener(
        e ->
            withPlayer(
                p -> {
                  if (!updating && p.duration() > 0) {
                    p.seek(progress.getValue() * p.duration() / progress.getMaximum());
                  }
                }));
    loop.addActionListener(
        e -> {
          GuiUtils.getUICore().getLocalPersistence().putBooleanProperty(P_LOOP, loop.isSelected());
          withPlayer(p -> p.setLoop(loop.isSelected()));
        });
    soundOn.addActionListener(
        e -> {
          GuiUtils.getUICore()
              .getLocalPersistence()
              .putBooleanProperty(P_SOUND, soundOn.isSelected());
          withPlayer(p -> p.setMuted(!soundOn.isSelected()));
        });
    volume.addChangeListener(
        e -> {
          if (!volume.getValueIsAdjusting()) {
            GuiUtils.getUICore().getLocalPersistence().putIntProperty(P_VOLUME, volume.getValue());
          }
          withPlayer(p -> p.setVolume(volume.getValue() / 100.0));
        });
    speed.addActionListener(
        e -> {
          int index = speed.getSelectedIndex();
          if (!updating && index >= 0) {
            withPlayer(p -> p.setRate(RATES[index]));
          }
        });

    setTransportEnabled(false);
    setVisible(false);
    view.add(this);
    view.addComponentListener(resized);
    session = VideoSession.acquire(video, this);
    if (session.failure() != null) {
      failed(session.failure());
    } else if (session.isOpened()) {
      opened();
    }
    timer.start();
  }

  private static JButton button(ActionIcon icon, String tooltipKey) {
    JButton button = new JButton(ResourceUtil.getToolBarIcon(icon));
    button.setToolTipText(Messages.getString(tooltipKey));
    button.setFocusable(false);
    return button;
  }

  /** Space plays or pauses, the arrows step by a frame or with Shift by five seconds. */
  @Override
  public boolean keyPressed(KeyEvent e) {
    int modifiers =
        e.getModifiersEx()
            & (KeyEvent.SHIFT_DOWN_MASK
                | KeyEvent.CTRL_DOWN_MASK
                | KeyEvent.ALT_DOWN_MASK
                | KeyEvent.META_DOWN_MASK);
    boolean shift = modifiers == KeyEvent.SHIFT_DOWN_MASK;
    boolean left = e.getKeyCode() == KeyEvent.VK_LEFT;
    if (modifiers == KeyEvent.CTRL_DOWN_MASK && (left || e.getKeyCode() == KeyEvent.VK_RIGHT)) {
      // Ctrl with an arrow goes to the key image before or after the frame shown
      int target = neighbor(view.playbackKeyFrames(), frameNumber(), !left);
      if (target > 0) {
        shownUntil = System.currentTimeMillis() + SHOWN_AFTER_USE;
        showFrame(target);
      }
      return true;
    }
    if (modifiers != 0 && !shift) {
      return false;
    }
    Consumer<VideoPlayer> action =
        switch (e.getKeyCode()) {
          case KeyEvent.VK_SPACE -> shift ? null : p -> togglePlaying();
          case KeyEvent.VK_LEFT -> shift ? p -> jump(-JUMP) : p -> stepFrame(false);
          case KeyEvent.VK_RIGHT -> shift ? p -> jump(JUMP) : p -> stepFrame(true);
          case KeyEvent.VK_HOME -> shift ? null : p -> toEdge(false);
          case KeyEvent.VK_END -> shift ? null : p -> toEdge(true);
          default -> null;
        };
    if (action == null || session.failure() != null) {
      return false;
    }
    shownUntil = System.currentTimeMillis() + SHOWN_AFTER_USE;
    withPlayer(action);
    return true;
  }

  @Override
  public int frameNumber() {
    VideoPlayer p = session.player();
    long frame = p == null || !session.isOpened() ? -1 : p.frameIndex();
    return frame < 0 ? 0 : (int) Math.min(Integer.MAX_VALUE, frame + 1);
  }

  @Override
  public void showFrame(int number) {
    withPlayer(p -> p.seekToFrame(number - 1L));
  }

  /**
   * The key frames the view is limited to: those of the key object when the viewer shows only the
   * key images and the object names frames of this video; null when every frame is shown.
   */
  private int[] keyOnly() {
    if (!Boolean.TRUE.equals(view.getActionValue(ActionW.KO_FILTER.cmd()))) {
      return null;
    }
    int[] keys = view.playbackKeyFrames();
    return keys.length == 0 ? null : keys;
  }

  /** The next or the previous frame; the next or the previous key frame when only those show. */
  private void stepFrame(boolean forward) {
    int[] keys = keyOnly();
    if (keys == null) {
      withPlayer(p -> p.step(forward));
    } else {
      int target = neighbor(keys, frameNumber(), forward);
      if (target > 0) {
        showFrame(target);
      }
    }
  }

  /** The start or the end of the video; the first or the last key frame when only those show. */
  private void toEdge(boolean end) {
    int[] keys = keyOnly();
    if (keys != null) {
      showFrame(end ? keys[keys.length - 1] : keys[0]);
    } else if (end) {
      withPlayer(VideoPlayer::seekToEnd);
    } else {
      withPlayer(p -> p.seek(0));
    }
  }

  /** In the context menu of the view: the video in a player outside Weasis. */
  @Override
  public java.util.List<javax.swing.JMenuItem> contextItems() {
    return ExternalOpening.menuItems(view.getSeries(), true);
  }

  @Override
  public java.util.List<javax.swing.Action> exportActions() {
    java.util.List<javax.swing.Action> actions = new java.util.ArrayList<>();
    actions.add(
        new org.weasis.core.ui.util.DefaultAction(
            Messages.getString("VideoExport.action"),
            ResourceUtil.getIcon(ActionIcon.EXPORT),
            e -> VideoExport.export(view, video, coding, view::showNotice)));
    VideoPlayer p = session.player();
    if (p == null || !session.isOpened() || !VideoExport.canCutClip(video, coding)) {
      return actions;
    }
    actions.add(
        new org.weasis.core.ui.util.DefaultAction(
            Messages.getString("VideoExport.clip_start"), e -> markClip(true)));
    actions.add(
        new org.weasis.core.ui.util.DefaultAction(
            Messages.getString("VideoExport.clip_end"), e -> markClip(false)));
    if (clipStart >= 0 && clipEnd >= clipStart) {
      long start = clipStart;
      long end = clipEnd;
      actions.add(
          new org.weasis.core.ui.util.DefaultAction(
              Messages.format(
                  "VideoExport.clip_action", clockText(start / MILLI), clockText(end / MILLI)),
              ResourceUtil.getIcon(ActionIcon.EXPORT),
              e ->
                  VideoExport.exportClip(
                      view, video, start, end, frameDuration(p), p.hasSound(), view::showNotice)));
    }
    return actions;
  }

  private static long frameDuration(VideoPlayer p) {
    return p.frameRate() > 0 ? (long) (1_000_000_000d / p.frameRate()) : 0;
  }

  /** Puts an end of the clip on the frame shown; an end that crosses the other one removes it. */
  private void markClip(boolean start) {
    VideoPlayer p = session.player();
    if (p == null || !session.isOpened()) {
      return;
    }
    long position = p.position();
    if (start) {
      clipStart = position;
      if (clipEnd < position) {
        clipEnd = -1;
      }
    } else {
      clipEnd = position;
      if (clipStart > position) {
        clipStart = -1;
      }
    }
    view.showNotice(
        Messages.format(
            start ? "VideoExport.clip_start_set" : "VideoExport.clip_end_set",
            clockText(position / MILLI)));
    shownUntil = System.currentTimeMillis() + SHOWN_AFTER_USE;
    progress.repaint();
  }

  /** The two ends of the clip on the bar of the position, and the range between them. */
  private void paintClipMarks(java.awt.Graphics g, JSlider slider) {
    VideoPlayer p = session == null ? null : session.player();
    long duration = p == null ? 0 : p.duration();
    if (duration <= 0 || clipStart < 0 && clipEnd < 0) {
      return;
    }
    int inset = GuiUtils.getScaleLength(8);
    int width = slider.getWidth() - 2 * inset;
    int top = GuiUtils.getScaleLength(2);
    int height = slider.getHeight() - 2 * top;
    int tick = Math.max(2, GuiUtils.getScaleLength(2));
    boolean rtl = !slider.getComponentOrientation().isLeftToRight();
    java.util.function.LongToIntFunction at =
        time -> {
          int x = (int) (Math.min(time, duration) * width / duration);
          return inset + (rtl ? width - x : x);
        };
    g.setColor(new java.awt.Color(255, 176, 0));
    if (clipStart >= 0 && clipEnd >= 0) {
      int a = Math.min(at.applyAsInt(clipStart), at.applyAsInt(clipEnd));
      int b = Math.max(at.applyAsInt(clipStart), at.applyAsInt(clipEnd));
      g.fillRect(a, top + height - tick, b - a, tick);
    }
    if (clipStart >= 0) {
      g.fillRect(at.applyAsInt(clipStart) - tick / 2, top, tick, height);
    }
    if (clipEnd >= 0) {
      g.fillRect(at.applyAsInt(clipEnd) - tick / 2, top, tick, height);
    }
  }

  /** A time in milliseconds as {@code m:ss.d}, precise enough to tell two frames apart. */
  static String clockText(long millis) {
    long tenths = Math.max(0, millis) / 100;
    return (tenths / 600) + ":" + String.format("%02d", tenths / 10 % 60) + "." + tenths % 10;
  }

  /** Keeps the frame shown as an image of the study; a video that plays stops on that frame. */
  private void captureFrame() {
    VideoPlayer p = session.player();
    if (p == null || !session.isOpened() || detached) {
      return;
    }
    if (p.isPlaying()) {
      p.pause();
    }
    view.captureFrame();
  }

  @Override
  public boolean isPlaying() {
    VideoPlayer p = session.player();
    return p != null && session.isOpened() && p.isPlaying();
  }

  @Override
  public double positionSeconds() {
    VideoPlayer p = session.player();
    return p == null || !session.isOpened() ? -1 : p.position() / 1e9;
  }

  /** Nothing plays between the key frames while only those show. */
  private void togglePlaying() {
    if (keyOnly() == null) {
      withPlayer(VideoPlayer::togglePlaying);
    }
  }

  private void jump(long nanos) {
    if (keyOnly() == null) {
      withPlayer(p -> p.jump(nanos));
    }
  }

  /**
   * The key frame to show for a frame when only the key frames show: the frame itself, else the
   * first key frame after it, else the last one.
   *
   * @param keyFrames the key frames in increasing order, not empty
   */
  static int nearestKey(int[] keyFrames, int current) {
    for (int frame : keyFrames) {
      if (frame >= current) {
        return frame;
      }
    }
    return keyFrames[keyFrames.length - 1];
  }

  /** Where a frame stands among the key frames, from 1; 0 when it is not one of them. */
  static int rankOf(int[] keyFrames, int frame) {
    for (int i = 0; i < keyFrames.length; i++) {
      if (keyFrames[i] == frame) {
        return i + 1;
      }
    }
    return 0;
  }

  /**
   * When the viewer starts showing only the key images, or their list changes, a video stops on a
   * key frame: the one shown, else the next one.
   */
  private void followKeyFilter(VideoPlayer p) {
    int[] keys = keyOnly();
    if (keys == null) {
      shownKeys = null;
      return;
    }
    if (p.isPlaying()) {
      p.pause();
    }
    if (!java.util.Arrays.equals(keys, shownKeys)) {
      int current = frameNumber();
      if (current > 0) {
        shownKeys = keys;
        int target = nearestKey(keys, current);
        if (target != current) {
          showFrame(target);
        }
      }
    }
  }

  /**
   * The key frame after or before a frame, 0 when there is none on that side.
   *
   * @param keyFrames the key frames in increasing order
   */
  static int neighbor(int[] keyFrames, int current, boolean next) {
    int found = 0;
    for (int frame : keyFrames) {
      if (next && frame > current) {
        return frame;
      }
      if (!next && frame < current) {
        found = frame;
      }
    }
    return found;
  }

  @Override
  public int bottomInset() {
    return session.isOpened() && session.failure() == null ? getPreferredSize().height : 0;
  }

  @Override
  public void setPlaying(boolean playing) {
    VideoPlayer p = session.player();
    if (p == null || !session.isOpened()) {
      playWhenOpened = playing;
    } else if (playing != p.isPlaying() && !(playing && keyOnly() != null)) {
      p.togglePlaying();
    }
  }

  /** The position, as the bar writes it, then the stream: its coding and its frame rate. */
  @Override
  public List<String> infoLines() {
    VideoPlayer p = session.player();
    if (p == null || !session.isOpened()) {
      return List.of();
    }
    long duration = Math.max(0, p.duration()) / MILLI;
    String position = positionText(p.position() / MILLI, duration, p.frameIndex(), p.frameCount());
    int[] keys = keyOnly();
    int rank = keys == null ? 0 : rankOf(keys, frameNumber());
    if (rank > 0) {
      position = keyText(rank, keys.length) + "  \u00B7  " + position; // NON-NLS
    }
    String stream = streamText(coding, p.frameRate());
    return stream.isEmpty() ? List.of(position) : List.of(position, stream);
  }

  static String keyText(int rank, int count) {
    return Messages.format("VideoView.key_of", String.valueOf(rank), String.valueOf(count));
  }

  /** The coding and the frame rate of a stream; a part that is not known is left out. */
  static String streamText(String coding, double frameRate) {
    StringBuilder text = new StringBuilder(coding == null ? "" : coding);
    if (frameRate > 0) {
      if (!text.isEmpty()) {
        text.append("  \u00B7  "); // NON-NLS
      }
      double rounded = Math.rint(frameRate * 100) / 100;
      text.append(
          Messages.format(
              "VideoView.frame_rate",
              rounded == Math.rint(rounded)
                  ? String.valueOf((long) rounded)
                  : String.valueOf(rounded)));
    }
    return text.toString();
  }

  /**
   * The family of the coding of a video by its transfer syntax, as a reader names it; null for a
   * syntax that is not a video.
   */
  static String codingOf(String tsuid) {
    if (tsuid != null
        && tsuid.startsWith("1.2.840.10008.1.2.4.10") // NON-NLS
        && tsuid.length() == 23) {
      char last = tsuid.charAt(22);
      if (last <= '1') {
        return "MPEG-2"; // NON-NLS
      }
      if (last <= '6') {
        return "H.264"; // NON-NLS
      }
      return last <= '8' ? "HEVC" : null; // NON-NLS
    }
    return null;
  }

  /**
   * One notch of the wheel is one frame, as it is one image in a series, when the wheel scrolls.
   */
  @Override
  public void mouseWheelMoved(MouseWheelEvent e) {
    if (ActionW.SCROLL_SERIES.cmd().equals(view.getEventManager().getMouseActions().getWheel())
        && !e.isControlDown()) {
      int notches = e.getWheelRotation();
      for (int i = 0; i < Math.min(Math.abs(notches), 5); i++) {
        stepFrame(notches > 0);
      }
    }
  }

  private void withPlayer(Consumer<VideoPlayer> action) {
    VideoPlayer p = session == null ? null : session.player();
    if (p != null && session.isOpened() && !detached) {
      action.accept(p);
    }
  }

  // ------------------------------------------------------------------------- for the commands

  String coding() {
    return coding;
  }

  boolean isLoop() {
    return loop.isSelected();
  }

  boolean isSoundOn() {
    return soundOn.isSelected();
  }

  int volumeLevel() {
    return volume.getValue();
  }

  /** Sets the loop as a click on its button does, so the bar and the preference follow. */
  void setLoop(boolean on) {
    if (loop.isSelected() != on) {
      loop.doClick(0);
    }
  }

  void setSoundOn(boolean on) {
    if (soundOn.isSelected() != on) {
      soundOn.doClick(0);
    }
  }

  void setVolumeLevel(int level) {
    volume.setValue(Math.clamp(level, 0, 100));
  }

  /** The place of a speed in the list of the bar, -1 when the bar does not offer it. */
  static int rateIndex(double rate) {
    for (int i = 0; i < RATES.length; i++) {
      if (RATES[i] == rate) {
        return i;
      }
    }
    return -1;
  }

  void setSpeed(double rate) {
    int index = rateIndex(rate);
    if (index >= 0) {
      speed.setSelectedIndex(index);
    }
  }

  /** The session of the video shown: for the commands and the tests. */
  public VideoSession getSession() {
    return session;
  }

  // ------------------------------------------------------------ the place of the bar in the view

  /**
   * The bar takes the bottom of the view; the controls that do not fit leave, the least used first.
   */
  private void place() {
    int width = view.getWidth();
    Component[] byUse = {volume, start, end, back, forward, speed, loop, soundOn, capture, time};
    for (Component c : byUse) {
      c.setVisible(c != volume && c != soundOn || hasSound);
    }
    for (Component c : byUse) {
      if (getPreferredSize().width <= width) {
        break;
      }
      c.setVisible(false);
    }
    int height = getPreferredSize().height;
    setBounds(0, view.getHeight() - height, width, height);
    revalidate();
  }

  private boolean pointerInView() {
    try {
      return view.isShowing() && view.getMousePosition(true) != null;
    } catch (RuntimeException e) {
      return false;
    }
  }

  // ------------------------------------------------------------ what the session tells

  @Override
  public void opened() {
    if (detached) {
      return;
    }
    VideoPlayer p = session.player();
    setTransportEnabled(true);
    hasSound = p.hasSound();
    p.setMuted(!soundOn.isSelected());
    p.setVolume(volume.getValue() / 100.0);
    p.setLoop(loop.isSelected());
    updating = true;
    for (int i = 0; i < RATES.length; i++) {
      if (RATES[i] == p.rate()) {
        speed.setSelectedIndex(i);
      }
    }
    updating = false;
    refreshAbilities(p);
    shownUntil = System.currentTimeMillis() + SHOWN_AFTER_USE;
    showFrame(true);
    place();
    // The card of the series was drawn before the stream gave a picture: draw it from the frame
    if (view.getSeries() != null
        && view.getSeries().getTagValue(TagW.Thumbnail) instanceof SeriesThumbnail thumbnail) {
      thumbnail.reBuildThumbnail();
    }
    if (playWhenOpened) {
      playWhenOpened = false;
      p.play();
    }
    tick();
  }

  @Override
  public void failed(String reason) {
    setTransportEnabled(false);
    for (Component c : getComponents()) {
      c.setVisible(false);
    }
    // The message takes the middle of the view, with the way to open the video outside
    if (fallback == null) {
      fallback =
          new VideoFallbackPanel(view::getSeries, VideoFallbackPanel.Cause.STREAM, coding, reason);
      view.add(fallback);
      view.setComponentZOrder(fallback, 0);
    }
    fallback.center(view);
    setVisible(false);
    view.revalidate();
    view.repaint();
  }

  @Override
  public void frame() {
    showFrame(false);
  }

  @Override
  public void state() {
    tick();
  }

  /**
   * Gives the frame of the player to the view as the content of its image: the display operations
   * of the view (window, rotation, zoom) run again on it, then the view is painted.
   *
   * @param first true for the first frame of a stream: its size and the shape of its pixels may
   *     differ from what the DICOM object tells, so the view is fitted again
   */
  private void showFrame(boolean first) {
    if (detached) {
      return;
    }
    RenderedImageLayer<DicomImageElement> layer = view.getImageLayer();
    if (layer.getSourceImage() != video) {
      return;
    }
    try {
      if (first) {
        Object preprocessing = view.getActionValue(ActionW.PREPROCESSING.cmd());
        layer.setImage(
            video, preprocessing instanceof org.weasis.core.api.image.OpManager m ? m : null);
        java.awt.geom.Rectangle2D before = view.getViewModel().getModelArea();
        java.awt.geom.Rectangle2D area = before == null ? null : before.getBounds2D();
        view.updateCanvas(false);
        if (area == null || !area.equals(view.getViewModel().getModelArea())) {
          view.resetZoom();
        }
      }
      layer.getDisplayOpManager().setFirstNode(layer.getSourceRenderedImage());
      layer.updateDisplayOperations();
      view.playbackFrameChanged();
      view.getJComponent().repaint();
    } catch (RuntimeException e) {
      LOGGER.error("Showing a video frame", e);
    }
  }

  @Override
  public void detach() {
    if (detached) {
      return;
    }
    detached = true;
    timer.stop();
    view.removeComponentListener(resized);
    if (fallback != null) {
      view.remove(fallback);
      fallback = null;
    }
    view.remove(this);
    view.repaint();
    session.release(this);
  }

  private void setTransportEnabled(boolean enabled) {
    for (Component c : getComponents()) {
      c.setEnabled(enabled);
    }
  }

  /**
   * What the transport offers follows what the stream can do: a stream without an index goes to a
   * time and shows the frame before only once its frames have been indexed in the background.
   */
  private void refreshAbilities(VideoPlayer p) {
    boolean seek = p.canSeek();
    boolean stepBack = p.canStepBack();
    progress.setEnabled(seek);
    start.setEnabled(seek);
    end.setEnabled(seek);
    back.setEnabled(seek);
    forward.setEnabled(seek);
    previous.setEnabled(stepBack);
    previous.setToolTipText(
        Messages.getString(
            stepBack || !p.needsIndex()
                ? "VideoView.previous_frame"
                : "VideoView.previous_indexing"));
  }

  private void tick() {
    if (detached) {
      return;
    }
    boolean show =
        session.failure() == null
            && session.isOpened()
            && (System.currentTimeMillis() < shownUntil
                || progress.getValueIsAdjusting()
                || volume.getValueIsAdjusting()
                || speed.isPopupVisible()
                || pointerInView());
    if (show != isVisible()) {
      if (show) {
        place();
      }
      setVisible(show);
      view.repaint();
    }
    VideoPlayer p = session.player();
    if (p != null && session.isOpened()) {
      followKeyFilter(p);
    }
    if (p == null || !session.isOpened() || !show) {
      return;
    }
    refreshAbilities(p);
    int[] keys = keyOnly();
    if (keys != null) {
      // Only the key frames show: nothing plays, and the bar goes from one to the next
      play.setEnabled(false);
      back.setEnabled(false);
      forward.setEnabled(false);
      progress.setEnabled(false);
      previous.setEnabled(true);
    } else {
      play.setEnabled(true);
    }
    boolean playing = p.isPlaying();
    play.setIcon(ResourceUtil.getToolBarIcon(playing ? ActionIcon.PAUSE : ActionIcon.EXECUTE));
    play.setToolTipText(Messages.getString(playing ? "VideoView.pause" : "VideoView.play"));
    long duration = p.duration();
    long position = p.position();
    String text =
        positionText(
            position / MILLI, Math.max(0, duration) / MILLI, p.frameIndex(), p.frameCount());
    int rank = keys == null ? 0 : rankOf(keys, frameNumber());
    time.setText(rank > 0 ? keyText(rank, keys.length) + "  \u00B7  " + text : text); // NON-NLS
    if (duration > 0 && !progress.getValueIsAdjusting()) {
      updating = true;
      progress.setValue((int) (position * progress.getMaximum() / duration));
      updating = false;
    }
  }

  /** The position and the duration, both in milliseconds, as {@code m:ss / m:ss}. */
  static String timeText(long position, long duration) {
    return clock(position) + " / " + clock(duration);
  }

  /**
   * The time, followed by the number of the frame shown, counted from 1 as DICOM counts frames, and
   * by the number of frames when it is known.
   *
   * @param frame the frame shown counted from 0, or -1 when it cannot be told
   * @param frames the number of frames, or -1
   */
  static String positionText(long position, long duration, long frame, long frames) {
    String text = timeText(position, duration);
    if (frame < 0) {
      return text;
    }
    return text
        + "  \u00B7  " // NON-NLS
        + (frames > 0
            ? Messages.format(
                "VideoView.frame_of", String.valueOf(frame + 1), String.valueOf(frames))
            : Messages.format("VideoView.frame", String.valueOf(frame + 1)));
  }

  private static String clock(long millis) {
    long seconds = millis / 1000;
    return String.format("%d:%02d", seconds / 60, seconds % 60); // NON-NLS
  }

  static String rateText(double rate) {
    return (rate == Math.rint(rate) ? String.valueOf((int) rate) : String.valueOf(rate))
        + "\u00D7"; // NON-NLS
  }
}
