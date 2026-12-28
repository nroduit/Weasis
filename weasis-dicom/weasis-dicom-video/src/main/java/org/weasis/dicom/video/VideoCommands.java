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

import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.dcm4che3.data.Tag;
import org.pf4j.Extension;
import org.weasis.core.api.command.AbstractVerb;
import org.weasis.core.api.command.Capability;
import org.weasis.core.api.command.CommandExtension;
import org.weasis.core.api.command.Needs;
import org.weasis.core.api.command.OutputPath;
import org.weasis.core.api.command.Since;
import org.weasis.core.api.command.Term;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.ui.docking.ws.WorkspaceView;
import org.weasis.dicom.codec.DicomVideoElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.video.player.ExternalPlayers;
import org.weasis.dicom.video.player.VideoBackends;
import org.weasis.dicom.video.player.VideoPlayer;
import org.weasis.dicom.viewer2d.FrameCapture;
import org.weasis.dicom.viewer2d.View2d;
import org.weasis.dicom.viewer2d.View2dCommands;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

/** The {@code video:} namespace: the video a pane of the 2D viewer plays. */
@Extension
@Command(
    name = "video",
    description =
        "Videos (endoscopy, surgery, ultrasound recordings stored as MPEG-2, H.264 or HEVC) played"
            + " in a pane of the 2D viewer: play and pause, go to a time or a frame, the rate, the"
            + " loop and the sound, the capture of the frame shown into the study, the export of"
            + " the video or of a clip as a file, and what this computer can decode.",
    subcommands = {
      VideoCommands.Info.class,
      VideoCommands.Play.class,
      VideoCommands.Pause.class,
      VideoCommands.Seek.class,
      VideoCommands.SetVerb.class,
      VideoCommands.Capture.class,
      VideoCommands.Export.class,
      VideoCommands.Backends.class
    })
public class VideoCommands implements CommandExtension {
  private static final long MILLI = 1_000_000L;
  private static final long SECOND = 1_000_000_000L;

  /** How long a verb waits for the player to show the frame it asked for. */
  private static final long SETTLE_MILLIS = 4000;

  @Override
  public String getNamespace() {
    return "video"; // NON-NLS
  }

  @Override
  public List<Term> getTerms() {
    return List.of(
        Term.of("time", "a position in a video, in seconds from its start"), // NON-NLS
        Term.of("rate", "how fast a video plays, 1 being its own pace"), // NON-NLS
        Term.of("loop", "playing a video again from its start when it ends"), // NON-NLS
        Term.of("sound", "the sound track of a video"), // NON-NLS
        Term.of("loudness", "the level of the sound, from 0 to 100"), // NON-NLS
        Term.of("clip", "a part of a video between two times"), // NON-NLS
        Term.of("coding", "how the pictures of a video are compressed: MPEG-2, H.264, HEVC"),
        Term.of("backend", "the video framework of the system that decodes for Weasis"),
        Term.of("decoder", "a component of the backend that decodes one coding")); // NON-NLS
  }

  @Override
  public Object getCommandModel() {
    return this;
  }

  /** A pane that plays a video, and what plays it. */
  record Target(View2dCommands.Target pane, VideoControls controls) {
    VideoPlayer player() {
      VideoPlayer p = controls.getSession().player();
      if (p == null || !controls.getSession().isOpened()) {
        String failure = controls.getSession().failure();
        throw new IllegalStateException(
            failure == null
                ? "The video is still opening"
                : "The video cannot be played: " + failure);
      }
      return p;
    }
  }

  /** The video pane of a call; on the event thread. */
  static Target resolve(View2dCommands.ViewOptions options) {
    View2dCommands.Target pane = options.resolve();
    if (pane.view() instanceof View2d view
        && view.getPlayback() instanceof VideoControls controls) {
      return new Target(pane, controls);
    }
    throw new IllegalStateException("The pane shows no video");
  }

  // ---- state --------------------------------------------------------------------------------

  static double seconds(long nanos) {
    return Math.round(nanos / (double) MILLI) / 1000.0;
  }

