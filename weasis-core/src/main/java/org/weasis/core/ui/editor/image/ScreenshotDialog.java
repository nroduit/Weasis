/*
 * Copyright (c) 2009-2018 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image;

import static org.weasis.core.api.gui.Insertable.BLOCK_SEPARATOR;
import static org.weasis.core.api.gui.Insertable.ITEM_SEPARATOR;
import static org.weasis.core.api.gui.Insertable.ITEM_SEPARATOR_LARGE;
import static org.weasis.core.api.gui.Insertable.ITEM_SEPARATOR_SMALL;

import com.formdev.flatlaf.util.SystemFileChooser;
import com.formdev.flatlaf.util.SystemFileChooser.FileNameExtensionFilter;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.awt.image.RenderedImage;
import java.io.File;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.WindowConstants;
import net.miginfocom.swing.MigLayout;
import org.opencv.core.MatOfInt;
import org.opencv.imgcodecs.Imgcodecs;
import org.weasis.core.Messages;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.image.OpManager;
import org.weasis.core.api.image.SimpleOpManager;
import org.weasis.core.api.image.ZoomOp;
import org.weasis.core.api.image.color.IccImageFiles;
import org.weasis.core.api.image.color.IccProfile;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MaskingProfile;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.ui.editor.image.export.CaptureFileName;
import org.weasis.core.ui.editor.image.export.CaptureScope;
import org.weasis.core.ui.editor.image.export.FrameGrabber;
import org.weasis.core.ui.util.ColorLayerUI;
import org.weasis.core.ui.util.DisplayProfileSelector;
import org.weasis.core.ui.util.MaskingProfileSelector;
import org.weasis.core.util.StringUtil;
import org.weasis.opencv.data.PlanarImage;
import org.weasis.opencv.op.ImageConversion;
import org.weasis.opencv.op.ImageIOHandler;

/**
 * One image of the selected view, of the whole layout or of the application window. The view can
 * also be exported as its original image, without the display pipeline. A layout or window capture
 * runs once the dialog is closed and its shade has faded, so neither shows in the image.
 */
public class ScreenshotDialog<I extends ImageElement> extends JDialog {
  public static final String P_LAST_DIR = "screenshot.last.dir";
  static final String DICOM = "DICOM"; // NON-NLS

  public enum Format {
    JPEG("JPEG Lossy", "jpg"), // NON-NLS
    JPEG_XL("JPEG XL", "jxl"), // NON-NLS
    PNG("PNG", "png"),
    TIFF("TIFF", "tif"),
    JP2("JPEG 2000", "jp2"); // NON-NLS

    private final String title;
    private final String extension;

    Format(String title, String extension) {
      this.title = title;
      this.extension = extension;
    }

    @Override
    public String toString() {
      return title;
    }

    public String getTitle() {
      return title;
    }

    public String getExtension() {
      return extension;
    }
  }

  private final ViewCanvas<I> viewCanvas;
  private final transient ImageViewerPlugin<?> container;
  private final JComboBox<CaptureScope> scopeCombo;
  private final ButtonGroup buttonGroup = new ButtonGroup();
  private final JRadioButton viewRadio = new JRadioButton(Messages.getString("current.view"));
  private final JRadioButton imageRadio = new JRadioButton(Messages.getString("original.image"));
  private final JCheckBox paddingCheckBox =
      new JCheckBox(DICOM + StringUtil.SPACE + ActionW.IMAGE_PIX_PADDING.getTitle(), true);
  private final JCheckBox overlayCheckBox =
      new JCheckBox(Messages.getString("ScreenshotDialog.overlay"), true);
  private final JCheckBox shutterCheckBox =
      new JCheckBox(Messages.getString("ScreenshotDialog.shutter"), true);
  private final JCheckBox preservePixelCheckBox =
      new JCheckBox(Messages.format("ScreenshotDialog.preserve_depth", Format.JPEG.title), false);

  private final MaskingProfileSelector maskingProfile =
      MaskingProfileSelector.withDefault(MaskingProfile.DISPLAY_ID);
  private final DisplayProfileSelector displayProfile;
  private final JLabel labelSize = new JLabel(Bundles.field(Messages.common("size") + " (%)"));
  private final JSpinner spinner = new JSpinner();
  private final JLabel labelSizePix = new JLabel();
  private JComponent viewOptions;
  private JComponent imageOptions;
  private JComponent displayRow;
  private transient Runnable deferredCapture;

