/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor;

import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObjectBuilder;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.Raster;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import javax.imageio.ImageIO;
import org.pf4j.Extension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.command.AbstractVerb;
import org.weasis.core.api.command.CommandExtension;
import org.weasis.core.api.command.CommandFailure;
import org.weasis.core.api.command.ImageRect;
import org.weasis.core.api.command.InputPath;
import org.weasis.core.api.command.RemoteUrl;
import org.weasis.core.api.command.Renamed;
import org.weasis.core.api.command.Since;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.explorer.model.AbstractFileModel;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.net.ClosableURLConnection;
import org.weasis.core.api.net.NetworkUtil;
import org.weasis.core.api.net.URLParameters;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.util.FileUtil;
import org.weasis.opencv.data.ImageCV;
import org.weasis.opencv.op.ImageContentHash;
import org.weasis.opencv.op.ImageConversion;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Extension
@Command(
    name = "image",
    description = "Loading and closing of plain images (non-DICOM) in the default viewer.",
    subcommands = {
      FileModel.Load.class,
      FileModel.Unload.class,
      FileModel.ListImages.class,
      FileModel.Compare.class
    })
public class FileModel extends AbstractFileModel implements CommandExtension {
  private static final Logger LOGGER = LoggerFactory.getLogger(FileModel.class);

  public static final Path IMAGE_CACHE_DIR =
      AppProperties.buildAccessibleTempDirectory(AppProperties.CACHE_NAME, "image");

  @Override
  public String getNamespace() {
    return "image"; // NON-NLS
  }

  @Override
  public Object getCommandModel() {
    return this;
  }

  private static Path getFile(String url) {
    Path outFile;
    try (ClosableURLConnection http = NetworkUtil.getUrlConnection(url, URLParameters.DEFAULT);
        InputStream in = http.getInputStream()) {
      outFile = Files.createTempFile(IMAGE_CACHE_DIR, "img_", FileUtil.getExtension(url));
      LOGGER.debug("Start to download image {} to {}.", url, outFile);
      FileUtil.writeStreamWithIOException(in, outFile);
    } catch (IOException e) {
      LOGGER.error("Dowloading image", e);
      return null;
    }
    return outFile;
  }

  /**
   * The model every image opened by the application lands in. The namespace acts on it and not on
   * the extension instance the plugin framework creates, which holds nothing.
   */
  static AbstractFileModel dataModel() {
    return ViewerPluginBuilder.DefaultDataModel;
  }

  /** The handle of a group or of a series: the value its node is registered under. */
  static String handle(MediaSeriesGroup node) {
    return String.valueOf(node.getTagValue(node.getTagID()));
  }

  @Command(
      name = "load",
      aliases = "get",
      description = "Opens images from files or URLs and returns the series it opened.")
  static class Load extends AbstractVerb {
    @Option(names = "--file", paramLabel = "<input-path>", description = "Image file to open.")
    List<InputPath> files = new ArrayList<>();

    @Option(names = "-f", hidden = true, paramLabel = "<input-path>")
    @Renamed("--file")
    void setLegacyFiles(List<InputPath> values) {
      this.files = values;
    }

    @Option(
        names = "--url",
        paramLabel = "<remote-url>",
        description = "Image URL to download and open.")
    List<RemoteUrl> urls = new ArrayList<>();

    @Option(names = "-u", hidden = true, paramLabel = "<remote-url>")
    @Renamed("--url")
    void setLegacyUrls(List<RemoteUrl> values) {
      this.urls = values;
    }

    @Override
    protected void run() {
      if (files.isEmpty() && urls.isEmpty()) {
        throw invalid("Give at least one file or URL");
      }
      print(GuiExecutor.invokeAndRethrow(this::open));
    }

    private String open() {
      AbstractFileModel dataModel = dataModel();
      dataModel.firePropertyChange(
          new ObservableEvent(ObservableEvent.BasicAction.SELECT, dataModel, null, dataModel));
      JsonArrayBuilder opened = JsonUtil.createArrayBuilder();
      JsonArrayBuilder failed = JsonUtil.createArrayBuilder();
      for (InputPath input : files) {
        Path file = input.value();
        if (Files.isRegularFile(file)) {
          openOne(file, file.toString(), opened, failed);
        } else {
          failed.add(file.toString());
        }
      }
      for (RemoteUrl url : urls) {
        Path file = getFile(url.toString());
        if (file == null) {
          failed.add(url.toString());
        } else {
          openOne(file, url.toString(), opened, failed);
        }
      }
      return JsonUtil.createObjectBuilder()
          .add("opened", opened) // NON-NLS
          .add("failed", failed) // NON-NLS
          .build()
          .toString();
    }

