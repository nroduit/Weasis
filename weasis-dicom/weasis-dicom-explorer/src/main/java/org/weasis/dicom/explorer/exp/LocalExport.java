/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.exp;

import com.formdev.flatlaf.util.SystemFileChooser;
import com.formdev.flatlaf.util.SystemFileChooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.event.ItemEvent;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.awt.image.Raster;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.Vector;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JSlider;
import javax.swing.border.TitledBorder;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.imageio.codec.TransferSyntaxType;
import org.dcm4che3.img.util.DicomUtils;
import org.dcm4che3.media.DicomDirWriter;
import org.dcm4che3.media.RecordType;
import org.dcm4che3.util.UIDUtils;
import org.opencv.core.MatOfInt;
import org.opencv.imgcodecs.Imgcodecs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.gui.util.AbstractItemDialogPage;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.CollapsiblePanel;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.image.SimpleOpManager;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.image.ZoomOp;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.media.data.MaskingModelRegistry;
import org.weasis.core.api.media.data.MaskingProfile;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.PixelReviewAdvisor;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.api.util.FontItem;
import org.weasis.core.ui.model.FrameGraphics;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.core.ui.serialize.XmlSerializer;
import org.weasis.core.ui.util.MaskingProfileSelector;
import org.weasis.core.util.FileUtil;
import org.weasis.core.util.StreamUtil;
import org.weasis.core.util.StringUtil;
import org.weasis.core.util.StringUtil.Suffix;
import org.weasis.core.util.ZipUtil;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomElement;
import org.weasis.dicom.codec.DicomElement.DicomExportParameters;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.FileExtractor;
import org.weasis.dicom.codec.Redaction;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TransferSyntax;
import org.weasis.dicom.codec.display.WindowAndPresetsOp;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.HangingProtocols;
import org.weasis.dicom.explorer.LoadLocalDicom;
import org.weasis.dicom.explorer.LocalPersistence;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.exp.CheckTreeModel.GraphicsNode;
import org.weasis.dicom.explorer.imp.DicomDirLoader;
import org.weasis.dicom.explorer.pr.DicomPrSerializer;
import org.weasis.dicom.param.AttributeEditor;
import org.weasis.dicom.param.DefaultAttributeEditor;
import org.weasis.opencv.data.PlanarImage;
import org.weasis.opencv.op.ImageConversion;
import org.weasis.opencv.op.ImageIOHandler;

public class LocalExport extends AbstractItemDialogPage implements ExportDicom {
  private static final Logger LOGGER = LoggerFactory.getLogger(LocalExport.class);

  public static final String LAST_DIR = "lastExportDir";
  public static final String INC_DICOMDIR = "exp.include.dicomdir";
  public static final String KEEP_INFO_DIR = "exp.keep.dir.name";
  public static final String IMG_QUALITY = "exp.img.quality";
  public static final String IMG_JXL_QUALITY = "exp.img.jxl.quality";
  public static final String IMG_16_BIT = "exp.16-bit"; // NON-NLS
  public static final String IMG_PIXEL_PADDING = "exp.padding"; // NON-NLS
  public static final String IMG_SHUTTER = "exp.shutter"; // NON-NLS
  public static final String IMG_OVERLAY = "exp.overlay"; // NON-NLS

  /** Id of the masking profile applied to image exports; empty for none. */
  public static final String IMG_MASKING_PROFILE = "exp.masking.profile"; // NON-NLS

  public static final String DICOM_TSUID = "exp.dicom.tsuid"; // NON-NLS
  public static final String DICOM_ONLY_RAW = "exp.dicom.only.raw"; // NON-NLS
  public static final String DICOM_NEW_UID = "exp.dicom.new.uid"; // NON-NLS
  public static final String CD_COMPATIBLE = "exp.cd";

  public enum Format {
    DICOM("DICOM", "dcm"),
    DICOM_ZIP("DICOM ZIP", "zip"), // NON-NLS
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

  /** The transfer syntaxes the export writes; NONE keeps the one of each file. */
  static final List<TransferSyntax> TRANSFER_SYNTAXES =
      List.of(
          TransferSyntax.NONE,
          TransferSyntax.EXPLICIT_VR_LE,
          TransferSyntax.JPEG_LOSSY_8,
          TransferSyntax.JPEG_LOSSY_12,
          TransferSyntax.JPEG_LOSSLESS_70,
          TransferSyntax.JPEGLS_LOSSLESS,
          TransferSyntax.JPEGLS_NEAR_LOSSLESS,
          TransferSyntax.JPEG2000_LOSSLESS,
          TransferSyntax.JPEG2000,
          TransferSyntax.JPEGXL_LOSSLESS,
          TransferSyntax.JPEGXL_RECOMPRESSION,
          TransferSyntax.JPEGXL);

  protected final DicomModel dicomModel;
  protected File outputFolder;
  protected final ExportTree exportTree;
  protected final List<TransferSyntax> transferSyntaxList = TRANSFER_SYNTAXES;
  protected final JComboBox<Format> comboBoxImgFormat;

  /** The local persistence key of the fold state of the export options. */
  private static final String OPTIONS_EXPANDED = "dicom.export.options.expanded"; // NON-NLS

  /** The height the tree keeps (unscaled) before the whole page scrolls in a short slot. */
  static final int TREE_MIN_HEIGHT = 100;

  /** The widest the quality slider gets (unscaled). */
  private static final int SLIDER_MAX_WIDTH = 360;

  private final JPanel optionsHost = new JPanel(new BorderLayout());
  private final JPanel reviewHost = new JPanel(new BorderLayout());
  private List<JComponent> additionalOptions = List.of();
  private OptionsForm optionsForm;

  public LocalExport(DicomModel dicomModel, CheckTreeModel treeModel) {
    this(Messages.getString("LocalExport.local_dev"), 0, dicomModel, treeModel);
  }

  public LocalExport(
      String title, int pagePosition, DicomModel dicomModel, CheckTreeModel treeModel) {
    super(title, pagePosition);
    this.dicomModel = dicomModel;
    this.exportTree = new ExportTree(treeModel);
    this.comboBoxImgFormat = new JComboBox<>(new DefaultComboBoxModel<>(Format.values()));
    initGUI();
  }

  /**
   * The options of a format, shown in the fold panel of the page and written to the preferences on
   * save.
   */
  protected interface OptionsForm {
    JComponent component();

    void save(Properties pref);
  }