  static JsonObject state(Target target) {
    VideoControls controls = target.controls();
    DicomVideoElement video = controls.getSession().video();
    JsonObjectBuilder json = JsonUtil.createObjectBuilder();
    if (target.pane().container() instanceof WorkspaceView workspaceView) {
      json.add("view", workspaceView.viewId()); // NON-NLS
    }
    JsonObjectBuilder media = JsonUtil.createObjectBuilder();
    String series = TagD.getTagValue(video, Tag.SeriesInstanceUID, String.class);
    if (series != null) {
      media.add("series", series); // NON-NLS
    }
    String instance = TagD.getTagValue(video, Tag.SOPInstanceUID, String.class);
    if (instance != null) {
      media.add("instance", instance); // NON-NLS
    }
    if (controls.coding() != null) {
      media.add("coding", controls.coding()); // NON-NLS
    }
    VideoPlayer p = controls.getSession().player();
    boolean opened = p != null && controls.getSession().isOpened();
    if (opened) {
      media
          .add("frames", p.frameCount()) // NON-NLS
          .add("seconds", seconds(Math.max(0, p.duration()))) // NON-NLS
          .add("frameRate", Math.round(p.frameRate() * 1000) / 1000.0) // NON-NLS
          .add("sound", p.hasSound()); // NON-NLS
    }
    json.add("video", media); // NON-NLS
    JsonObjectBuilder player = JsonUtil.createObjectBuilder();
    String failure = controls.getSession().failure();
    player.add("status", failure != null ? "failed" : opened ? "ready" : "opening"); // NON-NLS
    if (failure != null) {
      player.add("reason", failure); // NON-NLS
    }
    if (opened) {
      player
          .add("playing", p.isPlaying()) // NON-NLS
          .add("time", seconds(p.position())) // NON-NLS
          .add("frame", controls.frameNumber()) // NON-NLS
          .add("rate", p.rate()) // NON-NLS
          .add("loop", controls.isLoop()) // NON-NLS
          .add("soundOn", controls.isSoundOn()) // NON-NLS
          .add("loudness", controls.volumeLevel()) // NON-NLS
          .add("canSeek", p.canSeek()) // NON-NLS
          .add("canStepBack", p.canStepBack()); // NON-NLS
    }
    String backend = VideoBackends.available();
    if (backend != null) {
      player.add("backend", backend); // NON-NLS
    }
    json.add("player", player); // NON-NLS
    return json.build();
  }