  public ScreenshotDialog(Window parent, String title, ViewCanvas<I> viewCanvas) {
    this(parent, title, viewCanvas, null);
  }

  public ScreenshotDialog(
      Window parent, String title, ViewCanvas<I> viewCanvas, ImageViewerPlugin<?> container) {
    super(parent, title, ModalityType.APPLICATION_MODAL);
    setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
    spinner.setModel(new SpinnerNumberModel(100, 5, 200, 5));
    spinner
        .getModel()
        .addChangeListener(
            e -> setImageSize((Integer) ((SpinnerNumberModel) e.getSource()).getValue()));
    this.viewCanvas = Objects.requireNonNull(viewCanvas);
    this.container = container;
    this.scopeCombo = new JComboBox<>(CaptureScope.available(viewCanvas, container));
    this.displayProfile = new DisplayProfileSelector(() -> viewCanvas);
    initComponents();
    pack();
  }

  private void setImageSize(int val) {
    I imageElement = viewCanvas.getImage();
    PlanarImage image = imageElement == null ? null : imageElement.getImage(null);
    if (image != null) {
      float ratio = val / 100f;
      labelSizePix.setText(
          String.format(
              "(%dx%d px)", // NON-NLS
              Math.round(image.width() * ratio), Math.round(image.height() * ratio)));
    }
  }