  public void initGUI() {
    additionalOptions = getAdditionalOption();
    // the format and the foldable options stay in place above the tree, which scrolls on its own
    JPanel header = new JPanel();
    header.setLayout(new BoxLayout(header, BoxLayout.PAGE_AXIS));
    if (comboBoxImgFormat.getItemCount() > 1) {
      JLabel formatLabel = new JLabel(Bundles.field(Messages.getString("LocalExport.exp")));
      header.add(row(formatLabel, fitted(GuiUtils.shrinkable(comboBoxImgFormat))));
      header.add(GuiUtils.boxVerticalStrut(ITEM_SEPARATOR_SMALL));
    }
    comboBoxImgFormat.addItemListener(
        e -> {
          if (e.getStateChange() == ItemEvent.SELECTED) {
            rebuildOptions();
          }
        });
    CollapsiblePanel options =
        new CollapsiblePanel(Messages.common("options"), optionsHost, true, OPTIONS_EXPANDED);
    header.add(options);
    rebuildOptions();
    // the review warning of an image export follows what is checked
    exportTree
        .getCheckTreeModel()
        .getCheckingModel()
        .addTreeCheckingListener(_ -> refreshReviewWarning());

    setHeaderAndList(header, exportTree, TREE_MIN_HEIGHT);
  }

  /**
   * Options added at the end of the options of every format, built once before the page is laid
   * out.
   */
  protected List<JComponent> getAdditionalOption() {
    return Collections.emptyList();
  }

  protected Properties getPreferences() {
    return LocalPersistence.getProperties();
  }

  /** Writes the options shown to the preferences: before an export and when the page closes. */
  protected void saveOptions() {
    if (optionsForm != null) {
      optionsForm.save(getPreferences());
    }
  }

  private void rebuildOptions() {
    saveOptions();
    optionsForm = buildOptions((Format) comboBoxImgFormat.getSelectedItem(), getPreferences());
    optionsHost.removeAll();
    if (optionsForm != null) {
      optionsHost.add(optionsForm.component(), BorderLayout.CENTER);
    }
    refreshReviewWarning();
    optionsHost.revalidate();
    optionsHost.repaint();
  }

  /** The options of that format, null when it has none. */
  protected OptionsForm buildOptions(Format format, Properties pref) {
    if (format == null) {
      return null;
    }
    return switch (format) {
      case DICOM, DICOM_ZIP -> buildDicomOptions(format, pref);
      case JPEG, JPEG_XL, PNG, TIFF, JP2 -> buildImageOptions(format, pref);
    };
  }

  private OptionsForm buildDicomOptions(Format format, Properties pref) {
    boolean forceDICOMDIR =
        Format.DICOM_ZIP == format
            || Boolean.parseBoolean(pref.getProperty("force.dicomdir", Boolean.FALSE.toString()));
    TransferSyntax tsuid =
        TransferSyntax.getTransferSyntax(pref.getProperty(DICOM_TSUID, TransferSyntax.NONE.name()));
    JSlider slider = buildQualitySlider(pref, qualityKey(tsuid));
    JCheckBox onlyUncompressed =
        new JCheckBox(
            Messages.getString("transcode.only.uncompressed"),
            Boolean.parseBoolean(pref.getProperty(DICOM_ONLY_RAW, Boolean.TRUE.toString())));
    JComboBox<TransferSyntax> syntaxComboBox = new JComboBox<>(new Vector<>(transferSyntaxList));
    syntaxComboBox.setSelectedItem(null);
    syntaxComboBox.addItemListener(
        e -> {
          if (e.getStateChange() == ItemEvent.SELECTED) {
            TransferSyntax t = (TransferSyntax) e.getItem();
            boolean realTsuid = t != null && t != TransferSyntax.NONE;
            slider.setEnabled(
                realTsuid
                    && TransferSyntaxType.isLossyCompression(t.getTransferSyntaxUID())
                    && t != TransferSyntax.JPEGXL_RECOMPRESSION);
            onlyUncompressed.setEnabled(
                realTsuid && !DicomUtils.isNative(t.getTransferSyntaxUID()));
          }
        });
    syntaxComboBox.setSelectedItem(tsuid);
    JPanel transcodingPanel =
        GuiUtils.getVerticalBoxLayoutPanel(
            leftAligned(fitted(GuiUtils.shrinkable(syntaxComboBox))),
            leftAligned(GuiUtils.shrinkable(onlyUncompressed)),
            leftAligned(slider));
    transcodingPanel.setBorder(GuiUtils.getTitledBorder(Messages.getString("transcoding")));

    JCheckBox newUidCheckBox =
        new JCheckBox(
            Messages.getString("generate.new.unique.identifiers"),
            Boolean.parseBoolean(pref.getProperty(DICOM_NEW_UID, Boolean.FALSE.toString())));
    JCheckBox dicomdirBox =
        new JCheckBox(
            Messages.getString("LocalExport.inc_dicomdir"),
            Boolean.parseBoolean(pref.getProperty(INC_DICOMDIR, Boolean.TRUE.toString())));
    JCheckBox cdFoldersBox =
        new JCheckBox(
            Messages.getString("LocalExport.cd_folders"),
            Boolean.parseBoolean(pref.getProperty(CD_COMPATIBLE, Boolean.FALSE.toString())));
    JCheckBox keepNamesBox = buildKeepNamesBox(pref);
    cdFoldersBox.setEnabled(dicomdirBox.isSelected());
    keepNamesBox.setEnabled(!dicomdirBox.isSelected());
    dicomdirBox.addActionListener(
        _ -> {
          keepNamesBox.setEnabled(!dicomdirBox.isSelected());
          cdFoldersBox.setEnabled(dicomdirBox.isSelected());
        });

    List<JComponent> options = new ArrayList<>();
    options.add(transcodingPanel);
    options.add(newUidCheckBox);
    if (!forceDICOMDIR) {
      options.add(dicomdirBox);
      options.add(cdFoldersBox);
      options.add(keepNamesBox);
    }
    JComponent component = column(options);
    return new OptionsForm() {
      @Override
      public JComponent component() {
        return component;
      }

      @Override
      public void save(Properties p) {
        TransferSyntax syntax = (TransferSyntax) syntaxComboBox.getSelectedItem();
        p.setProperty(qualityKey(syntax), String.valueOf(slider.getValue()));
        p.setProperty(DICOM_TSUID, StringUtil.getEmptyStringIfNullEnum(syntax));
        p.setProperty(DICOM_ONLY_RAW, String.valueOf(onlyUncompressed.isSelected()));
        p.setProperty(DICOM_NEW_UID, String.valueOf(newUidCheckBox.isSelected()));
        if (!forceDICOMDIR) {
          p.setProperty(INC_DICOMDIR, String.valueOf(dicomdirBox.isSelected()));
          p.setProperty(KEEP_INFO_DIR, String.valueOf(keepNamesBox.isSelected()));
          p.setProperty(CD_COMPATIBLE, String.valueOf(cdFoldersBox.isSelected()));
        }
      }
    };
  }

