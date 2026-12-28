/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.media.data;

import java.awt.Point;
import java.awt.image.DataBuffer;
import java.awt.image.IndexColorModel;
import java.awt.image.RenderedImage;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.opencv.core.Core.MinMaxLocResult;
import org.opencv.core.CvType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.image.ColorProfileOp;
import org.weasis.core.api.image.OpManager;
import org.weasis.core.api.image.SimpleOpManager;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.image.ZoomOp;
import org.weasis.core.api.image.cv.CvUtil;
import org.weasis.core.api.image.measure.MeasurementsAdapter;
import org.weasis.core.api.image.measure.PlaneGeometry;
import org.weasis.core.api.image.util.Unit;
import org.weasis.core.api.util.ResourceMonitor;
import org.weasis.core.api.util.SystemMemory;
import org.weasis.core.api.util.ThreadUtil;
import org.weasis.core.util.MathUtil;
import org.weasis.opencv.data.ImageCV;
import org.weasis.opencv.data.LookupTableCV;
import org.weasis.opencv.data.PlanarImage;
import org.weasis.opencv.op.ImageAnalyzer;
import org.weasis.opencv.op.ImageConversion;
import org.weasis.opencv.op.ImageTransformer;
import org.weasis.opencv.op.lut.DefaultWlPresentation;
import org.weasis.opencv.op.lut.LutShape;
import org.weasis.opencv.op.lut.WlParams;
import org.weasis.opencv.op.lut.WlPresentation;

public class ImageElement extends MediaElement {
  private static final Logger LOGGER = LoggerFactory.getLogger(ImageElement.class);

  public static final ExecutorService IMAGE_LOADER =
      ThreadUtil.newManagedImageIOThreadPool("ImageLoader");

  private static final NativeCache<ImageElement, PlanarImage> mCache =
      new NativeCache<>(SystemMemory.getNativeMemoryBudget()) {

        @Override
        protected void afterEntryRemove(ImageElement key, PlanarImage img) {
          if (key != null) {
            key.setTag(TagW.ImageCache, false);
            MediaReader<? extends MediaElement> reader = key.getMediaReader();
            if (reader != null) {
              // Close the image stream
              reader.close();
            }
          }
          if (img != null) {
            img.release();
          }
        }
      };

  protected boolean readable = true;

  protected double pixelSizeX = 1.0;
  protected double pixelSizeY = 1.0;
  protected Unit pixelSpacingUnit = Unit.PIXEL;
  protected String pixelSizeCalibrationDescription = null;
  protected boolean pixelSizeModifiedByUser = false;
  protected String pixelValueUnit = null;

  protected Double minPixelValue;
  protected Double maxPixelValue;

  public ImageElement(MediaReader<? extends MediaElement> mediaIO, Object key) {
    super(mediaIO, key);
  }

  public static int getNumberOfImagesInCache() {
    return mCache.size();
  }

  protected void findMinMaxValues(PlanarImage img, boolean exclude8bitImage)
      throws OutOfMemoryError {
    // This function can be called several times from the inner class Load.
    // Do not compute min and max it has already been done

    if (img != null && !isImageAvailable()) {
      MinMaxLocResult res = ImageAnalyzer.findRawMinMaxValues(img, exclude8bitImage);
      this.minPixelValue = res.minVal;
      this.maxPixelValue = res.maxVal;
    }
  }

  public boolean isImageAvailable() {
    return maxPixelValue != null && minPixelValue != null;
  }

  public void resetImageAvailable() {
    this.maxPixelValue = null;
    this.minPixelValue = null;
  }

  protected boolean isGrayImage(RenderedImage source) {
    // Binary images have indexColorModel
    return source.getSampleModel().getNumBands() <= 1
        && !(source.getColorModel() instanceof IndexColorModel);
  }

  public LutShape getDefaultShape(WlPresentation wlp) {
    return LutShape.LINEAR;
  }

  public double getDefaultWindow(WlPresentation wlp) {
    return getMaxValue(wlp) - getMinValue(wlp);
  }

  public double getDefaultLevel(WlPresentation wlp) {
    if (isImageAvailable()) {
      double min = getMinValue(wlp);
      return min + (getMaxValue(wlp) - min) / 2.0;
    }
    return 0.0f;
  }

  public double getMaxValue(WlPresentation wlp) {
    return getPixelMax();
  }

  public double getMinValue(WlPresentation wlp) {
    return getPixelMin();
  }

  public double getPixelMax() {
    return maxPixelValue == null ? 0.0 : maxPixelValue;
  }

  public double getPixelMin() {
    return minPixelValue == null ? 0.0 : minPixelValue;
  }