  private void initComponents() {
    JPanel panel = GuiUtils.getVerticalBoxLayoutPanel();
    panel.setBorder(GuiUtils.getEmptyBorder(BLOCK_SEPARATOR));

    buttonGroup.add(viewRadio);
    buttonGroup.add(imageRadio);
    viewRadio.setSelected(true);
    setImageRadioAction(false);

    viewRadio.addActionListener(e -> setImageRadioAction(false));
    imageRadio.addActionListener(e -> setImageRadioAction(true));

    setImageSize(100);
    boolean dicom = viewCanvas.getPanner() == null;
    scopeCombo.setSelectedItem(CaptureScope.VIEW);
    scopeCombo.addActionListener(_ -> updateScope());
    JLabel scopeLabel = new JLabel(Bundles.field(Messages.getString("capture.scope")));
    scopeLabel.setLabelFor(scopeCombo);
    panel.add(
        GuiUtils.getFlowLayoutPanel(
            FlowLayout.LEADING,
            0,
            ITEM_SEPARATOR_SMALL,
            scopeLabel,
            GuiUtils.boxHorizontalStrut(ITEM_SEPARATOR),
            scopeCombo));
    if (isView2d()) {
      panel.add(
          GuiUtils.getFlowLayoutPanel(FlowLayout.LEADING, 0, ITEM_SEPARATOR_SMALL, viewRadio));
      viewOptions = GuiUtils.getHorizontalBoxLayoutPanel(buildViewPanel(dicom));
      panel.add(viewOptions);
      panel.add(
          GuiUtils.getFlowLayoutPanel(FlowLayout.LEADING, 0, ITEM_SEPARATOR_SMALL, imageRadio));
      imageOptions = GuiUtils.getHorizontalBoxLayoutPanel(buildImagePanel(dicom));
      panel.add(imageOptions);
    } else {
      // A rendered view (3D) has no original image to export: only the view as displayed
      panel.add(GuiUtils.getHorizontalBoxLayoutPanel(buildViewPanel(dicom)));
    }

    JButton clipButton = new JButton(Messages.getString("clipboard"));
    clipButton.addActionListener(
        e -> {
          if (!isViewScope()) {
            captureAfterClose(
                captured ->
                    Toolkit.getDefaultToolkit()
                        .getSystemClipboard()
                        .setContents(ViewTransferHandler.transferable(captured), null));
          } else if (!isView2d()) {
            BufferedImage captured = captureDisplayed();
            if (captured != null) {
              Toolkit.getDefaultToolkit()
                  .getSystemClipboard()
                  .setContents(ViewTransferHandler.transferable(captured), null);
            }
          } else if (viewRadio.isSelected()) {
            ViewTransferHandler imageTransferHandler =
                new ViewTransferHandler(displayProfile.getSelection().apply(viewCanvas));
            maskingProfile.runMaskedAction(
                () ->
                    imageTransferHandler.exportToClipboard(
                        viewCanvas.getJComponent(),
                        Toolkit.getDefaultToolkit().getSystemClipboard(),
                        TransferHandler.COPY));
          } else {
            I img = viewCanvas.getImage();
            if (img != null) {
              double ratio = (Integer) spinner.getValue() / 100.0;
              SimpleOpManager manager =
                  img.buildSimpleOpManager(
                      preservePixelCheckBox.isSelected(),
                      paddingCheckBox.isSelected(),
                      shutterCheckBox.isSelected(),
                      overlayCheckBox.isSelected(),
                      ratio);
              addViewRedaction(manager);
              ImageTransferHandler imageTransferHandler = new ImageTransferHandler(manager);
              imageTransferHandler.exportToClipboard(
                  viewCanvas.getJComponent(),
                  Toolkit.getDefaultToolkit().getSystemClipboard(),
                  TransferHandler.COPY);
            }
          }
        });
    JButton saveButton = new JButton(Messages.common("save"));
    saveButton.addActionListener(
        e -> {
          boolean mustBeReleased = false;
          PlanarImage result = null;
          // What is painted holds the values sent to the display; a rendered export is sRGB
          IccProfile profile = null;
          if (!isViewScope() || !isView2d() || viewRadio.isSelected()) {
            profile =
                IccImageFiles.displayedProfile(DisplayColor.screenId(viewCanvas.getJComponent()))
                    .orElse(null);
          }
          if (!isViewScope()) {
            IccProfile displayed = profile;
            captureAfterClose(
                captured -> saveImageFile(ImageConversion.toMat(captured), false, displayed));
            return;
          } else if (!isView2d()) {
            BufferedImage captured = captureDisplayed();
            result = captured == null ? null : ImageConversion.toMat(captured);
          } else if (viewRadio.isSelected()) {
            if (viewCanvas instanceof DefaultView2d<I> view2DPane) {
              RenderedImage imgP =
                  maskingProfile.runMasked(
                      () ->
                          ViewTransferHandler.createComponentImage(
                              view2DPane, displayProfile.getSelection().apply(view2DPane)));
              result = ImageConversion.toMat(imgP);
            }
          } else {
            I img = viewCanvas.getImage();
            if (img != null) {
              double ratio = (Integer) spinner.getValue() / 100.0;
              SimpleOpManager manager =
                  img.buildSimpleOpManager(
                      preservePixelCheckBox.isSelected(),
                      paddingCheckBox.isSelected(),
                      shutterCheckBox.isSelected(),
                      overlayCheckBox.isSelected(),
                      ratio);
              addViewRedaction(manager);
              Optional<PlanarImage> inputImage = manager.getFirstNodeInputImage();
              if (inputImage.isPresent()) {
                Optional<PlanarImage> rimage = manager.process();
                if (rimage.isEmpty()) {
                  rimage = inputImage;
                }
                mustBeReleased = !Objects.equals(rimage, inputImage);
                result = rimage.orElse(null);
              }
            }
          }
          saveImageFile(result, mustBeReleased, profile);
        });

    panel.add(
        GuiUtils.getFlowLayoutPanel(
            FlowLayout.LEADING,
            0,
            ITEM_SEPARATOR_SMALL,
            MaskingProfileSelector.createReviewWarning(
                viewCanvas.getImage(), viewCanvas.getSeries())));

    getRootPane().setDefaultButton(saveButton);
    saveButton.addActionListener(evt -> doClose());
    panel.add(
        GuiUtils.getFlowLayoutPanel(
            FlowLayout.TRAILING,
            BLOCK_SEPARATOR,
            ITEM_SEPARATOR_LARGE,
            GuiUtils.createHelpButton("share-export/capture/#screenshot"), // NON-NLS
            saveButton,
            clipButton));
    panel.add(GuiUtils.boxYLastElement(ITEM_SEPARATOR));

    this.setContentPane(panel);
    updateScope();
  }

  private CaptureScope getScope() {
    return (CaptureScope) scopeCombo.getSelectedItem();
  }

  private boolean isViewScope() {
    return getScope() == CaptureScope.VIEW;
  }