  private OptionsForm buildImageOptions(Format format, Properties pref) {
    boolean jxl = Format.JPEG_XL == format;
    boolean lossy = Format.JPEG == format || jxl;
    String qualityKey = jxl ? IMG_JXL_QUALITY : IMG_QUALITY;
    String dicom = "DICOM "; // NON-NLS
    JSlider slider = lossy ? buildQualitySlider(pref, qualityKey) : null;
    JCheckBox preservePixelCheckBox =
        new JCheckBox(
            Messages.getString("LocalExport.ch_16"),
            Boolean.parseBoolean(pref.getProperty(IMG_16_BIT, Boolean.FALSE.toString())));
    preservePixelCheckBox.setEnabled(Format.JPEG != format);
    JCheckBox paddingCheckBox =
        new JCheckBox(
            dicom + ActionW.IMAGE_PIX_PADDING.getTitle(),
            Boolean.parseBoolean(pref.getProperty(IMG_PIXEL_PADDING, Boolean.TRUE.toString())));
    JCheckBox shutterCheckBox =
        new JCheckBox(
            dicom + ActionW.IMAGE_SHUTTER.getTitle(),
            Boolean.parseBoolean(pref.getProperty(IMG_SHUTTER, Boolean.TRUE.toString())));
    JCheckBox overlayCheckBox =
        new JCheckBox(
            dicom + ActionW.IMAGE_OVERLAY.getTitle(),
            Boolean.parseBoolean(pref.getProperty(IMG_OVERLAY, Boolean.TRUE.toString())));
    JCheckBox keepNamesBox = buildKeepNamesBox(pref);
    MaskingProfileSelector maskingSelector = new MaskingProfileSelector();
    maskingSelector.setSelectedProfileId(pref.getProperty(IMG_MASKING_PROFILE));

    List<JComponent> options = new ArrayList<>();
    if (slider != null) {
      options.add(slider);
    }
    options.add(preservePixelCheckBox);
    options.add(paddingCheckBox);
    options.add(shutterCheckBox);
    options.add(overlayCheckBox);
    options.add(keepNamesBox);
    options.add(row(maskingSelector.createLabel(), fitted(GuiUtils.shrinkable(maskingSelector))));
    options.add(reviewHost);
    JComponent component = column(options);
    return new OptionsForm() {
      @Override
      public JComponent component() {
        return component;
      }

      @Override
      public void save(Properties p) {
        if (slider != null) {
          p.setProperty(qualityKey, String.valueOf(slider.getValue()));
        }
        p.setProperty(IMG_16_BIT, String.valueOf(preservePixelCheckBox.isSelected()));
        p.setProperty(IMG_PIXEL_PADDING, String.valueOf(paddingCheckBox.isSelected()));
        p.setProperty(IMG_SHUTTER, String.valueOf(shutterCheckBox.isSelected()));
        p.setProperty(IMG_OVERLAY, String.valueOf(overlayCheckBox.isSelected()));
        p.setProperty(IMG_MASKING_PROFILE, maskingSelector.getSelectedProfileId());
        p.setProperty(KEEP_INFO_DIR, String.valueOf(keepNamesBox.isSelected()));
      }
    };
  }

  /** Shows the burned-in annotation warning when a checked series needs a review. */
  private void refreshReviewWarning() {
    reviewHost.removeAll();
    if (reviewHost.getParent() != null) {
      ReviewedImage reviewed = reviewedMedia();
      if (reviewed != null) {
        // The series carries the modality the verdict needs: without it only an explicit
        // BurnedInAnnotation could raise the warning
        reviewHost.add(
            MaskingProfileSelector.createReviewWarning(reviewed.media(), reviewed.series()),
            BorderLayout.CENTER);
      }
    }
    reviewHost.revalidate();
    reviewHost.repaint();
  }

  private static String qualityKey(TransferSyntax tsuid) {
    boolean jxl =
        tsuid == TransferSyntax.JPEGXL_LOSSLESS
            || tsuid == TransferSyntax.JPEGXL_RECOMPRESSION
            || tsuid == TransferSyntax.JPEGXL;
    return jxl ? IMG_JXL_QUALITY : IMG_QUALITY;
  }

  private static JCheckBox buildKeepNamesBox(Properties pref) {
    return new JCheckBox(
        Messages.getString("LocalExport.keep_dir"),
        Boolean.parseBoolean(pref.getProperty(KEEP_INFO_DIR, Boolean.TRUE.toString())));
  }

  /** The options and the additional options one under the other, aligned on the leading edge. */
  private JComponent column(List<JComponent> options) {
    JPanel panel = new JPanel();
    panel.setLayout(new BoxLayout(panel, BoxLayout.PAGE_AXIS));
    panel.setBorder(GuiUtils.getEmptyBorder(0, 5, 5, 5));
    for (JComponent option : options) {
      panel.add(leftAligned(shrinkable(option)));
    }
    for (JComponent option : additionalOptions) {
      panel.add(leftAligned(shrinkable(option)));
    }
    return panel;
  }

  private static JComponent leftAligned(JComponent component) {
    component.setAlignmentX(LEFT_ALIGNMENT);
    return component;
  }

  private static JComponent shrinkable(JComponent option) {
    return option instanceof JCheckBox checkBox ? GuiUtils.shrinkable(checkBox) : option;
  }

  /** A shrinkable combo that does not grow beyond its preferred width. */
  private static JComponent fitted(JComboBox<?> combo) {
    combo.setMaximumSize(combo.getPreferredSize());
    return combo;
  }

  /**
   * A row of components that keeps its height in a vertical box and shrinks with the side, down to
   * the minimum width of its components.
   */
  private static JPanel row(JComponent... items) {
    JPanel panel =
        new JPanel() {
          @Override
          public Dimension getMaximumSize() {
            Dimension dim = getPreferredSize();
            dim.width = Integer.MAX_VALUE;
            return dim;
          }
        };
    panel.setLayout(new BoxLayout(panel, BoxLayout.LINE_AXIS));
    for (int i = 0; i < items.length; i++) {
      if (i > 0) {
        panel.add(GuiUtils.boxHorizontalStrut(ITEM_SEPARATOR_SMALL));
      }
      items[i].setAlignmentY(CENTER_ALIGNMENT);
      panel.add(items[i]);
    }
    panel.add(Box.createHorizontalGlue());
    panel.setAlignmentX(LEFT_ALIGNMENT);
    return panel;
  }