    private static void openOne(
        Path file, String source, JsonArrayBuilder opened, JsonArrayBuilder failed) {
      MediaSeries<MediaElement> series =
          ViewerPluginBuilder.openInDefaultViewer(file, ViewerOpenOptions.defaults());
      if (series == null) {
        failed.add(source);
        return;
      }
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("series", handle(series)) // NON-NLS
              .add("source", source) // NON-NLS
              .add("imageCount", series.size(null)); // NON-NLS
      MediaSeriesGroup group = dataModel().getParent(series, AbstractFileModel.group);
      if (group != null) {
        json.add("group", handle(group)); // NON-NLS
      }
      opened.add(json);
    }
  }

  @Command(
      name = "compare",
      description =
          "Compares two image files pixel by pixel and returns how far apart they are: the number "
              + "of pixels that differ, their share, and the largest and mean channel difference.")
  @Since("5.0")
  static class Compare extends AbstractVerb {

    @Option(
        names = "--a",
        required = true,
        paramLabel = "<input-path>",
        description = "First image.")
    @Since("5.0")
    InputPath first;

    @Option(
        names = "--b",
        required = true,
        paramLabel = "<input-path>",
        description = "Second image.")
    @Since("5.0")
    InputPath second;

    @Option(
        names = "--tolerance",
        paramLabel = "<n>",
        defaultValue = "0",
        description =
            "Channel difference below which two pixels count as equal, 0 to 255 (default: "
                + "${DEFAULT-VALUE}).")
    @Since("5.0")
    int tolerance;

    @Option(
        names = "--region",
        paramLabel = "<image-rect>",
        description = "Compares inside this rectangle of the pictures only, in their pixels.")
    @Since("5.0")
    ImageRect region;

    @Option(
        names = "--exclude",
        paramLabel = "<image-rect>",
        description =
            "Leaves this rectangle out, such as a corner whose text changes with the date or the"
                + " version; repeatable.")
    @Since("5.0")
    List<ImageRect> ignore;

    @Option(
        names = "--mask",
        paramLabel = "<input-path>",
        description =
            "A picture of the same size: only the pixels that are not black in it are compared.")
    @Since("5.0")
    InputPath mask;

    @Option(
        names = "--distance",
        description =
            "Also answers 'distance': how far apart the two pictures are by each image hash"
                + " (average, perceptual, blockMean, blockMeanOverlap, colorMoment, marrHildreth,"
                + " radialVariance), 0 for the same content and growing with the difference. It"
                + " judges a lossy picture, where a pixel count would fail; a small local defect"
                + " can leave it at 0, so the pixel count stays the strict check.")
    @Since("5.0")
    boolean distance;

    @Override
    protected void run() throws IOException {
      if (tolerance < 0 || tolerance > 255) {
        throw invalid("--tolerance is between 0 and 255");
      }
      BufferedImage a = read(first.value());
      BufferedImage b = read(second.value());
      BufferedImage only = mask == null ? null : read(mask.value());
      if (only != null && (only.getWidth() != a.getWidth() || only.getHeight() != a.getHeight())) {
        throw invalid(
            "--mask is "
                + only.getWidth()
                + " x "
                + only.getHeight()
                + ", the first image "
                + a.getWidth()
                + " x "
                + a.getHeight());
      }
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("a", first.value().toAbsolutePath().toString()) // NON-NLS
              .add("b", second.value().toAbsolutePath().toString()); // NON-NLS
      if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) {
        print(
            json.add("equal", false) // NON-NLS
                .add("sameSize", false) // NON-NLS
                .add("width", a.getWidth()) // NON-NLS
                .add("height", a.getHeight()) // NON-NLS
                .add("otherWidth", b.getWidth()) // NON-NLS
                .add("otherHeight", b.getHeight()) // NON-NLS
                // two sizes never match: a check on the difference fails instead of finding nothing
                .add("differentPixelsPercent", 100.0) // NON-NLS
                .build()
                .toString());
        return;
      }
      boolean[] compared = compared(a.getWidth(), a.getHeight(), region, ignore, only);
      long pixels = 0;
      for (boolean in : compared) {
        if (in) {
          pixels++;
        }
      }
      if (pixels == 0) {
        throw invalid("--region, --exclude and --mask leave no pixel to compare");
      }
      json.addAll(difference(a, b, tolerance, compared, pixels));
      if (distance) {
        json.add("distance", distances(a, b, compared)); // NON-NLS
      }
      print(json.build().toString());
    }