  public int getRescaleWidth(int width) {
    return (int) Math.ceil(width * getRescaleX() - 0.5);
  }

  public int getRescaleHeight(int height) {
    return (int) Math.ceil(height * getRescaleY() - 0.5);
  }

  public double getRescaleX() {
    return pixelSizeX <= pixelSizeY ? 1.0 : pixelSizeX / pixelSizeY;
  }

  public double getRescaleY() {
    return pixelSizeY <= pixelSizeX ? 1.0 : pixelSizeY / pixelSizeX;
  }

  /** Position of the image in patient space, or {@code null} when the image has none. */
  public PlaneGeometry getPlaneGeometry() {
    return null;
  }

  public double getPixelSize() {
    return Math.min(pixelSizeX, pixelSizeY);
  }

  /** Spacing between the centers of two adjacent columns, in {@link #getPixelSpacingUnit()}. */
  public double getPixelSizeX() {
    return pixelSizeX;
  }

  /** Spacing between the centers of two adjacent rows, in {@link #getPixelSpacingUnit()}. */
  public double getPixelSizeY() {
    return pixelSizeY;
  }

  /**
   * Sets the pixel size, its unit and its origin back to what the image itself provides; without
   * such information the image is measured in pixels.
   */
  public void initPixelConfiguration() {
    this.pixelSizeX = 1.0;
    this.pixelSizeY = 1.0;
    this.pixelSpacingUnit = Unit.PIXEL;
    this.pixelSizeCalibrationDescription = null;
    this.pixelSizeModifiedByUser = false;
  }

  /**
   * Whether the image has a pixel spacing of its own, the one {@link #initPixelConfiguration()}
   * gives. The configuration in use is left as it is.
   */
  public boolean hasOwnPixelSpacing() {
    double sizeX = pixelSizeX;
    double sizeY = pixelSizeY;
    Unit unit = pixelSpacingUnit;
    String description = pixelSizeCalibrationDescription;
    boolean byUser = pixelSizeModifiedByUser;
    try {
      initPixelConfiguration();
      return pixelSpacingUnit != null && pixelSpacingUnit != Unit.PIXEL;
    } finally {
      pixelSizeX = sizeX;
      pixelSizeY = sizeY;
      pixelSpacingUnit = unit;
      pixelSizeCalibrationDescription = description;
      pixelSizeModifiedByUser = byUser;
    }
  }

  /**
   * Drops every calibration: the measurements are in pixels. The shape of the pixels of the image
   * is kept, so an image of non-square pixels is still shown stretched.
   */
  public void setPixelUnits() {
    initPixelConfiguration();
    double sizeX = pixelSizeX;
    double sizeY = pixelSizeY;
    if (MathUtil.isEqual(sizeX, sizeY)) {
      setPixelSize(1.0, 1.0);
    } else if (sizeX < sizeY) {
      setPixelSize(1.0, sizeY / sizeX);
    } else {
      setPixelSize(sizeX / sizeY, 1.0);
    }
    pixelSpacingUnit = Unit.PIXEL;
    pixelSizeCalibrationDescription = null;
    pixelSizeModifiedByUser = false;
  }

  public void setPixelSize(double pixelSize) {
    if (MathUtil.isEqual(pixelSizeX, pixelSizeY)) {
      setPixelSize(pixelSize, pixelSize);
    } else if (pixelSizeX < pixelSizeY) {
      setPixelSize(pixelSize, (pixelSizeY / pixelSizeX) * pixelSize);
    } else {
      setPixelSize((pixelSizeX / pixelSizeY) * pixelSize, pixelSize);
    }
  }

  public void setPixelSize(double pixelSizeX, double pixelSizeY) {
    /*
     * Image is always displayed with a 1/1 aspect ratio, otherwise it becomes very difficult
     * (even impossible) to handle measurement tools. When the ratio is not 1/1, the image is
     * stretched. The smallest ratio keeps the pixel size and the largest one is downscaled.
     */
    this.pixelSizeX = pixelSizeX <= 0.0 ? 1.0 : pixelSizeX;
    this.pixelSizeY = pixelSizeY <= 0.0 ? 1.0 : pixelSizeY;
  }

  public ZoomOp getRectifyAspectRatioZoomOp() {
    // Rectify non-square pixel image in the first operation
    if (MathUtil.isDifferent(pixelSizeX, pixelSizeY)) {
      ZoomOp node = new ZoomOp();
      node.setName("rectifyAspectRatio");
      node.setParam(ZoomOp.P_RATIO_X, getRescaleX());
      node.setParam(ZoomOp.P_RATIO_Y, getRescaleY());
      return node;
    }
    return null;
  }