  private static JSlider buildQualitySlider(Properties pref, String qualityKey) {
    int defaultQuality = StringUtil.getInt(pref.getProperty(qualityKey, null), 85);
    JSlider slider = new JSlider(1, 100, defaultQuality);
    TitledBorder titledBorder =
        new TitledBorder(
            BorderFactory.createEmptyBorder(),
            Bundles.labeled(Messages.getString("LocalExport.jpeg_quality"), slider.getValue()),
            TitledBorder.LEADING,
            TitledBorder.DEFAULT_POSITION,
            FontItem.MEDIUM.getFont(),
            null);
    slider.setBorder(titledBorder);
    slider.setPaintTicks(true);
    slider.setSnapToTicks(false);
    slider.setMajorTickSpacing(10);
    // shrinks with a narrow side but does not stretch across a wide workspace tab
    slider.setMaximumSize(
        new Dimension(GuiUtils.getScaleLength(SLIDER_MAX_WIDTH), slider.getPreferredSize().height));
    slider.addChangeListener(
        e -> {
          JSlider source = (JSlider) e.getSource();
          ((TitledBorder) slider.getBorder())
              .setTitle(
                  Bundles.labeled(
                      Messages.getString("LocalExport.jpeg_quality"), source.getValue()));
          slider.repaint();
        });
    return slider;
  }

  public void browseImgFile(Format format) {
    Properties pref = getPreferences();
    String targetDirectoryPath = pref.getProperty(LAST_DIR, "");

    boolean isSaveFileMode = format == Format.DICOM_ZIP;

    SystemFileChooser fileChooser = new SystemFileChooser(targetDirectoryPath);

    if (isSaveFileMode) {
      fileChooser.setFileSelectionMode(SystemFileChooser.FILES_ONLY);
      fileChooser.setAcceptAllFileFilterUsed(false);
      FileNameExtensionFilter filter =
          new FileNameExtensionFilter(
              Messages.getString("LocalExport.zip_files"), "zip"); // NON-NLS
      fileChooser.addChoosableFileFilter(filter);
      fileChooser.setFileFilter(filter);

    } else {
      fileChooser.setFileSelectionMode(SystemFileChooser.DIRECTORIES_ONLY);
    }

    fileChooser.setMultiSelectionEnabled(false);

    // Set default selection name to enable save button
    if (StringUtil.hasText(targetDirectoryPath)) {
      File targetFile = new File(targetDirectoryPath);
      if (targetFile.exists()) {
        if (targetFile.isFile()) {
          fileChooser.setSelectedFile(targetFile);
        } else if (targetFile.isDirectory()) {
          String newExportSelectionName = Messages.getString("LocalExport.newExportSelectionName");
          fileChooser.setSelectedFile(new File(newExportSelectionName));
        }
      }
    }

    File selectedFile;

    if (fileChooser.showSaveDialog(WinUtil.getParentWindow(this))
            != SystemFileChooser.APPROVE_OPTION // Use parent window because this has large size
        || (selectedFile = fileChooser.getSelectedFile()) == null) {
      outputFolder = null;
    } else {
      if (isSaveFileMode) {
        outputFolder =
            ".zip".equals(FileUtil.getExtension(selectedFile.getName()))
                ? selectedFile
                : new File(selectedFile + ".zip");
      } else {
        outputFolder = selectedFile.isDirectory() ? selectedFile : selectedFile.getParentFile();
      }
      pref.setProperty(
          LAST_DIR, outputFolder.isDirectory() ? outputFolder.getPath() : outputFolder.getParent());
    }
  }

  @Override
  public void closeAdditionalWindow() {
    saveOptions();
  }

  @Override
  public void resetToDefaultValues() {
    // Do nothing
  }

  @Override
  public void exportDICOM(final CheckTreeModel model, JProgressBar info) throws IOException {
    saveOptions();
    Format format = (Format) comboBoxImgFormat.getSelectedItem();
    browseImgFile(format);
    if (outputFolder != null) {
      final File exportDir = outputFolder.getCanonicalFile();

      final ExplorerTask<Boolean, String> task =
          new ExplorerTask<>(Messages.getString("LocalExport.exporting"), false) {

            @Override
            protected Boolean doInBackground() throws Exception {
              dicomModel.firePropertyChange(
                  new ObservableEvent(
                      ObservableEvent.BasicAction.LOADING_START, dicomModel, null, this));
              Properties pref = getPreferences();
              if (format == Format.DICOM) {
                writeDicom(this, exportDir, model, pref);
              } else if (format == Format.DICOM_ZIP) {
                pref.setProperty(INC_DICOMDIR, Boolean.TRUE.toString());
                pref.setProperty(CD_COMPATIBLE, Boolean.TRUE.toString());
                File writeDir =
                    FileUtil.createTempDir(
                            AppProperties.buildAccessibleTempDirectory(
                                "tmp", Format.DICOM_ZIP.extension))
                        .toFile(); // NON-NLS
                writeDicom(this, writeDir, model, pref);
                try {
                  ZipUtil.zip(writeDir.toPath(), exportDir.toPath());
                } catch (Exception e) {
                  LOGGER.error("Cannot export DICOM ZIP file: {}", exportDir, e);
                } finally {
                  FileUtil.recursiveDelete(writeDir.toPath());
                }
              } else {
                writeOther(this, exportDir, model, format, pref);
              }
              return true;
            }

            @Override
            protected void done() {
              dicomModel.firePropertyChange(
                  new ObservableEvent(
                      ObservableEvent.BasicAction.LOADING_STOP, dicomModel, null, this));
            }
          };
      task.execute();
    }
  }

  private static MediaSeries<?> seriesOf(DefaultMutableTreeNode node) {
    return node.getParent() instanceof DefaultMutableTreeNode parent
            && parent.getUserObject() instanceof MediaSeries<?> series
        ? series
        : null;
  }

  private static String instanceFileName(MediaElement img) {
    String iUid = makeFileIDs(TagD.getTagValue(img, Tag.SOPInstanceUID, String.class));
    Integer instance = TagD.getTagValue(img, Tag.InstanceNumber, Integer.class);
    if (instance != null) {
      String val = instance.toString();
      if (val.length() < 5) {
        char[] chars = new char[5 - val.length()];
        Arrays.fill(chars, '0');
        return new String(chars) + val + "-" + iUid;
      } else {
        return val + "-" + iUid;
      }
    }
    return iUid;
  }

  /**
   * An image of a checked series whose pixels may carry identity nothing hides, with its series.
   */
  private record ReviewedImage(MediaElement media, MediaSeries<?> series) {}

