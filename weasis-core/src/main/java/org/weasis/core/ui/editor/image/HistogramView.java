/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.SpinnerNumberModel;
import org.opencv.core.Mat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.Messages;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.image.ImageOpNode;
import org.weasis.core.api.image.OpManager;
import org.weasis.core.api.image.PseudoColorOp;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.image.util.MeasurableLayer;
import org.weasis.core.api.image.util.WindLevelParameters;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.ui.editor.SeriesViewer;
import org.weasis.core.ui.editor.SeriesViewerEvent;
import org.weasis.core.ui.editor.SeriesViewerEvent.EVENT;
import org.weasis.core.ui.editor.SeriesViewerListener;
import org.weasis.core.ui.editor.image.HistogramData.Model;
import org.weasis.core.ui.editor.image.dockable.MeasureTool;
import org.weasis.core.ui.model.graphic.AbstractDragGraphicArea;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.graphic.GraphicSelectionListener;
import org.weasis.core.ui.model.graphic.imp.area.SelectGraphic;
import org.weasis.core.ui.model.utils.MeasureFormat;
import org.weasis.core.ui.model.utils.bean.MeasureItem;
import org.weasis.core.ui.util.MeasureTables;
import org.weasis.core.ui.util.SimpleTableModel;
import org.weasis.core.util.StringUtil;
import org.weasis.opencv.data.PlanarImage;
import org.weasis.opencv.op.lut.ByteLut;
import org.weasis.opencv.op.lut.WlParams;