  public void setPixelValueUnit(String pixelValueUnit) {
    this.pixelValueUnit = pixelValueUnit;
  }

  public Unit getPixelSpacingUnit() {
    return pixelSpacingUnit;
  }

  public void setPixelSpacingUnit(Unit pixelSpacingUnit) {
    this.pixelSpacingUnit = pixelSpacingUnit;
  }

  public String getPixelValueUnit() {
    return pixelValueUnit;
  }

  public String getPixelSizeCalibrationDescription() {
    return pixelSizeCalibrationDescription;
  }

  public void setPixelSizeCalibrationDescription(String pixelSizeCalibrationDescription) {
    this.pixelSizeCalibrationDescription = pixelSizeCalibrationDescription;
  }

  /**
   * Where the pixel spacing the measurements use comes from: the user's calibration, a header the
   * subclass names, or null without a spacing (pixels). The DICOM image names the attribute.
   */
  public org.weasis.core.api.provenance.Provenance calibrationProvenance() {
    if (pixelSizeModifiedByUser) {
      return org.weasis.core.api.provenance.Provenance.user(
          "calibration", "pixel spacing set by the user on a known distance"); // NON-NLS
    }
    if (pixelSpacingUnit == null || pixelSpacingUnit == Unit.PIXEL) {
      return null;
    }
    return org.weasis.core.api.provenance.Provenance.header(
        "pixel-spacing", pixelSizeCalibrationDescription); // NON-NLS
  }

  public boolean isPixelSizeModifiedByUser() {
    return pixelSizeModifiedByUser;
  }

  public void setPixelSizeModifiedByUser(boolean pixelSizeModifiedByUser) {
    this.pixelSizeModifiedByUser = pixelSizeModifiedByUser;
  }

  public Number pixelToRealValue(Number pixelValue, WlPresentation wlp) {
    return pixelValue;
  }

  public LookupTableCV getVOILookup(WlParams wl) {
    return null;
  }

  public MeasurementsAdapter getMeasurementAdapter(Unit displayUnit, Point offset) {
    Unit unit = displayUnit;
    if (unit == null || pixelSpacingUnit == null || pixelSpacingUnit.equals(Unit.PIXEL)) {
      unit = Unit.PIXEL;
    }

    double unitRatio;
    if (unit.equals(Unit.PIXEL)) {
      unitRatio = 1.0;
    } else {
      unitRatio = getPixelSize() * unit.getConversionRatio(pixelSpacingUnit.getFactorToMeters());
    }
    int offsetx = offset == null ? 0 : -offset.x;
    int offsety = offset == null ? 0 : -offset.y;
    return new MeasurementsAdapter(unitRatio, offsetx, offsety, false, 0, unit.getAbbreviation());
  }

  public boolean isImageInCache() {
    return mCache.get(this) != null;
  }

  public void removeImageFromCache() {
    mCache.remove(this);
  }

  /**
   * Pins this image in the memory cache so it cannot be evicted while displayed in a viewport. Each
   * call must be balanced by a call to {@link #unpinFromCache()}.
   */
  public void pinInCache() {
    mCache.pin(this);
  }

  /** Releases a pin acquired with {@link #pinInCache()}. */
  public void unpinFromCache() {
    mCache.unpin(this);
  }

  /** {@code true} while at least one holder pinned this image with {@link #pinInCache()}. */
  public boolean isPinnedInCache() {
    return mCache.isPinned(this);
  }

  public boolean hasSameSize(ImageElement image) {
    if (image != null) {
      PlanarImage img = getImage();
      PlanarImage img2 = image.getImage();
      return img != null
          && img2 != null
          && getRescaleWidth(img.width()) == image.getRescaleWidth(img2.width())
          && getRescaleHeight(img.height()) == image.getRescaleHeight(img2.height());
    }
    return false;
  }

  /** Loads the original image. Must load and return the original image. */
  protected PlanarImage loadImage() throws Exception {
    return mediaIO.getImageFragment(this);
  }

  public PlanarImage getRenderedImage(final PlanarImage imageSource) {
    return getRenderedImage(imageSource, null);
  }