  /** The first checked series to review, or null when none needs it. */
  private ReviewedImage reviewedMedia() {
    for (TreePath path : exportTree.getCheckTreeModel().getCheckingPaths()) {
      if (path.getLastPathComponent() instanceof DefaultMutableTreeNode node
          && node.getUserObject() instanceof Series<?> series) {
        MediaElement media = series.getMedia(MediaSeries.MEDIA_POSITION.MIDDLE, null, null);
        if (PixelReviewAdvisor.review(media, series)) {
          return new ReviewedImage(media, series);
        }
      }
    }
    return null;
  }

  protected void writeOther(
      ExplorerTask task, File exportDir, CheckTreeModel model, Format format, Properties pref) {
    MaskingProfile profile =
        MaskingModelRegistry.getInstance()
            .profile(pref.getProperty(IMG_MASKING_PROFILE, StringUtil.EMPTY_STRING))
            .orElse(null);
    if (profile == null) {
      writeImages(task, exportDir, model, format, pref);
    } else {
      // Folder names kept from the patient, study and series labels follow the bound mask
      IdentityMask.forProfile(profile)
          .runMasked(() -> writeImages(task, exportDir, model, format, pref));
    }
  }

  private void writeImages(
      ExplorerTask task, File exportDir, CheckTreeModel model, Format format, Properties pref) {
    boolean jxl = Format.JPEG_XL == format;
    String qualityKey = jxl ? IMG_JXL_QUALITY : IMG_QUALITY;
    boolean keepNames =
        Boolean.parseBoolean(pref.getProperty(KEEP_INFO_DIR, Boolean.TRUE.toString()));
    int jpegQuality = StringUtil.getInt(pref.getProperty(qualityKey), 85);
    boolean padding =
        Boolean.parseBoolean(pref.getProperty(IMG_PIXEL_PADDING, Boolean.TRUE.toString()));
    boolean overlay = Boolean.parseBoolean(pref.getProperty(IMG_OVERLAY, Boolean.TRUE.toString()));
    boolean shutter = Boolean.parseBoolean(pref.getProperty(IMG_SHUTTER, Boolean.TRUE.toString()));
    boolean img16 = Boolean.parseBoolean(pref.getProperty(IMG_16_BIT, Boolean.FALSE.toString()));
    if (format == Format.JPEG) {
      img16 = false;
    }

    try {
      synchronized (exportTree) {
        // the images whose graphics are checked: their graphics are written beside the picture
        Set<MediaElement> withGraphics = new HashSet<>();
        TreePath[] paths = model.getCheckingPaths();
        for (TreePath treePath : paths) {
          if (treePath.getLastPathComponent() instanceof GraphicsNode graphics) {
            withGraphics.add(graphics.getImage());
          }
        }

        for (TreePath treePath : paths) {
          if (task.isCancelled()) {
            return;
          }

          DefaultMutableTreeNode node = (DefaultMutableTreeNode) treePath.getLastPathComponent();
          Object object = node.getUserObject();

          if (object instanceof MediaElement dcm && object instanceof FileExtractor) {
            File fileSrc = ((FileExtractor) dcm).getExtractFile();
            if (fileSrc != null) {
              // Get instance number instead SOPInstanceUID to handle multiframe
              String instance = instanceFileName(dcm);
              String path = buildPath(dcm, keepNames, node);
              File destinationDir = new File(exportDir, path);
              destinationDir.mkdirs();

              File destinationFile =
                  new File(destinationDir, instance + FileUtil.getExtension(fileSrc.getName()));
              StreamUtil.copyFile(fileSrc.toPath(), destinationFile.toPath());
            }
          } else if (object instanceof DicomImageElement img) {
            // Get instance number instead SOPInstanceUID to handle multiframe
            String instance = instanceFileName(img);
            String path = buildPath(img, keepNames, node);
            File destinationDir = new File(exportDir, path);
            destinationDir.mkdirs();

            SimpleOpManager manager =
                img.buildSimpleOpManager(img16, padding, shutter, overlay, 1.0);
            // Regions the user redacted are part of the pixels, whatever the masking profile
            Redaction.addTo(manager, img, seriesOf(node));
            Optional<PlanarImage> image = manager.getFirstNodeInputImage();
            if (image.isPresent()) {
              PlanarImage rimage = manager.process().orElse(null);
              if (rimage == null) {
                rimage = image.get();
              }
              boolean mustBeReleased = !Objects.equals(rimage, image.get());
              image = Optional.of(rimage);

              File destinationFile = new File(destinationDir, instance + "." + format.extension);
              if (format == Format.PNG) {
                ImageIOHandler.writePNG(image.get().toMat(), destinationFile.toPath());
              } else {
                MatOfInt map = new MatOfInt();
                if (format == Format.JPEG) {
                  map.fromArray(Imgcodecs.IMWRITE_JPEG_QUALITY, jpegQuality);
                } else if (format == Format.JPEG_XL) {
                  map.fromArray(Imgcodecs.IMWRITE_JPEGXL_QUALITY, jpegQuality);
                }
                ImageIOHandler.writeImage(image.get().toMat(), destinationFile.toPath(), map);
              }
              if (mustBeReleased) {
                ImageConversion.releasePlanarImage(image.get());
              }
              if (withGraphics.contains(img)) {
                XmlSerializer.writePresentation(img, destinationFile);
              }
            } else {
              LOGGER.error(
                  "Cannot export DICOM file to {}: {}",
                  format,
                  img.getFileCache().getOriginalFile().orElse(null));
            }
          }
        }
      }
    } catch (Exception e) {
      LOGGER.error("Cannot extract media from DICOM", e);
    }
  }

  private static Attributes getUIDs(DefaultAttributeEditor editor, MediaElement dcm) {
    Attributes uidTags = new Attributes();
    uidTags.setString(Tag.PatientID, VR.LO, (String) dcm.getTagValue(TagW.PatientPseudoUID));
    uidTags.setString(
        Tag.StudyInstanceUID, VR.UI, TagD.getTagValue(dcm, Tag.StudyInstanceUID, String.class));
    uidTags.setString(
        Tag.SeriesInstanceUID, VR.UI, TagD.getTagValue(dcm, Tag.SeriesInstanceUID, String.class));
    uidTags.setString(
        Tag.SOPInstanceUID, VR.UI, TagD.getTagValue(dcm, Tag.SOPInstanceUID, String.class));
    editor.apply(uidTags, null);
    return uidTags;
  }