  /** A layout or the window is only captured as displayed: the original image does not apply. */
  private void updateScope() {
    boolean view = isViewScope();
    if (!view) {
      viewRadio.setSelected(true);
    }
    viewRadio.setVisible(view);
    imageRadio.setVisible(view);
    if (displayRow != null) {
      displayRow.setVisible(view);
    }
    setImageRadioAction(view && imageRadio.isSelected());
  }

  /**
   * Closes the dialog and leaves the capture to {@link #showDialog}, which runs it once the shade
   * over the window has faded.
   */
  private void captureAfterClose(Consumer<BufferedImage> target) {
    CaptureScope scope = getScope();
    MaskingProfile profile = maskingProfile.getSelectedProfile();
    deferredCapture =
        () -> {
          FrameGrabber grabber = new FrameGrabber(scope, viewCanvas, container, profile, 1.0);
          grabber.prepare();
          BufferedImage captured;
          try {
            captured = grabber.grab();
          } finally {
            grabber.release();
          }
          if (captured != null) {
            target.accept(captured);
          }
        };
    doClose();
  }

  /**
   * The original image skips the view pipeline, so the redaction regions burned by the view are
   * copied in, before the zoom that would move them out of image coordinates.
   */
  private void addViewRedaction(SimpleOpManager manager) {
    viewCanvas
        .getDisplayOpManager()
        .getNode(OpManager.REDACTION_OP_NAME)
        .ifPresent(
            node ->
                manager.addImageOperationAction(
                    node.copy(),
                    SimpleOpManager.Position.BEFORE,
                    manager.getNode(ZoomOp.OP_NAME).orElse(null)));
  }

  private boolean isView2d() {
    return viewCanvas instanceof DefaultView2d<?>;
  }

  /**
   * Paints a view that cannot be re-rendered off-screen, under the selected masking and display
   * profiles.
   */
  private BufferedImage captureDisplayed() {
    FrameGrabber grabber =
        new FrameGrabber(
            CaptureScope.VIEW, viewCanvas, null, maskingProfile.getSelectedProfile(), 1.0);
    grabber.setDisplayProfile(displayProfile.getSelection());
    return grabber.grab();
  }

