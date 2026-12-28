/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.model.utils.bean;

import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.Messages;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.image.util.MeasurableLayer;
import org.weasis.core.api.image.util.Unit;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.model.AbstractGraphicModel;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.core.ui.model.graphic.DragGraphic;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.imp.XmlGraphicModel;
import org.weasis.core.ui.model.layer.LayerType;
import org.weasis.core.ui.serialize.XmlSerializer;
import org.weasis.core.ui.util.ViewNotification;

/**
 * The graphics cut or copied in the session, and the paste that puts them back on a view. One
 * instance is shared by every viewer, so a graphic copied in one container pastes in another.
 *
 * <p>What it holds are <b>detached copies taken at copy time</b>: editing the original afterwards
 * does not change what will be pasted, and a graphic that was cut survives the deletion of its
 * model. Each paste takes a further copy, so the same content can be pasted many times.
 *
 * <p>A copy also goes to the clipboard of the system, in two forms: the presentation XML of the
 * graphics under {@link #WEASIS_FLAVOR}, which another running Weasis pastes, and the measured
 * values as tab-separated text, which pastes into a report. A paste reads the Weasis form when
 * another instance put it there and the content of the session otherwise; anything else on the
 * clipboard (an image, a file, plain text) is never pasted as a graphic.
 */
public class GraphicClipboard {
  private static final Logger LOGGER = LoggerFactory.getLogger(GraphicClipboard.class);

  /** The graphics as the presentation XML of Weasis, for a paste in another instance. */
  public static final DataFlavor WEASIS_FLAVOR =
      new DataFlavor(
          "application/x-weasis-graphics+xml; class=java.lang.String", // NON-NLS
          "Weasis graphics"); // NON-NLS

  /** The XML this instance last put on the system clipboard: its own content needs no parsing. */
  private volatile String exported;

  /** Whether the content is shared with the other applications through the system clipboard. */
  private final boolean shared;

  /** A clipboard of the session alone, which never touches the clipboard of the system. */
  public GraphicClipboard() {
    this(false);
  }

  /**
   * @param shared true to offer every copy to the system clipboard and to paste what another Weasis
   *     put there; the clipboard of the viewers is shared, one made for a test is not
   */
  public GraphicClipboard(boolean shared) {
    this.shared = shared;
  }

  /** {@code cursor} or {@code inPlace}: where the paste shortcut puts the graphics. */
  public static final String P_PASTE_MODE = "weasis.draw.paste.mode";

  /** Image pixels a duplicate is offset by, so it does not hide the original. */
  public static final double DUPLICATE_OFFSET = 10.0;

  public enum PasteMode {
    /** The bounding box of the pasted graphics is centred on the cursor. */
    CURSOR,
    /** The graphics keep the image coordinates they had on the source image. */
    IN_PLACE
  }

  private final List<Graphic> graphics = new ArrayList<>();
  private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

  /** The clipboard content; never the live graphics of a model. */
  public synchronized List<Graphic> getGraphics() {
    return List.copyOf(graphics);
  }

  /**
   * @deprecated stores live model objects, so an edit of the original changes what is pasted. Use
   *     {@link #copy(List)}.
   */
  @Deprecated(since = "4.8.0", forRemoval = true)
  public void setGraphics(List<Graphic> graphics) { // NOSONAR copy() locks
    copy(graphics);
  }

  public synchronized boolean hasGraphics() {
    return !graphics.isEmpty();
  }

  /** True when a paste has something to put on a view. */
  public boolean hasContent() {
    return hasGraphics() || foreignXml() != null;
  }

  /** Replaces the content by detached copies of the given graphics. */
  public void copy(List<? extends Graphic> selection) {
    copy(selection, null);
  }

  /**
   * Replaces the content by detached copies of the given graphics and offers them to the other
   * applications.
   *
   * @param text the measured values of the selection as text, from {@link #valuesAsText}; null when
   *     there is none, and the system clipboard then carries the Weasis form alone
   */
  public void copy(List<? extends Graphic> selection, String text) {
    List<Graphic> detached = new ArrayList<>();
    if (selection != null) {
      for (Graphic graphic : selection) {
        if (graphic != null) {
          detached.add(graphic.copy());
        }
      }
    }
    synchronized (this) {
      graphics.clear();
      graphics.addAll(detached);
    }
    export(detached, text);
    fireChanged();
  }

