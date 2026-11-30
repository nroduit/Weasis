/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wave;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JPanel;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.weasis.opencv.natives.NativeLibrary;
import org.weasis.opencv.waveform.NativeWaveformReader;
import org.weasis.opencv.waveform.WaveformSampleInterpretation;

/** The display of the recordings shown as traces: EEG, EMG, EOG, respiration, body position. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class TraceDisplayTest {

  private static final double PX_PER_MM = 4;
  private static final int FS = 100;

  @BeforeAll
  static void setUp() {
    for (String key : new String[] {"Red", "Yellow", "Green", "Blue", "Grey", "GreyInline"}) {
      javax.swing.UIManager.put("Actions." + key, Color.ORANGE); // NON-NLS
    }
  }

  private static void loadOpenCV() {
    try {
      NativeLibrary.loadLibraryFromLibraryName();
      return;
    } catch (UnsatisfiedLinkError e) {
      // fall through to the sibling module
    }
    String arch = System.getProperty("os.arch");
    String cpu = "amd64".equals(arch) ? "x86-64" : "aarch64".equals(arch) ? "aarch64" : null;
    Path lib =
        cpu == null
            ? null
            : Path.of("..", "..", "weasis-opencv", "weasis-opencv-core-linux-" + cpu)
                .resolve(Path.of("target", "classes", "natives", "libopencv_java.so"));
    Assumptions.assumeTrue(
        lib != null && Files.isRegularFile(lib), "OpenCV native library not available");
    NativeLibrary.loadLibraryFromAbsolutePath(lib);
  }

  /** A channel definition: an EEG electrode in microvolts, or a channel without sensitivity. */
  private static Attributes definition(String label, String meaning, Double sensitivity) {
    Attributes dcm = new Attributes();
    Attributes source = new Attributes();
    source.setString(Tag.CodeValue, VR.SH, "7:1041");
    source.setString(Tag.CodingSchemeDesignator, VR.SH, "MDC");
    source.setString(Tag.CodeMeaning, VR.LO, meaning);
    dcm.newSequence(Tag.ChannelSourceSequence, 1).add(source);
    if (label != null) {
      dcm.setString(Tag.ChannelLabel, VR.SH, label);
    }
    if (sensitivity != null) {
      dcm.setDouble(Tag.ChannelSensitivity, VR.DS, sensitivity);
      Attributes unit = new Attributes();
      unit.setString(Tag.CodeValue, VR.SH, "uV");
      unit.setString(Tag.CodingSchemeDesignator, VR.SH, "UCUM");
      unit.setString(Tag.CodeMeaning, VR.LO, "microvolt");
      dcm.newSequence(Tag.ChannelSensitivityUnitsSequence, 1).add(unit);
    }
    return dcm;
  }

  private static WaveView traceView() {
    WaveView view = Mockito.mock(WaveView.class);
    Mockito.when(view.isTraceLayout()).thenReturn(true);
    Mockito.when(view.getMvCells()).thenReturn(4);
    Mockito.when(view.getSeconds()).thenReturn(10.0);
    Mockito.when(view.getSamplesPerSecond()).thenReturn(FS);
    Mockito.when(view.getZoomRatio()).thenReturn(1.0);
    Mockito.when(view.getFilter()).thenReturn(SignalFilter.NONE);
    Mockito.when(view.palette()).thenReturn(WavePalette.LIGHT);
    Mockito.when(view.getLinkedCursorSample()).thenReturn(-1);
    Mockito.when(view.getFilter(Mockito.any(ChannelDefinition.class)))
        .thenReturn(SignalFilter.NONE);
    Mockito.when(view.getPixelPerMm()).thenReturn(PX_PER_MM);
    Mockito.when(view.getPixelsPerSecond()).thenReturn(100.0);
    Mockito.when(view.getCurrentFormat()).thenReturn(Format.DEFAULT);
    return view;
  }

  private static BufferedImage paint(LeadPanel lead, int width, int height) {
    lead.setTime(0, Integer.MAX_VALUE);
    lead.setPreferredSize(new Dimension(width, height));
    lead.setSize(width, height);
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    Graphics2D g2 = image.createGraphics();
    try {
      lead.paintComponent(g2);
    } finally {
      g2.dispose();
    }
    return image;
  }

  /** The first and the last row of an image column holding a pixel accepted by the test. */
  private static int[] extent(BufferedImage image, int x, java.util.function.IntPredicate test) {
    int top = -1;
    int bottom = -1;
    for (int y = 0; y < image.getHeight(); y++) {
      if (test.test(image.getRGB(x, y))) {
        if (top < 0) {
          top = y;
        }
        bottom = y;
      }
    }
    return new int[] {top, bottom};
  }

  private static boolean dark(int rgb) {
    return ((rgb >> 16) & 0xFF) < 60 && ((rgb >> 8) & 0xFF) < 60 && (rgb & 0xFF) < 60;
  }

  private static boolean blue(int rgb) {
    return ((rgb >> 16) & 0xFF) < 80 && (rgb & 0xFF) > 150;
  }

  @Test
  void a_trace_channel_is_named_by_its_label_then_by_its_source() {
    assertEquals("Fp1-F7", ChannelDefinition.title(definition("Fp1-F7", "Fp1", 1.0)));
    assertEquals("Fp1", ChannelDefinition.title(definition(null, "Fp1", 1.0)));
    assertEquals("Fp1", ChannelDefinition.title(definition("  ", "Fp1", 1.0)));
    assertNull(ChannelDefinition.title(new Attributes()));
    // never matched with a lead of the 12-lead ECG
    ChannelDefinition channel = new ChannelDefinition(definition("II", "x", 1.0), 0, "II");
    org.junit.jupiter.api.Assertions.assertNotSame(Lead.II, channel.getLead());
    assertEquals("II", channel.getTitle());
  }

  @Test
  void a_trace_voltage_is_displayed_in_microvolts() {
    ChannelDefinition channel = new ChannelDefinition(definition("Fp1", "Fp1", 0.5), 0, "Fp1");
    assertEquals("mV", channel.getDisplayUnit());
    assertEquals(0.05, channel.toDisplay(channel.toPhysical(100)), 1e-12);
    channel.setMicrovolts(true);
    assertTrue(channel.isMicrovolts());
    assertEquals("µV", channel.getDisplayUnit());
    assertEquals(50, channel.toDisplay(channel.toPhysical(100)), 1e-12);
    // a channel without sensitivity holds no quantity: nothing to show in microvolts
    ChannelDefinition codes = new ChannelDefinition(definition("Position", "p", null), 0, "P");
    codes.setMicrovolts(true);
    assertFalse(codes.isMicrovolts());
    assertFalse(codes.isCalibrated());
  }

  @Test
  void a_channel_of_unsigned_32_bit_samples_adds_the_offset_of_the_reader() {
    ChannelDefinition channel = new ChannelDefinition(definition("Fp1", "Fp1", 0.5), 0, "Fp1");
    channel.setMicrovolts(true);
    channel.setRawOffset(2147483648.0);
    // stored 3 000 000 000 is kept as 3 000 000 000 - 2^31
    int raw = (int) (3_000_000_000L - 2_147_483_648L);
    assertEquals(1.5e9, channel.toPhysical(raw), 1e-3);
    assertEquals(1.5e9, channel.toAbsolute(raw), 1e-3);
    // a Channel Maximum Value of 0xFFFFFFFF, read as -1, is the largest raw sample
    assertEquals(Integer.MAX_VALUE, channel.storedToRaw(-1));
    assertEquals(Integer.MIN_VALUE, channel.storedToRaw(0));
    channel.setRawOffset(0);
    assertEquals(-1, channel.storedToRaw(-1));
  }

  @Test
  void an_enumerated_channel_gives_the_label_of_its_values() {
    ChannelDefinition channel = new ChannelDefinition(definition("Position", "p", null), 0, "P");
    assertFalse(channel.isEnumerated());
    channel.setValueLabels(new String[] {"Supine", "Left", "Prone", "Right", "Upright"});
    assertTrue(channel.isEnumerated());
    assertEquals("Supine", channel.getValueLabel(0));
    assertEquals("Upright", channel.getValueLabel(4));
    assertNull(channel.getValueLabel(255));
    assertNull(channel.getValueLabel(-1));
  }

  @Test
  void the_automatic_sensitivity_is_the_smallest_usual_one_that_fits() {
    assertEquals(10, WaveView.autoSensitivity(50, 5)); // 10 µV/mm exactly
    assertEquals(15, WaveView.autoSensitivity(55, 5)); // 11 µV/mm needed
    assertEquals(7, WaveView.autoSensitivity(30, 5)); // 6 µV/mm needed
    assertEquals(1, WaveView.autoSensitivity(0.5, 5));
    assertEquals(10, WaveView.autoSensitivity(0, 5), "no signal: a usual value");
    assertEquals(10, WaveView.autoSensitivity(50, 0), "before the layout: a usual value");
    assertEquals(10000, WaveView.autoSensitivity(40000, 5), "beyond the list: a round value");
  }

  @Test
  void trace_rows_share_the_viewport_between_a_smallest_and_a_largest_height() {
    assertEquals(40, WaveLayoutManager.traceRowHeight(840, 21, PX_PER_MM));
    assertEquals(20, WaveLayoutManager.traceRowHeight(840, 64, PX_PER_MM), "5 mm at least");
    assertEquals(160, WaveLayoutManager.traceRowHeight(840, 1, PX_PER_MM), "40 mm at most");
  }

  @Test
  void a_chosen_number_of_rows_shares_the_viewport_whatever_the_row_limits() {
    assertEquals(105, WaveLayoutManager.traceRowHeight(840, 64, 8, PX_PER_MM));
    assertEquals(840, WaveLayoutManager.traceRowHeight(840, 64, 1, PX_PER_MM));
    // more rows asked than channels: the channels share the viewport
    assertEquals(210, WaveLayoutManager.traceRowHeight(840, 4, 32, PX_PER_MM));
    assertEquals(
        WaveLayoutManager.traceRowHeight(840, 21, PX_PER_MM),
        WaveLayoutManager.traceRowHeight(840, 21, 0, PX_PER_MM),
        "0: all the rows within their limits");
    assertEquals(
        WaveLayoutManager.MIN_CHOSEN_ROW_HEIGHT,
        WaveLayoutManager.traceRowHeight(100, 64, 32, PX_PER_MM));
  }

  @Test
  void a_page_fills_the_viewport_and_a_speed_ends_it() {
    WaveView view = traceView();
    Mockito.when(view.getSeconds()).thenReturn(3600.0);
    WaveLayoutManager manager = new WaveLayoutManager(view, 30, WaveLayoutManager.AUTO_AMPLITUDE);
    JPanel pane = new JPanel(manager);
    JPanel wrap = new JPanel();
    JPanel viewport = new JPanel();
    viewport.setSize(1500, 840);
    viewport.add(wrap);
    wrap.add(pane);
    WaveDataReadable data = Mockito.mock(WaveDataReadable.class);
    Mockito.when(data.getNbSamplesPerChannel()).thenReturn(3600 * FS);
    for (int i = 0; i < 6; i++) {
      String name = "E" + i;
      pane.add(
          name,
          new LeadPanel(view, data, new ChannelDefinition(definition(name, name, 1.0), i, name)));
    }
    manager.setPageSeconds(30);
    manager.setVisibleRows(3);
    Dimension preferred = manager.preferredLayoutSize(pane);
    assertEquals(50, manager.getPixelsPerSecond(), 1e-9, "30 s across 1500 px");
    assertEquals(3600 * 50, preferred.width);
    assertEquals(280, manager.getTraceRowHeight(), "three rows in 840 px");
    assertEquals(6 * 280, preferred.height);

    manager.setSpeed(30);
    assertEquals(0, manager.getPageSeconds());
    manager.preferredLayoutSize(pane);
    assertEquals(30 * WaveLayoutManager.pixelPerMm(1.0), manager.getPixelsPerSecond(), 1e-9);
  }

  @Test
  void the_time_step_is_in_seconds_or_a_share_of_the_page() {
    assertEquals(1, WaveView.timeStepSeconds(1, 10));
    assertEquals(0.2, WaveView.timeStepSeconds(0.2, 10));
    assertEquals(10, WaveView.timeStepSeconds(WaveView.STEP_PAGE, 10));
    assertEquals(15, WaveView.timeStepSeconds(WaveView.STEP_HALF_PAGE, 30));
    assertEquals("10 s", ToolPanel.duration(10));
    assertEquals("2 min", ToolPanel.duration(120));
  }

  @Test
  void the_trace_layout_stacks_one_row_per_channel_without_gutter() {
    WaveView view = traceView();
    Mockito.when(view.getSeconds()).thenReturn(60.0);
    WaveLayoutManager manager = new WaveLayoutManager(view, 30, WaveLayoutManager.AUTO_AMPLITUDE);
    JPanel pane = new JPanel(manager);
    JPanel wrap = new JPanel();
    JPanel viewport = new JPanel();
    viewport.setSize(1600, 840);
    viewport.add(wrap);
    wrap.add(pane);
    WaveDataReadable data = Mockito.mock(WaveDataReadable.class);
    Mockito.when(data.getNbSamplesPerChannel()).thenReturn(60 * FS);
    List<LeadPanel> rows = new ArrayList<>();
    for (int i = 0; i < 21; i++) {
      String name = "E" + i;
      ChannelDefinition channel = new ChannelDefinition(definition(name, name, 1.0), i, name);
      LeadPanel panel = new LeadPanel(view, data, channel);
      pane.add(name, panel);
      rows.add(panel);
    }
    Dimension preferred = manager.preferredLayoutSize(pane);
    pane.setSize(preferred);
    manager.layoutContainer(pane);

    double ratio = WaveLayoutManager.pixelPerMm(1.0);
    int rowHeight = WaveLayoutManager.traceRowHeight(840, 21, ratio);
    assertEquals(rowHeight, manager.getTraceRowHeight());
    assertEquals(21 * rowHeight, preferred.height);
    // 60 s at 30 mm/s, nothing left of the time origin
    assertEquals(30 * ratio, manager.getPixelsPerSecond(), 1e-9);
    assertEquals(Math.round(60 * 30 * ratio), preferred.width);
    for (int i = 0; i < rows.size(); i++) {
      assertEquals(0, rows.get(i).getX());
      assertEquals(i * rowHeight, rows.get(i).getY());
      assertEquals(preferred.width, rows.get(i).getWidth());
    }
  }

  @Test
  void a_voltage_trace_follows_the_sensitivity_in_microvolts_per_millimeter() {
    loadOpenCV();
    int samples = 10 * FS;
    ByteBuffer buf = ByteBuffer.allocate(2 * samples).order(ByteOrder.LITTLE_ENDIAN);
    for (int i = 0; i < samples; i++) {
      buf.putShort((short) Math.round(100 * Math.sin(2 * Math.PI * i / FS))); // 1 Hz, ±100
    }
    buf.flip();
    WaveformWindowData data =
        new WaveformWindowData(
            NativeWaveformReader.ofMemory(buf, 1, WaveformSampleInterpretation.SS, false, FS));
    try {
      // 0.5 µV per stored unit: ±50 µV, 10 mm peak to peak at 10 µV/mm, 5 mm at 20 µV/mm
      ChannelDefinition channel = new ChannelDefinition(definition("Fp1", "Fp1", 0.5), 0, "Fp1");
      channel.setMicrovolts(true);
      WaveView view = traceView();
      LeadPanel lead = new LeadPanel(view, data, channel);
      for (double sensitivity : new double[] {10, 20}) {
        Mockito.when(view.getTraceSensitivity()).thenReturn(sensitivity);
        BufferedImage image = paint(lead, 1000, 120);
        int top = Integer.MAX_VALUE;
        int bottom = -1;
        for (int x = 50; x < 950; x++) {
          int[] rows = extent(image, x, TraceDisplayTest::dark);
          if (rows[0] >= 0) {
            top = Math.min(top, rows[0]);
            bottom = Math.max(bottom, rows[1]);
          }
        }
        double expected = 100 / sensitivity * PX_PER_MM;
        assertEquals(expected, bottom - top, 3, sensitivity + " µV/mm");
        assertEquals(60, (top + bottom) / 2.0, 2, "around the middle of the row");
        // traces are drawn on white, not on the gray of the ECG paper
        assertEquals(0xFFFFFF, image.getRGB(5, 3) & 0xFFFFFF);
      }
    } finally {
      data.close();
    }
  }

  @Test
  void a_trace_paints_on_a_vector_page() {
    loadOpenCV();
    ByteBuffer buf = ByteBuffer.allocate(2 * FS).order(ByteOrder.LITTLE_ENDIAN);
    for (int i = 0; i < FS; i++) {
      buf.putShort((short) (i % 50));
    }
    buf.flip();
    WaveformWindowData data =
        new WaveformWindowData(
            NativeWaveformReader.ofMemory(buf, 1, WaveformSampleInterpretation.SS, false, FS));
    try {
      ChannelDefinition channel = new ChannelDefinition(definition("Fp1", "Fp1", 1.0), 0, "Fp1");
      channel.setMicrovolts(true);
      WaveView view = traceView();
      Mockito.when(view.getTraceSensitivity()).thenReturn(10.0);
      Mockito.when(view.isPaperRendering()).thenReturn(true);
      LeadPanel lead = new LeadPanel(view, data, channel);
      lead.setTime(0, Integer.MAX_VALUE);
      lead.setSize(200, 80);
      // a vector graphics (PDF export) has no rendering hint to restore after the paint
      de.erichseifert.vectorgraphics2d.VectorGraphics2D g2 =
          new de.erichseifert.vectorgraphics2d.VectorGraphics2D();
      lead.paintComponent(g2);
      assertTrue(g2.getCommands().iterator().hasNext());
    } finally {
      data.close();
    }
  }

  @Test
  void an_enumerated_channel_is_drawn_as_steps_with_a_gap_for_undefined_values() {
    loadOpenCV();
    int samples = 10 * FS;
    ByteBuffer buf = ByteBuffer.allocate(samples);
    for (int i = 0; i < samples; i++) {
      // 3 s supine, 3 s upright, 2 s undefined, 2 s prone
      buf.put((byte) (i < 300 ? 0 : i < 600 ? 4 : i < 800 ? 255 : 2));
    }
    buf.flip();
    WaveformWindowData data =
        new WaveformWindowData(
            NativeWaveformReader.ofMemory(buf, 1, WaveformSampleInterpretation.UB, false, FS));
    try {
      ChannelDefinition channel = new ChannelDefinition(definition("Position", "p", null), 0, "P");
      channel.setValueLabels(new String[] {"Supine", "Left", "Prone", "Right", "Upright"});
      LeadPanel lead = new LeadPanel(traceView(), data, channel);
      BufferedImage image = paint(lead, 1000, 100); // 100 px per second, five levels of 20 px
      assertEquals(10, extent(image, 150, TraceDisplayTest::blue)[1], 2, "supine at the top");
      assertEquals(90, extent(image, 450, TraceDisplayTest::blue)[0], 2, "upright at the bottom");
      assertEquals(-1, extent(image, 700, TraceDisplayTest::blue)[0], "undefined: nothing");
      assertEquals(50, extent(image, 900, TraceDisplayTest::blue)[0], 2, "prone in the middle");
      // the step from supine to upright is joined
      int[] riser = extent(image, 300, TraceDisplayTest::blue);
      assertTrue(riser[0] <= 12 && riser[1] >= 88, "riser between the two levels");
    } finally {
      data.close();
    }
  }
}