  private void saveImageFile(PlanarImage image, boolean mustBeReleased, IccProfile profile) {
    if (image != null) {
      WProperties localPersistence = GuiUtils.getUICore().getLocalPersistence();
      String targetDirectoryPath = localPersistence.getProperty(P_LAST_DIR, "");
      SystemFileChooser fileChooser = new SystemFileChooser(targetDirectoryPath);
      fileChooser.setFileSelectionMode(SystemFileChooser.FILES_ONLY);
      fileChooser.setAcceptAllFileFilterUsed(false);
      FileNameExtensionFilter filter =
          new FileNameExtensionFilter(Format.PNG.title, Format.PNG.extension);
      fileChooser.addChoosableFileFilter(
          new FileNameExtensionFilter(Format.JP2.title, Format.JP2.extension));
      fileChooser.addChoosableFileFilter(
          new FileNameExtensionFilter(Format.JPEG.title, Format.JPEG.extension));
      fileChooser.addChoosableFileFilter(
          new FileNameExtensionFilter(Format.JPEG_XL.title, Format.JPEG_XL.extension));
      fileChooser.addChoosableFileFilter(filter);
      fileChooser.addChoosableFileFilter(
          new FileNameExtensionFilter(Format.TIFF.title, Format.TIFF.extension));
      fileChooser.setFileFilter(filter);
      // Without an extension, the one of the chosen filter is appended below
      fileChooser.setSelectedFile(new File(CaptureFileName.of("screenshot"))); // NON-NLS

      if (fileChooser.showSaveDialog(WinUtil.getValidComponent(viewCanvas.getJComponent()))
              == SystemFileChooser.APPROVE_OPTION
          && fileChooser.getSelectedFile() != null) {
        File file = fileChooser.getSelectedFile();
        filter = (FileNameExtensionFilter) fileChooser.getFileFilter();
        String extension = filter == null ? Format.PNG.extension : filter.getExtensions()[0];
        String extFile = "." + extension;
        String filename =
            file.getName().endsWith(extFile) ? file.getPath() : file.getPath() + extFile;

        File destinationFile = new File(filename);
        if (profile != null && IccImageFiles.canEmbed(destinationFile.toPath(), profile)) {
          MatOfInt map =
              Format.PNG.extension.equals(extension)
                  ? new MatOfInt(Imgcodecs.IMWRITE_PNG_COMPRESSION, 6)
                  : new MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, 90);
          IccImageFiles.write(image.toMat(), destinationFile.toPath(), map, profile);
        } else if (Format.PNG.extension.equals(extension)) {
          ImageIOHandler.writePNG(image.toMat(), destinationFile.toPath());
        } else {
          MatOfInt map = new MatOfInt();
          if (Format.JPEG.extension.equals(extension)) {
            map.fromArray(Imgcodecs.IMWRITE_JPEG_QUALITY, 90);
          } else if (Format.JPEG_XL.extension.equals(extension)) {
            int quality = preservePixelCheckBox.isSelected() ? 100 : 90;
            map.fromArray(Imgcodecs.IMWRITE_JPEGXL_QUALITY, quality);
          }
          ImageIOHandler.writeImage(image.toMat(), destinationFile.toPath(), map);
        }
        if (mustBeReleased) {
          ImageConversion.releasePlanarImage(image);
        }
        if (destinationFile.canRead()) {
          localPersistence.setProperty(P_LAST_DIR, destinationFile.getParentFile().getPath());
        }
      }
    }
  }

  /** Shows the options of the choice made: those of the view, or those of the original image. */
  private void setImageRadioAction(boolean original) {
    if (viewOptions != null && imageOptions != null) {
      viewOptions.setVisible(!original);
      imageOptions.setVisible(original);
    }
    if (isShowing()) {
      pack();
    }
  }

  private JPanel buildViewPanel(boolean dicom) {
    JPanel dataPanel = new JPanel();
    dataPanel.setLayout(
        new MigLayout("insets 0 25lp 30lp 10lp, fillx, hidemode 3", "[grow 0]")); // NON-NLS
    if (DisplayProfile.supports(viewCanvas)) {
      displayRow =
          GuiUtils.getHorizontalBoxLayoutPanel(
              displayProfile.createLabel(),
              GuiUtils.boxHorizontalStrut(ITEM_SEPARATOR),
              displayProfile,
              displayProfile.getEditButton());
      dataPanel.add(displayRow, GuiUtils.NEWLINE);
    }
    if (dicom) {
      dataPanel.add(
          GuiUtils.getHorizontalBoxLayoutPanel(
              maskingProfile.createLabel(),
              GuiUtils.boxHorizontalStrut(ITEM_SEPARATOR),
              maskingProfile),
          GuiUtils.NEWLINE);
    }
    return dataPanel;
  }

  private JPanel buildImagePanel(boolean dicom) {
    JPanel dataPanel = new JPanel();
    dataPanel.setLayout(new MigLayout("insets 0 25lp 30lp 10lp, fillx", "[grow 0]")); // NON-NLS

    dataPanel.add(GuiUtils.getFlowLayoutPanel(labelSize, spinner, labelSizePix), GuiUtils.NEWLINE);
    dataPanel.add(preservePixelCheckBox, GuiUtils.NEWLINE);
    if (dicom) {
      dataPanel.add(paddingCheckBox, GuiUtils.NEWLINE);
      dataPanel.add(shutterCheckBox, GuiUtils.NEWLINE);
      dataPanel.add(overlayCheckBox, GuiUtils.NEWLINE);
    }
    return dataPanel;
  }

  private void doClose() {
    dispose();
  }

  public static <E extends ImageElement> void showDialog(ViewCanvas<E> selView) {
    if (selView != null) {
      ColorLayerUI layer = ColorLayerUI.createTransparentLayerUI(selView.getJComponent());
      ScreenshotDialog<E> dialog =
          new ScreenshotDialog<>(
              SwingUtilities.getWindowAncestor(selView.getJComponent()),
              ActionW.EXPORT_VIEW.getTitle(),
              selView,
              selView.getEventManager().getSelectedView2dContainer());
      ColorLayerUI.showCenterScreen(
          dialog,
          layer,
          () -> {
            if (dialog.deferredCapture != null) {
              dialog.deferredCapture.run();
            }
          });
    }
  }
}