    /**
     * The distance of the two pictures by each hash of {@link ImageContentHash}, over the pixels
     * that take part: the others are black in both, and the pictures are cut to the rectangle that
     * holds the compared ones, so that a small region is not lost in a large black field.
     */
    static JsonObjectBuilder distances(BufferedImage a, BufferedImage b, boolean[] compared) {
      int width = a.getWidth();
      int height = a.getHeight();
      java.awt.Rectangle box = null;
      for (int y = 0; y < height; y++) {
        for (int x = 0; x < width; x++) {
          if (compared[y * width + x]) {
            if (box == null) {
              box = new java.awt.Rectangle(x, y, 1, 1);
            } else {
              box.add(new java.awt.Rectangle(x, y, 1, 1));
            }
          }
        }
      }
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      ImageCV left = ImageConversion.toMat(kept(a, compared, box));
      ImageCV right = ImageConversion.toMat(kept(b, compared, box));
      try {
        for (ImageContentHash hash : ImageContentHash.values()) {
          double value = hash.compare(left, right);
          // The radial variance hash answers a correlation, 1 for the same content: turned
          // round, so that every entry is a distance.
          json.add(
              DISTANCE_NAMES.get(hash),
              JsonUtil.decimal(
                  (float) (hash == ImageContentHash.RADIAL_VARIANCE ? 1.0 - value : value)));
        }
      } finally {
        left.release();
        right.release();
      }
      return json;
    }

    private static final java.util.Map<ImageContentHash, String> DISTANCE_NAMES =
        java.util.Map.of(
            ImageContentHash.AVERAGE, "average", // NON-NLS
            ImageContentHash.PHASH, "perceptual", // NON-NLS
            ImageContentHash.MARR_HILDRETH, "marrHildreth", // NON-NLS
            ImageContentHash.RADIAL_VARIANCE, "radialVariance", // NON-NLS
            ImageContentHash.BLOCK_MEAN_ZERO, "blockMean", // NON-NLS
            ImageContentHash.BLOCK_MEAN_ONE, "blockMeanOverlap", // NON-NLS
            ImageContentHash.COLOR_MOMENT, "colorMoment"); // NON-NLS

    /** The compared part of a picture as three bytes per pixel, the rest black. */
    private static BufferedImage kept(
        BufferedImage image, boolean[] compared, java.awt.Rectangle box) {
      BufferedImage out = new BufferedImage(box.width, box.height, BufferedImage.TYPE_3BYTE_BGR);
      byte[] bytes = ((DataBufferByte) out.getRaster().getDataBuffer()).getData();
      int[] pixels = pixels(image);
      int width = image.getWidth();
      int i = 0;
      for (int y = box.y; y < box.y + box.height; y++) {
        for (int x = box.x; x < box.x + box.width; x++) {
          int rgb = compared[y * width + x] ? pixels[y * width + x] : 0;
          bytes[i++] = (byte) rgb;
          bytes[i++] = (byte) (rgb >> 8);
          bytes[i++] = (byte) (rgb >> 16);
        }
      }
      return out;
    }

    /**
     * The values of {@link BufferedImage#getRGB(int, int)} row by row. The color model converts
     * each of the 256 values of an 8-bit picture once, not each pixel: a gray one is slow.
     */
    static int[] pixels(BufferedImage image) {
      int width = image.getWidth();
      int height = image.getHeight();
      ColorModel model = image.getColorModel();
      Raster raster = image.getRaster();
      if (raster.getNumBands() != 1
          || raster.getTransferType() != DataBuffer.TYPE_BYTE
          || model.getPixelSize() != 8) {
        return image.getRGB(0, 0, width, height, null, 0, width);
      }
      int[] colors = new int[256];
      for (int i = 0; i < colors.length; i++) {
        colors[i] = model.getRGB(new byte[] {(byte) i});
      }
      int[] pixels = raster.getSamples(0, 0, width, height, 0, (int[]) null);
      for (int i = 0; i < pixels.length; i++) {
        pixels[i] = colors[pixels[i]];
      }
      return pixels;
    }