  /**
   * @param imageSource is the RenderedImage upon which transformation is done
   * @param params rendering parameters
   * @return PlanarImage
   */
  public PlanarImage getRenderedImage(final PlanarImage imageSource, Map<String, Object> params) {
    if (imageSource == null) {
      return null;
    }

    Double window = (params == null) ? null : (Double) params.get(ActionW.WINDOW.cmd());
    Double level = (params == null) ? null : (Double) params.get(ActionW.LEVEL.cmd());
    Boolean pixelPadding =
        (params == null) ? null : (Boolean) params.get(ActionW.IMAGE_PIX_PADDING.cmd());

    pixelPadding = (pixelPadding == null) ? Boolean.TRUE : pixelPadding;
    DefaultWlPresentation pr = new DefaultWlPresentation(null, pixelPadding);
    window = (window == null) ? getDefaultWindow(pr) : window;
    level = (level == null) ? getDefaultLevel(pr) : level;

    if (params != null && imageSource.channels() == 1) {
      // A map anchored to physical values is indexed over its own range, whatever the window
      if (params.get(WindowOp.P_OUTPUT_RANGE) instanceof WindowOp.OutputRange range) {
        window = range.window();
        level = range.level();
      }
      if (params.get(WindowOp.P_OUTPUT_BITS) instanceof Integer bits && bits > 8) {
        return getDefaultRenderedImage(this, imageSource, window, level, bits);
      }
    }
    return getDefaultRenderedImage(this, imageSource, window, level, pixelPadding);
  }

  /**
   * Window/level of a single-channel source to a 16-bit index image over {@code [0, 2^bits - 1]},
   * the input of a wide {@link org.weasis.core.api.image.PseudoColorOp}. Not for DICOM images.
   */
  public static PlanarImage getDefaultRenderedImage(
      ImageElement image, PlanarImage source, double window, double level, int bits) {
    if (image == null || source == null) {
      return null;
    }
    double maxOut = (1 << Math.clamp(bits, 9, 16)) - 1.0;
    double low = level - window / 2.0;
    double high = level + window / 2.0;
    double range = Math.max(high - low, 1.0);
    double slope = maxOut / range;
    double yInt = maxOut - slope * high;
    ImageCV result = new ImageCV();
    source.toMat().convertTo(result, CvType.CV_16U, slope, yInt);
    return result;
  }

  /**
   * Apply window/level to the image source. Note: this method cannot be used with a
   * DicomImageElement as image parameter.
   */
  public static PlanarImage getDefaultRenderedImage(
      ImageElement image, PlanarImage source, double window, double level, boolean pixelPadding) {
    if (image == null || source == null) {
      return null;
    }

    if (ImageConversion.convertToDataType(source.type()) == DataBuffer.TYPE_BYTE
        && MathUtil.isEqual(window, 255.0)
        && (MathUtil.isEqual(level, 127.5) || MathUtil.isEqual(level, 127.0))) {
      return source;
    }

    double low = level - window / 2.0;
    double high = level + window / 2.0;
    // use a lookup table for rescaling
    double range = high - low;
    if (range < 1.0) {
      range = 1.0;
    }

    double slope = 255.0 / range;
    double yInt = 255.0 - slope * high;

    return ImageTransformer.rescaleToByte(source.toMat(), slope, yInt);
  }

  public SimpleOpManager buildSimpleOpManager(
      boolean img16, boolean padding, boolean shutter, boolean overlay, double ratio) {
    return buildSimpleOpManager(img16, padding, ratio);
  }

  public SimpleOpManager buildSimpleOpManager(boolean img16, boolean padding, double ratio) {
    SimpleOpManager manager = new SimpleOpManager();
    PlanarImage image = getImage(null);
    if (image != null) {
      if (img16) {
        if (CvType.depth(image.type()) == CvType.CV_16S) {
          ImageCV dstImg = new ImageCV();
          image.toImageCV().convertTo(dstImg, CvType.CV_16UC(image.channels()), 1.0, 32768);
          image = dstImg;
        }
      } else {
        manager.addImageOperationAction(new WindowOp());
        manager.setParamValue(WindowOp.OP_NAME, WindowOp.P_IMAGE_ELEMENT, this);
        manager.setParamValue(WindowOp.OP_NAME, ActionW.IMAGE_PIX_PADDING.cmd(), padding);
      }
      manager.addImageOperationAction(buildZoomOp(ratio));
      manager.addImageOperationAction(ColorProfileOp.toSrgb(this));
      manager.setFirstNode(image);
    }
    return manager;
  }

  protected ZoomOp buildZoomOp(double ratio) {
    ZoomOp node = new ZoomOp();
    node.setParam(ZoomOp.P_RATIO_X, getRescaleX() * ratio);
    node.setParam(ZoomOp.P_RATIO_Y, getRescaleY() * ratio);
    node.setParam(ZoomOp.P_INTERPOLATION, ZoomOp.Interpolation.BICUBIC);
    return node;
  }