  protected void writeDicom(
      ExplorerTask task, File exportDir, CheckTreeModel model, Properties pref) throws IOException {
    boolean keepNames;
    boolean writeDicomdir;
    boolean cdCompatible;

    TransferSyntax tsuid =
        TransferSyntax.getTransferSyntax(pref.getProperty(DICOM_TSUID, TransferSyntax.NONE.name()));
    boolean jxl =
        tsuid == TransferSyntax.JPEGXL_LOSSLESS
            || tsuid == TransferSyntax.JPEGXL_RECOMPRESSION
            || tsuid == TransferSyntax.JPEGXL;
    String qualityKey = jxl ? IMG_JXL_QUALITY : IMG_QUALITY;
    int jpegQuality = StringUtil.getInt(pref.getProperty(qualityKey), 85);
    int compressionRatio = 100 - jpegQuality; // Ratio from 0 to 99
    boolean newUID =
        Boolean.parseBoolean(pref.getProperty(DICOM_NEW_UID, Boolean.FALSE.toString()));
    boolean onlyRaw =
        Boolean.parseBoolean(pref.getProperty(DICOM_ONLY_RAW, Boolean.TRUE.toString()));
    boolean realTsuid = tsuid != TransferSyntax.NONE;
    if (realTsuid && DicomUtils.isNative(tsuid.getTransferSyntaxUID())) {
      onlyRaw = false;
    }
    DefaultAttributeEditor editor = new DefaultAttributeEditor(newUID, null);

    writeDicomdir = Boolean.parseBoolean(pref.getProperty(INC_DICOMDIR, Boolean.TRUE.toString()));
    keepNames =
        !writeDicomdir
            && Boolean.parseBoolean(pref.getProperty(KEEP_INFO_DIR, Boolean.TRUE.toString()));
    cdCompatible = Boolean.parseBoolean(pref.getProperty(CD_COMPATIBLE, Boolean.FALSE.toString()));

    DicomDirWriter writer = null;
    try {
      if (writeDicomdir) {
        File dcmdirFile = new File(exportDir, "DICOMDIR");
        writer = DicomDirLoader.open(dcmdirFile);
      }

      synchronized (exportTree) {
        ArrayList<String> uids = new ArrayList<>();
        TreePath[] paths = model.getCheckingPaths();
        for (TreePath treePath : paths) {
          if (task.isCancelled()) {
            return;
          }

          DefaultMutableTreeNode node = (DefaultMutableTreeNode) treePath.getLastPathComponent();
          if (node.getUserObject() instanceof DicomImageElement img) {
            Attributes uidTags = getUIDs(editor, img);
            String iuid = uidTags.getString(Tag.SOPInstanceUID);
            int index = uids.indexOf(iuid);
            if (index == -1) {
              uids.add(iuid);
            } else {
              // Write only once the file for multiframe
              continue;
            }
            if (!keepNames) {
              iuid = makeFileIDs(iuid);
            }

            String path = buildPath(img, keepNames, cdCompatible, node, uidTags);
            File destinationDir = new File(exportDir, path);
            destinationDir.mkdirs();

            List<AttributeEditor> dicomEditors = getAttributeEditors(editor);
            File destinationFile = new File(destinationDir, iuid);

            DicomExportParameters dicomExportParameters =
                new DicomExportParameters(
                    tsuid, onlyRaw, dicomEditors, jpegQuality, compressionRatio);
            Attributes attributes = img.saveToFile(destinationFile, dicomExportParameters);
            if (attributes != null) {
              if (attributes.isEmpty()) {
                attributes = img.getMediaReader().getDicomObject();
              }
              writeInDicomDir(writer, attributes, node, iuid, destinationFile);
            }
          } else if (node.getUserObject() instanceof DicomElement dcm) {
            Attributes uidTags = getUIDs(editor, (MediaElement) dcm);
            String iuid = uidTags.getString(Tag.SOPInstanceUID);
            if (!keepNames) {
              iuid = makeFileIDs(iuid);
            }

            String path = buildPath((MediaElement) dcm, keepNames, cdCompatible, node, uidTags);
            File destinationDir = new File(exportDir, path);
            destinationDir.mkdirs();

            File destinationFile = new File(destinationDir, iuid);
            DicomExportParameters dicomExportParameters =
                new DicomExportParameters(
                    null, onlyRaw, getAttributeEditors(editor), jpegQuality, compressionRatio);
            Attributes attributes = dcm.saveToFile(destinationFile, dicomExportParameters);
            if (attributes != null) {
              if (attributes.isEmpty()) {
                attributes = dcm.getMediaReader().getDicomObject();
              }
              writeInDicomDir(writer, attributes, node, iuid, destinationFile);
            }
          }
        }
        // one presentation state for the checked images of a series
        for (var entry : checkedGraphics(paths).entrySet()) {
          if (task.isCancelled()) {
            return;
          }
          GraphicsNode first = entry.getValue().getFirst();
          MediaElement dcm = first.getImage();
          String path = buildPath(dcm, keepNames, cdCompatible, first, getUIDs(editor, dcm));
          List<WrittenPr> states =
              buildAndWritePR(
                  entry.getValue().stream().map(GraphicsNode::getImage).toList(),
                  keepNames,
                  new File(exportDir, path),
                  writer,
                  first,
                  seriesUidOf(entry.getKey()));
          if (!states.isEmpty()) {
            DicomModel.LOADING_EXECUTOR.execute(
                new LoadLocalDicom(
                    states.stream().map(WrittenPr::file).toArray(File[]::new),
                    false,
                    dicomModel,
                    HangingProtocols.OpeningViewer.ALL_PATIENTS));
          }
        }
      }
    } catch (IOException e) {
      throw e;
    } catch (Exception e) {
      LOGGER.error("Cannot export DICOM", e);
    } finally {
      if (writer != null) {
        // Commit DICOMDIR changes and close the file
        writer.close();
      }
    }
  }

  private static List<AttributeEditor> getAttributeEditors(DefaultAttributeEditor editor) {
    if (editor.isGenerateUIDs() || editor.getTagToOverride() != null) {
      return List.of(editor);
    }
    return Collections.emptyList();
  }

  /** A presentation state written for the graphics of images of a series. */
  public record WrittenPr(File file, String sopInstanceUid, List<MediaElement> images) {}