    /** Which pixels take part: inside the region, outside the ignored rectangles, in the mask. */
    static boolean[] compared(
        int width, int height, ImageRect region, List<ImageRect> ignore, BufferedImage mask) {
      boolean[] in = new boolean[width * height];
      java.awt.Rectangle all = new java.awt.Rectangle(0, 0, width, height);
      java.awt.Rectangle inside =
          region == null ? all : region.toRectangle().getBounds().intersection(all);
      for (int y = Math.max(0, inside.y); y < inside.y + inside.height; y++) {
        for (int x = Math.max(0, inside.x); x < inside.x + inside.width; x++) {
          in[y * width + x] = mask == null || (mask.getRGB(x, y) & 0xFFFFFF) != 0;
        }
      }
      if (ignore != null) {
        for (ImageRect rect : ignore) {
          java.awt.Rectangle out = rect.toRectangle().getBounds().intersection(all);
          for (int y = out.y; y < out.y + out.height; y++) {
            for (int x = out.x; x < out.x + out.width; x++) {
              in[y * width + x] = false;
            }
          }
        }
      }
      return in;
    }

    /**
     * The per-pixel difference of two images of the same size, over the three colour channels and
     * the pixels that take part.
     */
    private static JsonObjectBuilder difference(
        BufferedImage a, BufferedImage b, int tolerance, boolean[] compared, long pixels) {
      long different = 0;
      long sum = 0;
      int max = 0;
      int width = a.getWidth();
      int height = a.getHeight();
      int[] leftPixels = pixels(a);
      int[] rightPixels = pixels(b);
      for (int i = 0; i < leftPixels.length; i++) {
        if (!compared[i]) {
          continue;
        }
        int left = leftPixels[i];
        int right = rightPixels[i];
        int channels =
            Math.max(
                Math.abs(((left >> 16) & 0xFF) - ((right >> 16) & 0xFF)),
                Math.max(
                    Math.abs(((left >> 8) & 0xFF) - ((right >> 8) & 0xFF)),
                    Math.abs((left & 0xFF) - (right & 0xFF))));
        sum += channels;
        max = Math.max(max, channels);
        if (channels > tolerance) {
          different++;
        }
      }
      return JsonUtil.createObjectBuilder()
          .add("equal", different == 0) // NON-NLS
          .add("sameSize", true) // NON-NLS
          .add("width", width) // NON-NLS
          .add("height", height) // NON-NLS
          .add("comparedPixels", pixels) // NON-NLS
          .add("differentPixels", different) // NON-NLS
          .add(
              "differentPixelsPercent", // NON-NLS
              JsonUtil.decimal((float) (100.0 * different / pixels)))
          .add("maxChannelDifference", max) // NON-NLS
          .add(
              "meanChannelDifference", // NON-NLS
              JsonUtil.decimal((float) ((double) sum / pixels)));
    }