  public static PlanarImage getDefaultRenderedImage(
      ImageElement image, PlanarImage source, WlParams wl) {
    return getDefaultRenderedImage(
        image, source, image.getDefaultWindow(wl), image.getDefaultLevel(wl), true);
  }

  /** Returns the full size, original image. Returns null if the image is not loaded. */
  public PlanarImage getImage(OpManager manager) {
    return getImage(manager, true);
  }

  @Override
  public String toString() {
    URI uri = getMediaURI();
    if (uri == null) {
      return "Memory image"; // NON-NLS
    }
    return uri.toString();
  }

  public synchronized PlanarImage getImage(OpManager manager, boolean findMinMax) {
    try {
      return getCacheImage(startImageLoading(), manager, findMinMax, true);
    } catch (OutOfMemoryError e1) {
      ResourceMonitor.getInstance().recordOutOfMemory();
      mCache.expungeStaleEntries();
      CvUtil.runGarbageCollectorAndWait(100);

      try {
        return getCacheImage(startImageLoading(), manager, findMinMax, true);
      } catch (OutOfMemoryError e) {
        LOGGER.warn("Reading image data: {}", this, e1);
      }
      return null;
    }
  }

  private PlanarImage getCacheImage(
      PlanarImage cacheImage, OpManager manager, boolean findMinMax, boolean reloadIfReleased) {
    if (reloadIfReleased && isBufferReleased(cacheImage)) {
      // The native buffer was released by a concurrent cache eviction (memory pressure). Returning
      // it would blank the displayed frame, so drop the stale entry and decode again, once.
      LOGGER.warn("Image buffer released during concurrent access, reloading: {}", this);
      mCache.remove(this);
      return getCacheImage(startImageLoading(), manager, findMinMax, false);
    }
    if (findMinMax) {
      try {
        findMinMaxValues(cacheImage, true);
      } catch (Exception e) {
        mCache.remove(this);
        if (isBufferReleased(cacheImage)) {
          // Released again while computing: keep the element readable so the next access decodes
          // it instead of blanking it permanently.
          LOGGER.warn("Image buffer released during concurrent access: {}", this);
        } else {
          readable = false;
          LOGGER.error("Cannot read image: {}", this, e);
        }
      }
    }
    if (manager != null && cacheImage != null) {
      PlanarImage img = manager.getLastNodeOutputImage().orElse(null);
      if (manager.getFirstNodeInputImage().orElse(null) != cacheImage || manager.needProcessing()) {
        manager.setFirstNode(cacheImage);
        img = manager.process().orElse(null);
        // Compute again the min/max with the manager (preprocessing)
        resetImageAvailable();
        findMinMaxValues(img, true);
      }

      if (img != null) {
        return img;
      }
    }
    return cacheImage;
  }

  /** An image whose native buffer has been freed by a concurrent eviction has no dimension. */
  private static boolean isBufferReleased(PlanarImage image) {
    return image != null && image.width() <= 0;
  }

  public PlanarImage getImage() {
    return getImage(null);
  }

  private PlanarImage startImageLoading() throws OutOfMemoryError {
    PlanarImage cacheImage;
    if ((cacheImage = mCache.get(this)) == null && readable && setAsLoading()) {
      LOGGER.debug("Asking for reading image: {}", this);
      Load ref = new Load();
      Future<PlanarImage> future = IMAGE_LOADER.submit(ref);
      PlanarImage img = null;
      try {
        img = future.get(45, TimeUnit.SECONDS);
      } catch (InterruptedException | TimeoutException e) {
        // Re-assert the thread's interrupted status
        Thread.currentThread().interrupt();
        // We don't need the result, so cancel the task too
        future.cancel(true);
      } catch (ExecutionException e) {
        if (e.getCause() instanceof OutOfMemoryError memoryError) {
          setAsLoaded();
          throw memoryError;
        } else {
          readable = false;
          LOGGER.error("Cannot read pixel data!: {}", this, e);
        }
      }
      if (img != null) {
        readable = img.width() > 0;
        if (readable) {
          mCache.put(this, img);
          ResourceMonitor.getInstance().recordImageLoaded(img.physicalBytes());
          cacheImage = img;
          this.setTag(TagW.ImageCache, true);
        } else {
          LOGGER.error("Cannot read pixel data, the decoded image is empty: {}", this);
        }
      }
      setAsLoaded();
    }
    return cacheImage;
  }

  public boolean isReadable() {
    return readable;
  }

  class Load implements Callable<PlanarImage> {

    @Override
    public PlanarImage call() throws Exception {
      return loadImage();
    }
  }
}