  /**
   * The measured values of graphics as tab-separated lines under a header, one line per value: what
   * a copy leaves for a report or a spreadsheet.
   *
   * @return the text, or null when no graphic measures anything
   */
  public static String valuesAsText(ViewCanvas<?> view, List<? extends Graphic> selection) {
    if (view == null || selection == null) {
      return null;
    }
    MeasurableLayer layer = view.getMeasurableLayer();
    Unit unit =
        view.getActionValue(org.weasis.core.api.gui.util.ActionW.SPATIAL_UNIT.cmd())
                instanceof Unit u
            ? u
            : Unit.PIXEL;
    StringBuilder text = new StringBuilder();
    for (Graphic graphic : selection) {
      List<MeasureItem> items;
      try {
        items = graphic.computeMeasurements(layer, true, unit);
      } catch (RuntimeException e) {
        LOGGER.debug("No values for {}", graphic, e);
        continue;
      }
      if (items == null) {
        continue;
      }
      String name = graphic.getUIName();
      for (MeasureItem item : items) {
        if (item.getValue() instanceof Number number) {
          text.append(name)
              .append('\t')
              .append(item.getMeasurement().getName())
              .append('\t')
              .append(number.doubleValue())
              .append('\t')
              .append(item.getUnit() == null ? "" : item.getUnit())
              .append('\n');
        }
      }
    }
    if (text.isEmpty()) {
      return null;
    }
    return Messages.common("name") // NON-NLS
        + '\t'
        + Messages.getString("MeasureTool.param")
        + '\t'
        + Messages.common("value") // NON-NLS
        + '\t'
        + Messages.common("unit") // NON-NLS
        + '\n'
        + text;
  }

  /** Puts the copies on the clipboard of the system; a machine without one keeps the session's. */
  private void export(List<Graphic> detached, String text) {
    if (!shared || detached.isEmpty()) {
      return;
    }
    try {
      String xml = toXml(detached);
      Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
      clipboard.setContents(new GraphicsTransferable(xml, text), null);
      exported = xml;
    } catch (Exception | LinkageError e) {
      // headless, no clipboard owner, or a graphic the XML cannot carry: the session copy stands
      exported = null;
      LOGGER.debug("Graphics not offered to the system clipboard", e);
    }
  }

  /** The presentation XML of detached graphics, each on a layer of its type. */
  static String toXml(List<Graphic> detached) throws jakarta.xml.bind.JAXBException {
    XmlGraphicModel model = new XmlGraphicModel();
    for (Graphic source : detached) {
      Graphic graphic = source.copy();
      graphic.setLayerType(editableLayerType(source));
      model.addGraphic(graphic);
    }
    return XmlSerializer.toXml(model);
  }

  /** The graphics of a presentation XML, empty when it holds none or cannot be read. */
  static List<Graphic> fromXml(String xml) {
    if (xml == null || xml.isBlank()) {
      return List.of();
    }
    try {
      GraphicModel model = XmlSerializer.readPresentationModel(new StringReader(xml));
      return model == null ? List.of() : List.copyOf(model.getAllGraphics());
    } catch (Exception e) {
      LOGGER.debug("The clipboard does not hold graphics Weasis can read", e);
      return List.of();
    }
  }

  /**
   * The presentation XML another Weasis put on the system clipboard, or null: when there is no such
   * form, when it is the one this instance exported, or when the clipboard cannot be read.
   */
  private String foreignXml() {
    if (!shared) {
      return null;
    }
    try {
      Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
      if (clipboard.isDataFlavorAvailable(WEASIS_FLAVOR)
          && clipboard.getData(WEASIS_FLAVOR) instanceof String xml
          && !xml.equals(exported)) {
        return xml;
      }
    } catch (Exception | LinkageError e) {
      LOGGER.debug("System clipboard not read", e);
    }
    return null;
  }

  /**
   * What a paste puts on a view: the graphics another Weasis copied when its form is on the system
   * clipboard, the content of the session otherwise.
   */
  private List<Graphic> content() {
    List<Graphic> foreign = fromXml(foreignXml());
    return foreign.isEmpty() ? getGraphics() : foreign;
  }

  /** The two forms a copy offers: the Weasis XML, and the values as text when there are some. */
  private record GraphicsTransferable(String xml, String text) implements Transferable {
    @Override
    public DataFlavor[] getTransferDataFlavors() {
      return text == null
          ? new DataFlavor[] {WEASIS_FLAVOR}
          : new DataFlavor[] {WEASIS_FLAVOR, DataFlavor.stringFlavor};
    }