  /**
   * Writes the graphics of the images of a series as one presentation state, or as several when the
   * images cannot share one (see {@link DicomPrSerializer#groups}), all in the same series.
   *
   * @param node a node of the tree under the series of the graphics, for the DICOMDIR
   */
  public static List<WrittenPr> buildAndWritePR(
      List<? extends MediaElement> images,
      boolean keepNames,
      File destinationDir,
      DicomDirWriter writer,
      DefaultMutableTreeNode node,
      String seriesInstanceUID) {
    List<DicomPrSerializer.Source> sources = new ArrayList<>();
    Map<DicomPrSerializer.Source, MediaElement> imageOf = new IdentityHashMap<>();
    for (MediaElement img : images) {
      if (img instanceof DicomImageElement dicom
          && img.getMediaReader() instanceof DcmMediaReader reader
          && reader.getDicomObject() != null) {
        // One source per image, and per frame of a video that has drawings
        for (GraphicModel grModel : FrameGraphics.modelsOf(img)) {
          DicomPrSerializer.Source source = DicomPrSerializer.Source.of(dicom, grModel);
          sources.add(source);
          imageOf.put(source, img);
        }
      }
    }
    List<WrittenPr> written = new ArrayList<>();
    String seriesUid = seriesInstanceUID == null ? UIDUtils.createUID() : seriesInstanceUID;
    for (List<DicomPrSerializer.Source> group : DicomPrSerializer.groups(sources)) {
      String prUid = UIDUtils.createUID();
      File outputFile = new File(destinationDir, keepNames ? prUid : makeFileIDs(prUid));
      destinationDir.mkdirs();
      Attributes prAttributes =
          DicomPrSerializer.writePresentation(group, outputFile, seriesUid, prUid, stateName(node));
      if (prAttributes != null) {
        try {
          writeInDicomDir(writer, prAttributes, node, outputFile.getName(), outputFile);
          written.add(
              new WrittenPr(
                  outputFile, prUid, group.stream().map(imageOf::get).distinct().toList()));
        } catch (IOException e) {
          LOGGER.error("Writing DICOMDIR", e);
        }
      }
    }
    return written;
  }

  // The name given to the state of the series of graphics a node belongs to
  private static String stateName(DefaultMutableTreeNode node) {
    for (TreeNode n = node; n != null; n = n.getParent()) {
      if (n instanceof DefaultMutableTreeNode treeNode
          && CheckTreeModel.sourceOfGraphics(treeNode.getUserObject())
              instanceof MediaSeries<?> s) {
        return CheckTreeModel.getStateName(s);
      }
    }
    return null;
  }

  /** The checked images with graphics of the tree, by the node of their series of graphics. */
  static Map<DefaultMutableTreeNode, List<GraphicsNode>> checkedGraphics(TreePath[] paths) {
    Map<DefaultMutableTreeNode, List<GraphicsNode>> bySeries = new LinkedHashMap<>();
    for (TreePath treePath : paths) {
      if (treePath.getLastPathComponent() instanceof GraphicsNode graphics
          && graphics.getParent() instanceof DefaultMutableTreeNode parent) {
        bySeries.computeIfAbsent(parent, _ -> new ArrayList<>()).add(graphics);
      }
    }
    // the order of the tree, which is the order of the images, whatever the order of the checks
    bySeries.forEach((parent, nodes) -> nodes.sort(Comparator.comparingInt(parent::getIndex)));
    return bySeries;
  }

  static String seriesUidOf(DefaultMutableTreeNode graphicsSeriesNode) {
    return graphicsSeriesNode.getUserObject() instanceof MediaSeries<?> prSeries
        ? TagD.getTagValue(prSeries, Tag.SeriesInstanceUID, String.class)
        : null;
  }

  public static String buildPath(
      MediaElement img,
      boolean preservePath,
      boolean cdCompatible,
      DefaultMutableTreeNode node,
      Attributes uidTags) {
    StringBuilder buffer = new StringBuilder();
    // Cannot keep folders names with DICOMDIR (could be not valid)
    if (preservePath) {
      TreeNode[] objects = node.getPath();
      if (objects.length > 2) {
        for (int i = 1; i < objects.length - 1; i++) {
          buffer.append(buildFolderName(objects[i].toString(), 30));
          buffer.append(File.separator);
        }
      }
    } else {
      if (cdCompatible) {
        buffer.append("DICOM");
        buffer.append(File.separator);
      }

      String patientUID = null;
      String studyUID = null;
      String seriesUID = null;
      if (uidTags != null) {
        patientUID = uidTags.getString(Tag.PatientID);
        studyUID = uidTags.getString(Tag.StudyInstanceUID);
        seriesUID = uidTags.getString(Tag.SeriesInstanceUID);
      }

      if (!StringUtil.hasText(patientUID)) {
        patientUID = (String) img.getTagValue(TagW.PatientPseudoUID);
      }
      if (!StringUtil.hasText(studyUID)) {
        studyUID = TagD.getTagValue(img, Tag.StudyInstanceUID, String.class);
      }
      if (!StringUtil.hasText(seriesUID)) {
        seriesUID = TagD.getTagValue(img, Tag.SeriesInstanceUID, String.class);
      }
      buffer.append(makeFileIDs(patientUID));
      buffer.append(File.separator);
      buffer.append(makeFileIDs(studyUID));
      buffer.append(File.separator);
      buffer.append(makeFileIDs(seriesUID));
    }
    return buffer.toString();
  }

  public static String buildPath(MediaElement img, boolean keepNames, DefaultMutableTreeNode node) {
    StringBuilder buffer = new StringBuilder();
    if (keepNames) {
      TreeNode[] objects = node.getPath();
      if (objects.length > 3) {
        buffer.append(buildFolderName(objects[1].toString(), 30));
        buffer.append(File.separator);
        buffer.append(buildFolderName(objects[2].toString(), 30));
        buffer.append(File.separator);
        buffer.append(buildFolderName(objects[3].toString(), 25));
        buffer.append('-');
        // Hash of UID to guaranty the unique behavior of the name.
        buffer.append(makeFileIDs(TagD.getTagValue(img, Tag.SeriesInstanceUID, String.class)));
      }
    } else {
      buffer.append(makeFileIDs((String) img.getTagValue(TagW.PatientPseudoUID)));
      buffer.append(File.separator);
      buffer.append(makeFileIDs(TagD.getTagValue(img, Tag.StudyInstanceUID, String.class)));
      buffer.append(File.separator);
      buffer.append(makeFileIDs(TagD.getTagValue(img, Tag.SeriesInstanceUID, String.class)));
    }
    return buffer.toString();
  }

  private static String buildFolderName(String str, int length) {
    String value = FileUtil.getValidFileNameWithoutHTML(str);
    value = StringUtil.getTruncatedString(value, length, Suffix.UNDERSCORE).trim();
    return value.endsWith(".") ? value.substring(0, value.length() - 1) : value;
  }