  /** Waits off the event thread until the player shows what was asked, or the time is over. */
  static void settle(BooleanSupplier reached) {
    long end = System.currentTimeMillis() + SETTLE_MILLIS;
    try {
      while (System.currentTimeMillis() < end) {
        if (Boolean.TRUE.equals(GuiExecutor.invokeAndRethrow(reached::getAsBoolean))) {
          return;
        }
        Thread.sleep(25);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /** A verb that reports the state of the video pane after what it did. */
  abstract static class StateVerb extends AbstractVerb {
    @Mixin View2dCommands.ViewOptions target;

    @Override
    protected void run() {
      validate();
      BooleanSupplier reached =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = resolve(target);
                return apply(resolved);
              });
      if (reached != null) {
        settle(reached);
      }
      print(GuiExecutor.invokeAndRethrow(() -> state(resolve(target)).toString()));
    }

    /** Checks the arguments before any viewer is touched. */
    void validate() {
      // nothing by default
    }

    /**
     * Does what the call asks, on the event thread.
     *
     * @return what tells that the player got there, null when there is nothing to wait for
     */
    abstract BooleanSupplier apply(Target target);
  }

  @Command(
      name = "info",
      description =
          "The video of a pane and its player: the coding, the number of frames, the length, the"
              + " frame rate, whether it has sound; whether it plays, the time and the frame"
              + " shown, the rate, the loop and the sound.")
  @Since("5.0")
  static class Info extends StateVerb {
    @Override
    BooleanSupplier apply(Target target) {
      return null;
    }
  }

  @Command(
      name = "play",
      description =
          "Plays the video of a pane from the frame shown; a video at its end starts again.")
  @Since("5.0")
  static class Play extends StateVerb {
    @Override
    BooleanSupplier apply(Target target) {
      VideoPlayer p = target.player();
      target.controls().setPlaying(true);
      return p::isPlaying;
    }
  }

  @Command(name = "pause", description = "Stops the video of a pane on the frame shown.")
  @Since("5.0")
  static class Pause extends StateVerb {
    @Override
    BooleanSupplier apply(Target target) {
      VideoPlayer p = target.player();
      target.controls().setPlaying(false);
      return () -> !p.isPlaying();
    }
  }

  @Command(
      name = "seek",
      description =
          "Shows a frame of the video of a pane: the frame of --frame, the one at --time, the one"
              + " --step frames after (or before, with a negative number) the frame shown, or"
              + " '--at start' and '--at end'. A video that plays goes on from there. A video"
              + " that cannot go back by frames (player.canStepBack) takes the nearest place it"
              + " can reach: read the frame it answers.")
  @Since("5.0")
  static class Seek extends StateVerb {
    @Option(names = "--frame", paramLabel = "<n>", description = "Number of the frame, from 1.")
    Integer frame;

    @Option(
        names = "--time",
        paramLabel = "<number>",
        description = "Seconds from the start of the video.")
    Double time;

    @Option(
        names = "--step",
        paramLabel = "<n>",
        description = "Number of frames to go forward, negative to go back.")
    Integer step;

    @Option(
        names = "--at",
        paramLabel = "<start|end>",
        description = "The first or the last frame of the video.")
    String at;

    @Override
    void validate() {
      int given = 0;
      for (Object value : new Object[] {frame, time, step, at}) {
        given += value == null ? 0 : 1;
      }
      if (given != 1) {
        throw invalid("Give one of --frame, --time, --step or --at");
      }
      if (at != null && !"start".equals(at) && !"end".equals(at)) { // NON-NLS
        throw invalid("--at is start or end");
      }
      if (frame != null && frame < 1) {
        throw invalid("--frame counts from 1");
      }
      if (time != null && time < 0) {
        throw invalid("--time is 0 or more");
      }
    }

    @Override
    BooleanSupplier apply(Target target) {
      VideoPlayer p = target.player();
      VideoControls controls = target.controls();
      if (!p.canSeek()) {
        throw new IllegalStateException("This video cannot be positioned");
      }
      long frames = p.frameCount();
      long before = p.frameIndex();
      if (at != null) {
        boolean end = "end".equals(at); // NON-NLS
        if (end) {
          p.seekToEnd();
        } else {
          p.seek(0);
        }
        return end ? () -> p.frameIndex() != before || p.isAtEnd() : () -> p.position() == 0;
      }
      if (time != null) {
        long nanos = Math.round(time * SECOND);
        if (p.duration() > 0 && nanos > p.duration()) {
          throw new IllegalArgumentException(
              "--time is between 0 and " + seconds(p.duration()) + ", the length of the video");
        }
        long frameDuration = p.frameRate() > 0 ? (long) (SECOND / p.frameRate()) : 40 * MILLI;
        p.seek(nanos);
        return () -> Math.abs(p.position() - nanos) <= frameDuration;
      }
      long wanted = frame != null ? frame - 1L : before + step;
      if (frames > 0 && (wanted < 0 || wanted >= frames)) {
        throw new IllegalArgumentException(
            "The video has frames 1 to " + frames + "; frame " + (wanted + 1) + " was asked");
      }
      controls.showFrame((int) wanted + 1);
      return () -> p.frameIndex() == wanted;
    }
  }

  @Command(
      name = "set",
      description =
          "Changes how the video of a pane plays: its rate, the loop, the sound and its loudness."
              + " With no argument it reports the state unchanged. The loop, the sound and the"
              + " loudness are kept for the next videos.")
  @Since("5.0")
  static class SetVerb extends StateVerb {
    @Option(
        names = "--rate",
        paramLabel = "<number>",
        description = "0.25, 0.5, 1, 2 or 4; 1 is the pace of the video.")
    Double speed;

    @Option(
        names = "--loop",
        paramLabel = "<on|off>",
        description = "Whether the video starts again when it ends.")
    String loop;

    @Option(
        names = "--sound",
        paramLabel = "<on|off>",
        description = "Whether the sound track is heard.")
    String sound;

    @Option(
        names = "--loudness",
        paramLabel = "<n>",
        description = "Level of the sound, from 0 to 100.")
    Integer volume;

    @Override
    void validate() {
      onOff("--loop", loop); // NON-NLS
      onOff("--sound", sound); // NON-NLS
      if (volume != null && (volume < 0 || volume > 100)) {
        throw invalid("--loudness is between 0 and 100");
      }
      if (speed != null && VideoControls.rateIndex(speed) < 0) {
        throw invalid("--rate is 0.25, 0.5, 1, 2 or 4");
      }
    }

    private void onOff(String name, String value) {
      if (value != null && !"on".equals(value) && !"off".equals(value)) { // NON-NLS
        throw invalid(name + " is on or off");
      }
    }

    @Override
    BooleanSupplier apply(Target target) {
      VideoPlayer p = target.player();
      VideoControls controls = target.controls();
      if (loop != null) {
        controls.setLoop("on".equals(loop)); // NON-NLS
      }
      if (sound != null) {
        controls.setSoundOn("on".equals(sound)); // NON-NLS
      }
      if (volume != null) {
        controls.setVolumeLevel(volume);
      }
      if (speed != null) {
        controls.setSpeed(speed);
        double wanted = speed;
        return () -> p.rate() == wanted;
      }
      return null;
    }
  }

  @Command(
      name = "capture",
      description =
          "Keeps the frame shown as an image of the study: a Secondary Capture in the series of"
              + " the captures of the video, which references the video and the frame. A video"
              + " that plays stops on the frame. A frame captured before is not captured twice"
              + " (added is false).")
  @Since("5.0")
  static class Capture extends AbstractVerb {
    @Mixin View2dCommands.ViewOptions target;

    @Override
    protected void run() {
      GuiExecutor.invokeAndRethrow(
          () -> {
            Target resolved = resolve(target);
            VideoPlayer p = resolved.player();
            if (p.isPlaying()) {
              p.pause();
            }
            return null;
          });
      settle(() -> !resolve(target).player().isPlaying());
      print(
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = resolve(target);
                FrameCapture.Captured captured = ((View2d) resolved.pane().view()).captureFrame();
                if (captured == null) {
                  throw new IllegalStateException(
                      "The frame could not be captured: its number is not known");
                }
                JsonObjectBuilder json =
                    JsonUtil.createObjectBuilder()
                        .add("frame", captured.frame()) // NON-NLS
                        .add("added", captured.added()); // NON-NLS
                String series =
                    TagD.getTagValue(captured.series(), Tag.SeriesInstanceUID, String.class);
                if (series != null) {
                  json.add("series", series); // NON-NLS
                }
                String instance =
                    TagD.getTagValue(captured.image(), Tag.SOPInstanceUID, String.class);
                if (instance != null) {
                  json.add("instance", instance); // NON-NLS
                }
                return json.build().toString();
              }));
    }
  }

  @Command(
      name = "export",
      description =
          "Writes the video of a pane as a video file, the stream as it is in the DICOM object,"
              + " not decoded and not encoded again. The extension of --out is the one of the"
              + " stream (file.kind in the answer of a first call tells it): mp4, mpg, ts, m2v,"
              + " h264 or h265. With --from and --to, in seconds, only that clip is written:"
              + " from an MP4 video alone, to an .mp4 file; it begins on the key frame at or"
              + " before --from, so the answer tells the range really written. The pixels are"
              + " written as they are: a name burned in the pictures leaves with the file.")
  @Since("5.0")
  @Needs({Capability.FILE_WRITE, Capability.EXPORT_DICOM})
  static class Export extends AbstractVerb {
    @Mixin View2dCommands.ViewOptions target;

    @Option(
        names = "--out",
        required = true,
        paramLabel = "<output-path>",
        description = "The file to write, with the extension of the stream.")
    OutputPath out;

    @Option(
        names = "--from",
        paramLabel = "<number>",
        description = "Start of the clip, in seconds from the start of the video.")
    Double from;

    @Option(
        names = "--to",
        paramLabel = "<number>",
        description = "End of the clip, in seconds from the start of the video.")
    Double to;

    @Option(
        names = "--force",
        description = "Replace the file when it exists and was not written by this session.")
    boolean force;

    /** What the event thread tells of the video before the file is written off it. */
    private record Source(Path stream, String coding, long frameDuration, boolean sound) {}

    @Override
    protected void run() throws IOException {
      if ((from == null) != (to == null)) {
        throw invalid("Give --from and --to together");
      }
      if (from != null && (from < 0 || to < from)) {
        throw invalid("--from is 0 or more and --to is not before it");
      }
      Path file = out.toAbsolutePath();
      Source source =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = resolve(target);
                DicomVideoElement video = resolved.controls().getSession().video();
                if (video.getExtractFile() == null) {
                  throw new IllegalStateException("The video has no stream to write");
                }
                VideoPlayer p = resolved.controls().getSession().player();
                boolean opened = p != null && resolved.controls().getSession().isOpened();
                return new Source(
                    video.getExtractFile().toPath(),
                    resolved.controls().coding(),
                    opened && p.frameRate() > 0 ? (long) (SECOND / p.frameRate()) : 0,
                    opened && p.hasSound());
              });
      boolean clip = from != null;
      String kind = VideoExport.extension(source.stream(), source.coding());
      String wanted = clip ? "mp4" : kind; // NON-NLS
      if (clip && !"mp4".equals(kind)) { // NON-NLS
        throw new IllegalStateException(
            "A clip is cut from an MP4 video only; this one is a " + kind + " stream");
      }
      if (clip && !VideoBackends.canCutClips()) {
        throw new IllegalStateException("No video framework on this computer to cut a clip");
      }
      if (!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith("." + wanted)) {
        throw invalid("--out ends with ." + wanted + " for this video");
      }
      if (file.getParent() != null) {
        Files.createDirectories(file.getParent());
      }
      JsonObjectBuilder written =
          JsonUtil.createObjectBuilder()
              .add("path", file.toString()) // NON-NLS
              .add("kind", wanted); // NON-NLS
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      if (clip) {
        VideoBackends.Clip cut;
        boolean sound = source.sound();
        long first = Math.round(from * SECOND);
        long last = Math.round(to * SECOND);
        try {
          cut =
              VideoBackends.cutClip(
                  source.stream(), file, first, last, source.frameDuration(), sound);
        } catch (IOException e) {
          if (!sound) {
            throw e;
          }
          sound = false;
          cut =
              VideoBackends.cutClip(
                  source.stream(), file, first, last, source.frameDuration(), false);
        }
        if (cut.frames() == 0) {
          throw new IllegalStateException("No frame of the video lies in this range");
        }
        json.add(
            "clip", // NON-NLS
            JsonUtil.createObjectBuilder()
                .add("from", seconds(cut.first())) // NON-NLS
                .add("to", seconds(cut.last())) // NON-NLS
                .add("frames", cut.frames()) // NON-NLS
                .add("sound", sound)); // NON-NLS
      } else {
        VideoExport.write(source.stream(), file);
      }
      written.add("bytes", Files.size(file)); // NON-NLS
      org.weasis.core.api.command.CommandContext.current().addFile(file);
      print(json.add("file", written).build().toString()); // NON-NLS
    }
  }

  @Command(
      name = "backends",
      description =
          "What plays videos on this computer, for a support request: the video framework Weasis"
              + " found and its version, the decoders it has for each coding, the H.264 encoder"
              + " that writes the MP4 files of an export (absent when there is none), whether clips can"
              + " be cut, whether the site keeps the videos out of the views, and the external"
              + " player found (VLC) and the program that opens a video outside Weasis (opensWith; absent when"
              + " the system chooses by the type of the file).")
  @Since("5.0")
  static class Backends extends AbstractVerb {
    @Override
    protected void run() {
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      String backend = VideoBackends.available();
      json.add("system", System.getProperty("os.name", "")); // NON-NLS
      if (backend != null) {
        json.add("backend", backend); // NON-NLS
      }
      json.add("plays", backend != null) // NON-NLS
          .add("external", VideoBackends.disabledBySetting()) // NON-NLS
          .add("clips", VideoBackends.canCutClips()); // NON-NLS
      JsonObjectBuilder decoders = JsonUtil.createObjectBuilder();
      for (Map.Entry<String, List<String>> entry : VideoBackends.decoders().entrySet()) {
        JsonArrayBuilder names = JsonUtil.createArrayBuilder();
        entry.getValue().forEach(names::add);
        decoders.add(entry.getKey(), names);
      }
      json.add("decoders", decoders); // NON-NLS
      // What writes a video file: none means that MP4 is not among the formats of an export
      String encoder = VideoBackends.encoder();
      if (encoder != null) {
        json.add("encoder", encoder); // NON-NLS
      }
      ExternalPlayers.vlc(true)
          .ifPresent(vlc -> json.add("vlc", String.join(" ", vlc.command()))); // NON-NLS
      VideoSettings.externalPlayer(false)
          .ifPresent(p -> json.add("opensWith", String.join(" ", p.command()))); // NON-NLS
      print(json.build().toString());
    }
  }
}
