/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.gui.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.html.HTMLEditorKit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SafeHtmlKitTest {

  @TempDir Path tmp;

  /**
   * Security: Swing creates the class named by an object tag and calls its setters, which is enough
   * to create or empty a file with a class of the JDK alone (GHSA-8c27-qgqg-fjp3).
   */
  @Test
  void anObjectTagCreatesNoJavaObject() throws Exception {
    Path marker = tmp.resolve("marker.txt");
    System.setProperty(Probe.KEY, marker.toString());
    String html =
        "<html><body>1.2.3<object classid=\"" // NON-NLS
            + Probe.class.getName()
            + "\"><param name=\"text\" value=\"x\"></object>" // NON-NLS
            + "<input type=\"text\"><img src=\"http://127.0.0.1:9/a.png\"></body></html>"; // NON-NLS
    try {
      SwingUtilities.invokeAndWait(
          () -> {
            JTextPane pane = new JTextPane();
            pane.setEditorKit(new SafeHtmlKit());
            pane.setEditable(false);
            pane.setText(html);
            pane.setSize(400, 200);
            pane.doLayout();
            pane.paint(new BufferedImage(400, 200, BufferedImage.TYPE_INT_RGB).getGraphics());
            assertEquals(0, pane.getComponentCount());
          });
    } finally {
      System.clearProperty(Probe.KEY);
    }
    assertFalse(Files.exists(marker));
  }

  @Test
  void onlyAnImageOfTheApplicationIsShown() {
    assertTrue(SafeHtmlKit.isEmbeddedImage("jar:file:/opt/weasis/app/a.jar!/icon/a.png"));
    assertFalse(SafeHtmlKit.isEmbeddedImage("jar:file://server/share/a.jar!/a.png"));
    assertFalse(SafeHtmlKit.isEmbeddedImage("http://server/a.png"));
    assertFalse(SafeHtmlKit.isEmbeddedImage("jar:http://server/a.jar!/a.png"));
    assertFalse(SafeHtmlKit.isEmbeddedImage("file:////server/share/a.png"));
    assertFalse(SafeHtmlKit.isEmbeddedImage("a.png"));
    assertFalse(SafeHtmlKit.isEmbeddedImage(null));
  }

  @Test
  void aTextFromOutsideIsNeverReadAsHtml() {
    Object[] lines =
        GuiUtils.plainMessage("<html><img src=\"http://server/a.png\">\nsecond"); // NON-NLS
    assertEquals(2, lines.length);
    for (Object line : lines) {
      assertEquals(
          null,
          ((javax.swing.JLabel) line)
              .getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey));
    }
    assertEquals(0, GuiUtils.plainMessage(null).length);
    assertEquals(
        "&lt;img src=x&gt; &amp; more", GuiUtils.escapeHtml("<img src=x> & more")); // NON-NLS
    assertEquals("", GuiUtils.escapeHtml(null));
  }

  /** Security: the styles of a page load nothing from an address. */
  @Test
  void theStylesOfAPageLoadNothing() throws Exception {
    Set<String> requested = ConcurrentHashMap.newKeySet();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        ex -> {
          requested.add(ex.getRequestURI().getPath());
          ex.sendResponseHeaders(404, -1);
          ex.close();
        });
    server.start();
    String url = "http://127.0.0.1:" + server.getAddress().getPort();
    String html =
        """
        <html><head><link rel="stylesheet" type="text/css" href="%1$s/link.css">
        <style>@import url(%1$s/import.css); p { background-image: url(%1$s/style.png) }</style>
        </head><body background="%1$s/body.png"><p>text</p>
        <ul style="list-style-image: url(%1$s/list.png)"><li>item</li></ul></body></html>
        """
            .formatted(url);
    try {
      show(new HTMLEditorKit(), html);
      assertFalse(requested.isEmpty(), "the page of this test loads nothing with Swing itself");
      requested.clear();
      show(new SafeHtmlKit(), html);
      assertEquals(Set.of(), requested);
    } finally {
      server.stop(0);
    }
  }

  private static void show(HTMLEditorKit kit, String html) throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          JTextPane pane = new JTextPane();
          pane.setEditorKit(kit);
          pane.setText(html);
          pane.setSize(400, 200);
          pane.doLayout();
          pane.paint(new BufferedImage(400, 200, BufferedImage.TYPE_INT_RGB).getGraphics());
        });
  }

  /** Security: a DICOM value in a label, a cell or a tooltip shows as it is written. */
  @Test
  void aValueInALabelOrACellIsNeverHtml() {
    String value = "<html><b>name</b>"; // NON-NLS
    JLabel label = GuiUtils.disableHtml(new JLabel());
    label.setText(value);
    assertNull(label.getClientProperty(BasicHTML.propertyKey));

    JTable table = new JTable(new Object[][] {{value}}, new Object[] {"a"});
    GuiUtils.disableCellHtml(table);
    JComponent cell = (JComponent) table.prepareRenderer(table.getCellRenderer(0, 0), 0, 0);
    assertNull(cell.getClientProperty(BasicHTML.propertyKey));

    assertEquals("<html>&lt;html&gt;&lt;b&gt;name&lt;/b&gt;</html>", GuiUtils.plainText(value));
    assertEquals("a < b", GuiUtils.plainText("a < b"));
    assertNull(GuiUtils.plainText(null));
  }

  /** A component that leaves a trace when Swing creates it. */
  public static class Probe extends javax.swing.JLabel {
    static final String KEY = "weasis.test.safe.html.marker"; // NON-NLS

    public Probe() {
      try {
        Files.writeString(Path.of(System.getProperty(KEY)), "created"); // NON-NLS
      } catch (Exception e) {
        throw new IllegalStateException(e);
      }
    }
  }
}