  private static boolean writeInDicomDir(
      DicomDirWriter writer,
      Attributes dataset,
      DefaultMutableTreeNode node,
      String iuid,
      File destinationFile)
      throws IOException {
    if (writer != null && dataset != null) {
      Attributes fmi = dataset.createFileMetaInformation(UID.ImplicitVRLittleEndian);

      String miuid = fmi.getString(Tag.MediaStorageSOPInstanceUID, null);

      String pid = dataset.getString(Tag.PatientID, null);
      String styuid = dataset.getString(Tag.StudyInstanceUID, null);
      String seruid = dataset.getString(Tag.SeriesInstanceUID, null);

      if (styuid != null && seruid != null) {
        if (pid == null) {
          pid = styuid;
          dataset.setString(Tag.PatientID, VR.LO, pid);
        }
        Attributes patRec = writer.findPatientRecord(pid);
        if (patRec == null) {
          patRec =
              DicomDirLoader.RecordFactory.createRecord(
                  RecordType.PATIENT, null, dataset, null, null);
          writer.addRootDirectoryRecord(patRec);
        }
        Attributes studyRec = writer.findStudyRecord(patRec, styuid);
        if (studyRec == null) {
          studyRec =
              DicomDirLoader.RecordFactory.createRecord(
                  RecordType.STUDY, null, dataset, null, null);
          writer.addLowerDirectoryRecord(patRec, studyRec);
        }
        Attributes seriesRec = writer.findSeriesRecord(studyRec, seruid);
        if (seriesRec == null) {
          seriesRec =
              DicomDirLoader.RecordFactory.createRecord(
                  RecordType.SERIES, null, dataset, null, null);
          /*
           * Icon Image Sequence (0088,0200).This Icon Image is representative of the Series. It may or may
           * not correspond to one of the images of the Series.
           */
          if (seriesRec != null && node.getParent() instanceof DefaultMutableTreeNode treeNode) {
            if (treeNode.getUserObject() instanceof DicomSeries dicomSeries) {
              DicomImageElement midImage =
                  dicomSeries.getMedia(MediaSeries.MEDIA_POSITION.MIDDLE, null, null);
              Attributes iconItem = mkIconItem(midImage);
              if (iconItem != null) {
                seriesRec.newSequence(Tag.IconImageSequence, 1).add(iconItem);
              }
            }
          }
          writer.addLowerDirectoryRecord(studyRec, seriesRec);
        }
        Attributes instRec;
        if (writer.findLowerInstanceRecord(seriesRec, false, iuid) == null) {
          instRec =
              DicomDirLoader.RecordFactory.createRecord(
                  dataset, fmi, writer.toFileIDs(destinationFile));
          writer.addLowerDirectoryRecord(seriesRec, instRec);
        }
      } else {
        if (writer.findRootInstanceRecord(false, miuid) == null) {
          Attributes instRec =
              DicomDirLoader.RecordFactory.createRecord(
                  dataset, fmi, writer.toFileIDs(destinationFile));
          writer.addRootDirectoryRecord(instRec);
        }
      }
    }
    return true;
  }

  public static String makeFileIDs(String uid) {
    if (uid != null) {
      return Integer.toHexString(uid.hashCode());
    }
    return null;
  }

  public static Attributes mkIconItem(DicomImageElement image) {
    if (image == null) {
      return null;
    }
    PlanarImage thumbnail = null;
    PlanarImage imgPl = image.getImage(null);
    if (imgPl != null) {
      SimpleOpManager manager = new SimpleOpManager();
      manager.addImageOperationAction(new WindowAndPresetsOp());
      manager.setParamValue(WindowOp.OP_NAME, WindowOp.P_IMAGE_ELEMENT, image);
      manager.setParamValue(WindowOp.OP_NAME, ActionW.IMAGE_PIX_PADDING.cmd(), true);
      manager.setParamValue(WindowOp.OP_NAME, ActionW.DEFAULT_PRESET.cmd(), true);

      ZoomOp rectifyZoomOp = image.getRectifyAspectRatioZoomOp();
      if (rectifyZoomOp != null) {
        manager.addImageOperationAction(rectifyZoomOp);
      }
      manager.setFirstNode(imgPl);
      thumbnail =
          ImageIOHandler.buildThumbnail(
              manager.process().orElse(null), new Dimension(128, 128), true);
    }

    if (thumbnail == null) {
      return null;
    }
    int w = thumbnail.width();
    int h = thumbnail.height();

    String pmi = TagD.getTagValue(image, Tag.PhotometricInterpretation, String.class);
    if (thumbnail.channels() >= 3) {
      pmi = "PALETTE COLOR"; // NON-NLS
    }

    byte[] iconPixelData = new byte[w * h];
    Attributes iconItem = new Attributes();

    if ("PALETTE COLOR".equals(pmi)) { // NON-NLS
      BufferedImage bi =
          ImageConversion.convertTo(
              ImageConversion.toBufferedImage(thumbnail), BufferedImage.TYPE_BYTE_INDEXED);
      IndexColorModel cm = (IndexColorModel) bi.getColorModel();
      int[] lutDesc = {cm.getMapSize(), 0, 8};
      byte[] r = new byte[lutDesc[0]];
      byte[] g = new byte[lutDesc[0]];
      byte[] b = new byte[lutDesc[0]];
      cm.getReds(r);
      cm.getGreens(g);
      cm.getBlues(b);
      iconItem.setInt(Tag.RedPaletteColorLookupTableDescriptor, VR.US, lutDesc);
      iconItem.setInt(Tag.GreenPaletteColorLookupTableDescriptor, VR.US, lutDesc);
      iconItem.setInt(Tag.BluePaletteColorLookupTableDescriptor, VR.US, lutDesc);
      iconItem.setBytes(Tag.RedPaletteColorLookupTableData, VR.OW, r);
      iconItem.setBytes(Tag.GreenPaletteColorLookupTableData, VR.OW, g);
      iconItem.setBytes(Tag.BluePaletteColorLookupTableData, VR.OW, b);

      Raster raster = bi.getRaster();
      for (int y = 0, i = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x, ++i) {
          iconPixelData[i] = (byte) raster.getSample(x, y, 0);
        }
      }
    } else {
      pmi = "MONOCHROME2";
      thumbnail.get(0, 0, iconPixelData);
    }
    iconItem.setString(Tag.PhotometricInterpretation, VR.CS, pmi);
    iconItem.setInt(Tag.Rows, VR.US, h);
    iconItem.setInt(Tag.Columns, VR.US, w);
    iconItem.setInt(Tag.SamplesPerPixel, VR.US, 1);
    iconItem.setInt(Tag.BitsAllocated, VR.US, 8);
    iconItem.setInt(Tag.BitsStored, VR.US, 8);
    iconItem.setInt(Tag.HighBit, VR.US, 7);
    iconItem.setBytes(Tag.PixelData, VR.OW, iconPixelData);
    return iconItem;
  }
}