public class HistogramView extends JComponent
    implements SeriesViewerListener, GraphicSelectionListener {

  private static final Logger LOGGER = LoggerFactory.getLogger(HistogramView.class);

  private final JPanel view = new JPanel();
  private final JPanel histView = new JPanel();
  private final SeriesViewer<?> viewer;
  private final JSpinner spinnerBins = new JSpinner(new SpinnerNumberModel(256, 64, 4096, 8));

  private ViewCanvas<?> view2DPane;

  private final ItemListener modelListener =
      e -> {
        if (e.getStateChange() == ItemEvent.SELECTED) {
          buildHistogram();
          repaint();
        }
      };
  private final JComboBox<Model> jComboBoxImgChannel = new JComboBox<>();
  private AbstractDragGraphicArea selectedGraphic;

  public HistogramView(SeriesViewer<?> viewer) {
    this.viewer = viewer;
    setLayout(new BorderLayout());
    view.setLayout(new BorderLayout());
    add(view, BorderLayout.CENTER);
    setPreferredSize(GuiUtils.getDimension(400, 300));
    setMinimumSize(GuiUtils.getDimension(150, 50));
  }

  @Override
  public void changingViewContentEvent(SeriesViewerEvent event) {
    EVENT type = event.getEventType();
    if (event.getSeriesViewer() == viewer) {
      if (EVENT.SELECT.equals(type) || EVENT.LAYOUT.equals(type)) {
        updatePane(event);
      } else if (EVENT.WIN_LEVEL.equals(type)) {
        if (view2DPane == null) {
          updatePane(event);
        } else {
          WindLevelParameters p = getWinLeveParameters();
          for (int i = 0; i < histView.getComponentCount(); i++) {
            Component c = histView.getComponent(i);
            if (c instanceof ChannelHistogramPanel histogramPanel) {
              histogramPanel.setWindLevelParameters(p);
              histogramPanel.getData().updateVoiLut(view2DPane);
            }
          }
        }
      } else if (EVENT.LUT.equals(type)) {
        WlParams p = getWinLeveParameters();
        if (p == null) {
          return;
        }
        PlanarImage imageSource = view2DPane.getSourceImage();
        int channels = imageSource.channels();
        Model colorModel = getSelectedColorModel(channels);
        DisplayByteLut[] lut = getLut(p, colorModel);
        for (int i = 0; i < histView.getComponentCount(); i++) {
          Component c = histView.getComponent(i);
          if (c instanceof ChannelHistogramPanel histogramPanel) {
            histogramPanel.setLut(lut[i]);
          }
        }
      }
    }
  }

  private void updatePane(SeriesViewerEvent event) {
    if (event.getSeriesViewer() instanceof ImageViewerPlugin) {
      view2DPane = ((ImageViewerPlugin<?>) event.getSeriesViewer()).getSelectedViewCanvas();
      displayHistogram();
    } else {
      view2DPane = null;
    }
  }

  private void displayHistogram() {
    buildLayout();
    buildHistogram();
    repaint();
  }

  private void buildLayout() {
    view.removeAll();
    if (view2DPane != null && view2DPane.getSourceImage() != null) {
      PlanarImage imageSource = view2DPane.getSourceImage();
      int channels = imageSource.channels();

      histView.setLayout(new BoxLayout(histView, BoxLayout.Y_AXIS));

      JPanel headerPanel = new JPanel();
      headerPanel.setLayout(new BoxLayout(headerPanel, BoxLayout.Y_AXIS));
      headerPanel.setBorder(
          BorderFactory.createCompoundBorder(
              GuiUtils.getEmptyBorder(10, 7, 7, 7),
              GuiUtils.getTitledBorder(Messages.getString("HistogramView.histoParams"))));

      JPanel row1 = new JPanel();
      row1.add(new JLabel(Bundles.field(Messages.getString("HistogramView.channel"))));

      jComboBoxImgChannel.removeItemListener(modelListener);
      Model oldColorModel = (Model) jComboBoxImgChannel.getSelectedItem();
      int oldModelNumber = jComboBoxImgChannel.getItemCount();
      jComboBoxImgChannel.removeAllItems();
      Model[] vals = Model.values();
      int limit = channels > 1 ? imageSource.depth() > 1 ? 2 : vals.length : 1;
      for (int i = channels > 1 ? 1 : 0; i < limit; i++) {
        jComboBoxImgChannel.addItem(vals[i]);
      }
      if (channels > 1) {
        jComboBoxImgChannel.addItem(vals[0]);
      }

      if (oldColorModel != null && oldModelNumber == jComboBoxImgChannel.getItemCount()) {
        jComboBoxImgChannel.setSelectedItem(oldColorModel);
      }
      jComboBoxImgChannel.addItemListener(modelListener);

      row1.add(jComboBoxImgChannel);
      headerPanel.add(row1);

      JPanel row2 = new JPanel();
      row2.add(new JLabel(Bundles.field(Messages.getString("HistogramView.bins"))));
      GuiUtils.formatCheckAction(spinnerBins);
      row2.add(spinnerBins);
      spinnerBins.addChangeListener(e -> buildHistogram());
      row2.add(GuiUtils.boxHorizontalStrut(15));

      final JButton stats = new JButton(Messages.getString("HistogramView.stats"));
      stats.addActionListener((ActionEvent e) -> showStatistics());
      row2.add(stats);
      headerPanel.add(row2);

      view.add(headerPanel, BorderLayout.NORTH);
      view.add(histView, BorderLayout.CENTER);
    }
  }

  private void showStatistics() {
    if (view2DPane == null || histView.getComponentCount() == 0) {
      return;
    }

    ChannelHistogramPanel[] hist = new ChannelHistogramPanel[histView.getComponentCount()];
    for (int i = 0; i < hist.length; i++) {
      Component c = histView.getComponent(i);
      if (c instanceof ChannelHistogramPanel panel) {
        hist[i] = panel;
      }
    }
    if (hist.length == 0) {
      return;
    }

    List<MeasureItem> measList = new ArrayList<>();
    for (int i = 0; i < hist.length; i++) {
      Integer channel = hist.length == 1 ? null : i;
      measList.addAll(ImageRegionStatistics.getStatistics(hist[i].getData(), channel, i == 0));
    }

    JPanel tableContainer = buildStatisticsTable(measList, hist[0].getData().getLayer());
    JOptionPane.showMessageDialog(
        spinnerBins,
        tableContainer,
        Messages.getString("HistogramView.stats"),
        JOptionPane.PLAIN_MESSAGE,
        null);
  }

  /**
   * @param layer image the statistics were computed on: it tells how finely its values can be
   *     shown, {@code null} when unknown
   */
  public static JPanel buildStatisticsTable(List<MeasureItem> measList, MeasurableLayer layer) {
    JPanel tableContainer = new JPanel(new BorderLayout());
    String[] headers = {
      Messages.getString("MeasureTool.param"), Messages.getString("MeasureTool.val")
    };
    JTable jtable =
        MeasureTool.createMultipleRenderingTable(
            new SimpleTableModel(headers, MeasureTool.getLabels(measList)));
    MeasureFormat format = new MeasureFormat(layer, null, MeasureTool.viewSetting.getDecimals());
    jtable
        .getColumnModel()
        .getColumn(1)
        .setCellRenderer(MeasureTables.valueRenderer(measList, format));
    MeasureTables.installCopyMenu(jtable);
    MeasureTables.fit(jtable, tableContainer);
    return tableContainer;
  }

  private WindLevelParameters getWinLeveParameters() {
    if (view2DPane != null) {
      OpManager dispOp = view2DPane.getDisplayOpManager();
      Optional<ImageOpNode> wlOp = dispOp.getNode(WindowOp.OP_NAME);
      if (wlOp.isPresent() && wlOp.get() instanceof WindowOp windowOp) {
        return windowOp.getWindLevelParameters();
      }
    }
    return null;
  }

  private DisplayByteLut[] getLut(WlParams p, Model colorModel) {
    DisplayByteLut[] lut = null;
    if (view2DPane != null) {
      int channels = view2DPane.getSourceImage().channels();
      if (channels == 1) {
        DisplayByteLut disLut = buildDisplayByteLut(view2DPane);
        if (disLut == null) {
          disLut = new DisplayByteLut(Model.GRAY.getByteLut()[0]);
        }
        disLut.setInvert(p.isInverseLut());
        lut = new DisplayByteLut[] {disLut};
      }
    }

    if (lut == null) {
      ByteLut[] l = colorModel.getByteLut();
      lut = new DisplayByteLut[l.length];
      for (int i = 0; i < l.length; i++) {
        lut[i] = new DisplayByteLut(l[i]);
      }
    }
    return lut;
  }

  public static DisplayByteLut buildDisplayByteLut(ViewCanvas<?> view2DPane) {
    DisplayByteLut disLut = null;
    OpManager dispOp = view2DPane.getDisplayOpManager();
    Optional<ImageOpNode> lutOp = dispOp.getNode(PseudoColorOp.OP_NAME);
    if (lutOp.isPresent() && lutOp.get() instanceof PseudoColorOp pseudo) {
      ByteLut lutTable = (ByteLut) pseudo.getParam(PseudoColorOp.P_LUT);
      if (lutTable != null && lutTable.lutTable() != null) {
        disLut = new DisplayByteLut(lutTable);
      }
    }
    return disLut;
  }

  private Model getSelectedColorModel(int channels) {
    Model colorModel = (Model) jComboBoxImgChannel.getSelectedItem();
    if (colorModel == null) {
      colorModel = channels > 1 ? Model.RGB : Model.GRAY;
    }
    return colorModel;
  }

  private void buildHistogram() {
    if (view2DPane != null && view2DPane.getSourceImage() != null) {
      ChannelHistogramPanel[] old = new ChannelHistogramPanel[histView.getComponentCount()];
      for (int i = 0; i < old.length; i++) {
        Component c = histView.getComponent(i);
        if (c instanceof ChannelHistogramPanel channelHistogramPanel) {
          old[i] = channelHistogramPanel;
        }
      }
      histView.removeAll();

      WindLevelParameters p = getWinLeveParameters();
      if (p == null) {
        return;
      }
      MeasurableLayer layer = view2DPane.getMeasurableLayer();
      double pixMin = layer.getPixelMin();
      double pixMax = layer.getPixelMax();
      PlanarImage imageSource = view2DPane.getSourceImage();
      int channels = imageSource.channels();
      Model colorModel = getSelectedColorModel(channels);
      int[] selChannels = new int[channels];
      for (int i = 0; i < selChannels.length; i++) {
        selChannels[i] = i;
      }
      try {
        int nbins = (Integer) spinnerBins.getValue();
        List<Mat> imgPr = ImageRegionStatistics.prepareInputImages(selectedGraphic, layer);
        if (imgPr.size() > 1) {
          Mat srcImg = imgPr.get(0);
          Mat mask = imgPr.get(1);
          List<Mat> listHisto =
              HistogramData.computeHistogram(
                  srcImg, mask, nbins, selChannels, colorModel, pixMin, pixMax);

          ByteLut[] lut = colorModel.getByteLut();
          DisplayByteLut[] displut = getLut(p, colorModel);
          for (int i = 0; i < lut.length; i++) {
            ChannelHistogramPanel chartPanel;
            StringBuilder name = new StringBuilder(lut[i].name());
            name.append(StringUtil.SPACE);
            name.append(Messages.getString("HistogramView.histo"));
            if (StringUtil.hasText(layer.getPixelValueUnit())) {
              name.append(" [");
              name.append(layer.getPixelValueUnit());
              name.append("]");
            }
            if (i >= old.length || old[i] == null) {
              chartPanel = new ChannelHistogramPanel(name.toString());
            } else {
              chartPanel =
                  new ChannelHistogramPanel(
                      name.toString(),
                      old[i].isAccumulate(),
                      old[i].isLogarithmic(),
                      old[i].isShowIntensity());
            }
            histView.add(chartPanel);
            Mat h = listHisto.get(i);
            float[] histValues = new float[h.rows()];
            h.get(0, 0, histValues);
            HistogramData data =
                new HistogramData(histValues, displut[i], i, colorModel, p, pixMin, pixMax, layer);
            data.updateVoiLut(view2DPane);
            chartPanel.setHistogramBins(data);
          }
        }
      } catch (Exception e) {
        LOGGER.error("Build histogram", e);
      }
      histView.revalidate();
      histView.repaint();
    }
  }

  // TODO remove
  //  private void exportcsv(PlanarImage imageSource) {
  //    File csvOutputFile = new File("/tmp/" + "image" + ".csv"); // NON-NLS
  //    try (PrintWriter pw = new PrintWriter(csvOutputFile)) {
  //      short[] pix = new short[imageSource.width()];
  //      for (int i = 0; i < imageSource.height(); i++) {
  //        imageSource.get(i, 0, pix);
  //        IntStream is = IntStream.range(0, pix.length).map(k -> pix[k]);
  //        pw.println(is.mapToObj(String::valueOf).collect(Collectors.joining(",")));
  //      }
  //    } catch (FileNotFoundException e) {
  //      LOGGER.error("", e);
  //    }
  //  }

  @Override
  public void handle(List<Graphic> selectedGraphicList, MeasurableLayer layer) {
    AbstractDragGraphicArea g = null;

    if (selectedGraphicList != null
        && selectedGraphicList.size() == 1
        && selectedGraphicList.get(0) instanceof AbstractDragGraphicArea sel) {
      if (!(sel instanceof SelectGraphic)) {
        g = sel;
      }
    }
    boolean update = !Objects.equals(selectedGraphic, g);
    this.selectedGraphic = g;
    if (update) {
      buildHistogram();
    }
  }

  @Override
  public void updateMeasuredItems(List<MeasureItem> measureList) {
    if (selectedGraphic != null) {
      buildHistogram();
    }
  }
}