    private static BufferedImage read(Path file) throws IOException {
      BufferedImage image = ImageIO.read(file.toFile());
      if (image == null) {
        throw new IllegalArgumentException("Not an image this machine can read: " + file);
      }
      return image;
    }
  }

  @Command(
      name = "list",
      description = "The groups and series of images opened in the default viewer, as JSON.")
  @Since("5.0")
  static class ListImages extends AbstractVerb {
    @Override
    protected void run() {
      print(GuiExecutor.invokeAndRethrow(ListImages::list));
    }

    private static String list() {
      AbstractFileModel dataModel = dataModel();
      JsonArrayBuilder groups = JsonUtil.createArrayBuilder();
      for (MediaSeriesGroup group : dataModel.getChildren(MediaSeriesGroupNode.rootNode)) {
        JsonArrayBuilder series = JsonUtil.createArrayBuilder();
        for (MediaSeriesGroup node : dataModel.getChildren(group)) {
          JsonObjectBuilder json = JsonUtil.createObjectBuilder().add("series", handle(node));
          if (node instanceof MediaSeries<?> media) {
            json.add("imageCount", media.size(null)); // NON-NLS
          }
          series.add(json);
        }
        groups.add(
            JsonUtil.createObjectBuilder()
                .add("group", handle(group)) // NON-NLS
                .add("series", series)); // NON-NLS
      }
      return JsonUtil.createObjectBuilder().add("groups", groups).build().toString(); // NON-NLS
    }
  }

  @Command(
      name = "unload",
      aliases = "close",
      description =
          "Closes groups or images and returns what was closed; an unknown handle closes nothing.")
  static class Unload extends AbstractVerb {
    @Option(names = "--all", description = "Close every group.")
    boolean all;

    @Option(names = "-a", hidden = true)
    @Renamed("--all")
    void setLegacyAll(boolean value) {
      this.all = value;
    }

    @Option(
        names = "--group",
        paramLabel = "<group>",
        description = "Group to close, as 'image:load' returns it.")
    List<String> groups = new ArrayList<>();

    @Option(names = "-g", hidden = true, paramLabel = "<group>")
    @Renamed("--group")
    void setLegacyGroups(List<String> values) {
      this.groups = values;
    }

    @Option(
        names = "--series",
        paramLabel = "<series>",
        description = "Series or image to close, as 'image:load' returns it.")
    List<String> series = new ArrayList<>();

    @Option(names = "-s", hidden = true, paramLabel = "<series>")
    @Renamed("--series")
    void setLegacySeries(List<String> values) {
      this.series = values;
    }

    @Override
    protected void run() {
      if (!all && groups.isEmpty() && series.isEmpty()) {
        throw invalid("Give --all or at least one group or series");
      }
      print(GuiExecutor.invokeAndRethrow(this::close));
    }

    private String close() {
      AbstractFileModel dataModel = dataModel();
      List<MediaSeriesGroup> topGroups =
          all
              ? List.copyOf(dataModel.getChildren(MediaSeriesGroupNode.rootNode))
              : resolve(
                  groups, uid -> dataModel.getHierarchyNode(MediaSeriesGroupNode.rootNode, uid));
      List<MediaSeriesGroup> seriesNodes =
          all ? List.of() : resolve(series, uid -> seriesNode(dataModel, uid));

      dataModel.firePropertyChange(
          new ObservableEvent(ObservableEvent.BasicAction.SELECT, dataModel, null, dataModel));
      JsonArrayBuilder closedGroups = JsonUtil.createArrayBuilder();
      for (MediaSeriesGroup node : topGroups) {
        closedGroups.add(handle(node));
        dataModel.removeTopGroup(node);
      }
      JsonArrayBuilder closedSeries = JsonUtil.createArrayBuilder();
      for (MediaSeriesGroup node : seriesNodes) {
        closedSeries.add(handle(node));
        dataModel.removeSeries(node);
      }
      return JsonUtil.createObjectBuilder()
          .add("groups", closedGroups) // NON-NLS
          .add("series", closedSeries) // NON-NLS
          .build()
          .toString();
    }

    /** Resolves every handle before anything is closed: an unknown one is an error. */
    private static List<MediaSeriesGroup> resolve(
        List<String> handles, Function<String, MediaSeriesGroup> lookup) {
      List<MediaSeriesGroup> nodes = new ArrayList<>();
      List<String> unknown = new ArrayList<>();
      for (String handle : handles) {
        MediaSeriesGroup node = lookup.apply(handle);
        if (node == null) {
          unknown.add(handle);
        } else {
          nodes.add(node);
        }
      }
      if (!unknown.isEmpty()) {
        throw CommandFailure.unknownHandle(
            "Nothing closed, unknown handles: " + unknown, "image:list"); // NON-NLS
      }
      return nodes;
    }

    private static MediaSeriesGroup seriesNode(AbstractFileModel dataModel, String uid) {
      for (MediaSeriesGroup topGroup : dataModel.getChildren(MediaSeriesGroupNode.rootNode)) {
        MediaSeriesGroup node = dataModel.getHierarchyNode(topGroup, uid);
        if (node != null) {
          return node;
        }
      }
      return null;
    }
  }
}