    @Override
    public boolean isDataFlavorSupported(DataFlavor flavor) {
      return WEASIS_FLAVOR.equals(flavor)
          || (text != null && DataFlavor.stringFlavor.equals(flavor));
    }

    @Override
    public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
      if (WEASIS_FLAVOR.equals(flavor)) {
        return xml;
      }
      if (text != null && DataFlavor.stringFlavor.equals(flavor)) {
        return text;
      }
      throw new UnsupportedFlavorException(flavor);
    }
  }

  /**
   * Copies the graphics, then removes the ones the user may remove: a graphic of a locked layer is
   * copied and left in place.
   */
  public void cut(List<? extends Graphic> selection, ViewCanvas<?> view) {
    copy(selection, valuesAsText(view, selection));
    if (selection == null) {
      return;
    }
    selection.stream()
        .filter(GraphicClipboard::isEditable)
        .toList()
        .forEach(Graphic::fireRemoveAction);
    if (view != null) {
      view.getGraphicManager().setSelectedGraphic(null);
      view.getJComponent().repaint();
    }
  }

  /** Clears the content. */
  public void clear() {
    synchronized (this) {
      graphics.clear();
    }
    fireChanged();
  }

  /** The mode the paste shortcut follows, from the preferences. */
  public static PasteMode defaultPasteMode() {
    String mode;
    try {
      mode = GuiUtils.getUICore().getSystemPreferences().getProperty(P_PASTE_MODE);
    } catch (RuntimeException | LinkageError e) {
      mode = null; // no UI core, e.g. in tests
    }
    return "inPlace".equalsIgnoreCase(mode) ? PasteMode.IN_PLACE : PasteMode.CURSOR; // NON-NLS
  }

  /**
   * Puts a copy of the content on a view and selects it.
   *
   * <p>The points are image coordinates and are never converted: the measurements are recomputed
   * with the adapter of the target, so a line pasted on an image with another pixel spacing
   * measures what it really covers there. The anchor is recomputed against the plane of the target
   * and dropped when the target has no geometry, and a graphic coming from a locked layer lands on
   * the editable layer of the target — that is what makes a copy of an imported graphic editable.
   *
   * @param view the target view
   * @param mode where the graphics land
   * @param cursor the cursor position in image coordinates, for {@link PasteMode#CURSOR}
   * @return the graphics added to the view
   */
  public List<Graphic> paste(ViewCanvas<?> view, PasteMode mode, Point2D cursor) {
    List<Graphic> content = content();
    return paste(view, content, translation(content, mode, cursor));
  }

  /**
   * Puts a copy of the content on images the view does not show now, such as the other frames of a
   * range: each image keeps its own graphics, so the copies appear when the view reaches it, where
   * their labels are computed with the values of that image.
   *
   * @param images the images to paste on; the one the view shows is skipped, {@link #paste} is for
   *     it
   * @return how many images received the content
   */
  public int pasteOn(
      ViewCanvas<?> view, List<? extends ImageElement> images, PasteMode mode, Point2D cursor) {
    List<Graphic> content = content();
    if (view == null || images == null || content.isEmpty()) {
      return 0;
    }
    Point2D delta = translation(content, mode, cursor);
    int count = 0;
    for (ImageElement image : images) {
      if (image == null || image == view.getImage()) {
        continue;
      }
      GraphicModel model = (GraphicModel) image.getTagValue(TagW.PresentationModel);
      if (model == null) {
        model = new XmlGraphicModel(image);
        image.setTag(TagW.PresentationModel, model);
      }
      for (Graphic source : content) {
        Graphic graphic = source.copy();
        translate(graphic, delta);
        graphic.setLayerType(editableLayerType(source));
        // patient space is that of the image it lands on, known when the view shows it
        graphic.setAnchor(null);
        model.addGraphic(graphic);
      }
      count++;
    }
    return count;
  }

  private static List<Graphic> paste(ViewCanvas<?> view, List<Graphic> content, Point2D delta) {
    if (view == null || content.isEmpty()) {
      return List.of();
    }

    List<Graphic> pasted = new ArrayList<>(content.size());
    for (Graphic source : content) {
      Graphic graphic = source.copy();
      translate(graphic, delta);
      graphic.setLayerType(editableLayerType(source));
      AbstractGraphicModel.addGraphicToModel(view, graphic);
      graphic.setAnchor(null);
      graphic.anchorOn(view);
      pasted.add(graphic);
    }

    view.getGraphicManager().setSelectedGraphic(pasted);
    warnWhenOutside(view, pasted);
    // Repaint all: the labels are drawn outside the bounds of the graphics
    view.getJComponent().repaint();
    return pasted;
  }

  /**
   * Puts editable copies of graphics on the draw layers of the view that shows them, at the same
   * place: what makes the graphics of a locked layer (those of a presentation state) editable. The
   * clipboard and the selection are left as they are.
   *
   * @return the copies added to the view
   */
  public static List<Graphic> editableCopies(ViewCanvas<?> view, List<? extends Graphic> sources) {
    if (view == null || sources == null) {
      return List.of();
    }
    List<Graphic> copies = new ArrayList<>(sources.size());
    for (Graphic source : sources) {
      if (source == null) {
        continue;
      }
      Graphic graphic = source.copy();
      graphic.setLayerType(editableLayerType(source));
      AbstractGraphicModel.addGraphicToModel(view, graphic);
      graphic.setAnchor(null);
      graphic.anchorOn(view);
      copies.add(graphic);
    }
    return copies;
  }

  /**
   * Pastes a copy of the selection at once, offset so it does not hide the original. The paste
   * takes the copies itself, so what the user had copied stays on the clipboard.
   */
  public List<Graphic> duplicate(List<? extends Graphic> selection, ViewCanvas<?> view) {
    if (selection == null) {
      return List.of();
    }
    List<Graphic> content =
        selection.stream().filter(Objects::nonNull).map(Graphic.class::cast).toList();
    return paste(view, content, new Point2D.Double(DUPLICATE_OFFSET, DUPLICATE_OFFSET));
  }

  public void addListener(Runnable listener) {
    listeners.add(Objects.requireNonNull(listener));
  }

  public void removeListener(Runnable listener) {
    listeners.remove(listener);
  }

  private void fireChanged() {
    listeners.forEach(Runnable::run);
  }

  /** A graphic of a locked layer can be copied, never cut. */
  public static boolean isEditable(Graphic graphic) {
    return graphic != null
        && graphic.getLayer() != null
        && !Boolean.TRUE.equals(graphic.getLayer().getLocked());
  }

  /** A graphic of a locked layer becomes an editable copy on the draw layers of the target. */
  private static LayerType editableLayerType(Graphic graphic) {
    LayerType type = graphic.getLayerType();
    if (type != null && !Boolean.TRUE.equals(type.getLocked())) {
      return type;
    }
    return graphic.getMeasurementList().isEmpty() ? LayerType.DRAW : LayerType.MEASURE;
  }

  private static Point2D translation(List<Graphic> content, PasteMode mode, Point2D cursor) {
    if (mode != PasteMode.CURSOR || cursor == null) {
      return new Point2D.Double();
    }
    Rectangle2D bounds = boundsOf(content);
    if (bounds == null) {
      return new Point2D.Double();
    }
    return new Point2D.Double(
        cursor.getX() - bounds.getCenterX(), cursor.getY() - bounds.getCenterY());
  }

  private static Rectangle2D boundsOf(List<Graphic> content) {
    Rectangle2D bounds = null;
    for (Graphic graphic : content) {
      for (Point2D point : graphic.getPts()) {
        if (point == null) {
          continue;
        }
        if (bounds == null) {
          bounds = new Rectangle2D.Double(point.getX(), point.getY(), 0, 0);
        } else {
          bounds.add(point);
        }
      }
    }
    return bounds;
  }

  private static void translate(Graphic graphic, Point2D delta) {
    if (delta.getX() == 0 && delta.getY() == 0) {
      return;
    }
    for (Point2D point : graphic.getPts()) {
      if (point != null) {
        point.setLocation(point.getX() + delta.getX(), point.getY() + delta.getY());
      }
    }
    if (graphic instanceof DragGraphic dragGraphic) {
      dragGraphic.buildShape(null);
    }
  }

  /** A graphic outside the image is pasted anyway: the user is told, never asked. */
  private static void warnWhenOutside(ViewCanvas<?> view, List<Graphic> pasted) {
    Rectangle2D area = view.getViewModel().getModelArea();
    boolean outside =
        pasted.stream()
            .anyMatch(
                g -> {
                  Rectangle bounds = g.getBounds(null);
                  return bounds == null || !bounds.intersects(area);
                });
    if (outside) {
      ViewNotification.show(
          view.getJComponent(), Messages.getString("GraphicEditActions.outside_image"));
    }
  }
}
