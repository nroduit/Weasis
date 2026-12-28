/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.model.graphic;

import jakarta.xml.bind.annotation.adapters.XmlJavaTypeAdapter;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.event.MouseEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Point2D;
import java.beans.PropertyChangeListener;
import java.util.Collections;
import java.util.List;
import org.weasis.core.api.gui.util.GUIEntry;
import org.weasis.core.api.gui.util.KeyActionValue;
import org.weasis.core.api.image.measure.PlaneGeometry;
import org.weasis.core.api.image.util.MeasurableLayer;
import org.weasis.core.api.image.util.Unit;
import org.weasis.core.api.util.Copyable;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.model.layer.GraphicLayer;
import org.weasis.core.ui.model.layer.LayerType;
import org.weasis.core.ui.model.utils.UUIDable;
import org.weasis.core.ui.model.utils.bean.MeasureItem;
import org.weasis.core.ui.model.utils.bean.Measurement;
import org.weasis.core.ui.model.utils.exceptions.InvalidShapeException;
import org.weasis.core.ui.util.MouseEventDouble;

@XmlJavaTypeAdapter(AbstractGraphic.Adapter.class)
public interface Graphic extends UUIDable, GUIEntry, KeyActionValue, Copyable<Graphic> {
  /**
   * Color of a graphic that does not state one, as in files written before the color was always
   * stored; it must not change. The color of new graphics is a preference, see {@code
   * ViewSetting.DEFAULT_LINE_COLOR}.
   */
  Color DEFAULT_COLOR = Color.YELLOW;

  Float DEFAULT_LINE_THICKNESS = 1f;
  Float DEFAULT_FILL_OPACITY = 1f;
  Boolean DEFAULT_LABEL_VISIBLE = Boolean.TRUE;
  Boolean DEFAULT_FILLED = Boolean.FALSE;
  Boolean DEFAULT_SELECTED = Boolean.FALSE;
  Integer DEFAULT_PTS_SIZE = 10;

  String ACTION_TO_FRONT = "toFront";
  String ACTION_TO_BACK = "toBack";
  String ACTION_REMOVE = "remove"; // NON-NLS
  String ACTION_REMOVE_REPAINT = "remove.repaint";
  String PROPERTY_ANCHOR = "anchor"; // NON-NLS

  Integer HANDLE_SIZE = 6;
  Integer SELECTION_SIZE = 10;
  Integer UNDEFINED = -1;

  /**
   * Colour of what is drawn over the image without being part of the graphic: a midpoint handle
   * waiting to become a vertex, the preview of the segment that would close a path. It is neither
   * the black and white of the real handles nor a colour a measurement is normally given, so an
   * affordance is never read as something that was drawn or measured.
   */
  Color EDIT_HINT_COLOR = new Color(255, 77, 210);

  /** Behind {@link #EDIT_HINT_COLOR}, so a hint stays readable on a bright image. */
  Color EDIT_HINT_HALO_COLOR = new Color(0, 0, 0, 160);

  default List<MeasureItem> computeMeasurements(
      MeasurableLayer layer, boolean releaseEvent, Unit displayUnit) {
    return Collections.emptyList();
  }

  default List<Measurement> getMeasurementList() {
    return Collections.emptyList();
  }

  /**
   * @param transform Current transform applied to the view. Should be used to compute
   *     invariantSizedShape bounding rectangle in union with drawing shape bounding rectangle.
   * @return Bounding rectangle of all the drawing shape. Handle points paintings not included.<br>
   *     Coordinates are given in RealCoordinates. <br>
   *     Null is return if shape is Null
   * @since v1.1.0 - new in Graphic interface
   */
  Rectangle getBounds(AffineTransform transform);

  /**
   * @return Shape bounding rectangle relative to affineTransform<br>
   *     Handle points bounding rectangles are also included, knowing they have invariant size
   *     according to current view.<br>
   *     Any other invariant sized shape bounding rectangles are included if shape is instanceof
   *     AdvancedShape
   */
  Rectangle getTransformedBounds(Shape shape, AffineTransform transform);

  /**
   * Returns the line thickness value (default value: <b>1</b>).
   *
   * @return The line thickness value
   */
  Float getLineThickness();

  /**
   * Returns the interior opacity value relative to the border color opacity (default value:
   * <b>1.0</b>).
   *
   * @return The interior opacity value (between 0.0 and 1.0)
   */
  Float getFillOpacity();

  /**
   * Returns a build Stroke object regarding the line thickness value.
   *
   * @param lineThickness Line thickness
   * @return New Stroke object with defined thickness
   */
  Stroke getStroke(Float lineThickness);

  /**
   * Returns graphic's color (Default value: <b>Color.YELLOW</b>)
   *
   * @return Graphic's color
   */
  Paint getColorPaint();

  /** True when a dark halo is painted under the lines so they stand out on any image. */
  default boolean isOutlined() {
    return false;
  }

  /**
   * Returns <b>TRUE</b> if the graphic is filled, <b>FALSE</b> otherwise (Default value:
   * <b>FALSE</b>)
   *
   * @return <b>TRUE</b> or <b>FALSE</b>
   */
  Boolean getFilled();

  /**
   * Returns the Handle size (Default value: <b>6</b>)
   *
   * @return The Handle size
   */
  Integer getHandleSize();

  Graphic deepCopy();

  void buildShape();

  Area getArea(AffineTransform transform);

  void setLabel(String[] label, ViewCanvas<?> view2d);

  void setSelected(Boolean flag);

  Boolean getSelected();

  void paint(Graphics2D g2, AffineTransform transform);

  void paintLabel(Graphics2D g2, AffineTransform transform);

  void updateLabel(Object source, ViewCanvas<?> view2d);

  Rectangle getRepaintBounds(AffineTransform transform);

  GraphicLabel getGraphicLabel();

  Boolean getLabelVisible();

  ViewCanvas getDefaultView2d(MouseEvent mouseEvent);

  Boolean intersects(Rectangle rectangle, AffineTransform transform);

  void addPropertyChangeListener(PropertyChangeListener propertychangelistener);

  void removePropertyChangeListener(PropertyChangeListener propertychangelistener);

  void fireRemoveAction();

  /**
   * Removes the graphic from its model even when it is still being drawn.
   *
   * <p>{@link #fireRemoveAction()} ignores an incomplete graphic on purpose: it is also called from
   * {@code buildShape}, which runs on every drag, and must not drop what the user is in the middle
   * of placing. Cancelling a draft, or discarding a trace too small to be a shape, is the opposite
   * situation and goes through here.
   */
  void fireRemoveDraftAction();

  void toFront();

  void toBack();

  boolean isShapeValid();

  /**
   * @return False if last dragging point equals the previous one
   */
  default Boolean isLastPointValid() {
    List<Point2D> pts = getPts();
    int size = pts.size();
    Point2D lastPt = size > 0 ? pts.get(size - 1) : null;
    Point2D previousPt = size > 1 ? pts.get(size - 2) : null;

    return lastPt == null || !lastPt.equals(previousPt);
  }

  Shape getShape();

  Rectangle getTransformedBounds(GraphicLabel label, AffineTransform transform);

  void moveLabel(Double deltaX, Double deltaY);

  Boolean isGraphicComplete();

  List<Point2D> getPts();

  Integer getPtsNumber();

  boolean isOnGraphicLabel(MouseEventDouble mouseEvent);

  int getHandlePointIndex(MouseEventDouble mouseEvent);

  Rectangle getRepaintBounds(MouseEvent mouseEvent);

  Area getArea(MouseEvent mouseEvent);

  void fireRemoveAndRepaintAction();

  void setLineThickness(Float lineThickness);

  void setFillOpacity(Float fillOpacity);

  void setPaint(Color newPaintColor);

  void setPointNumber(Integer pointNumber);

  /**
   * Set the list of points. Do not use this method when building a graphic programmatically, use
   * buildGraphic(List<Point2D> pts) instead.
   *
   * @param pts the list of points
   */
  void setPts(List<Point2D> pts);

  void setLabelVisible(Boolean labelVisible);

  void setFilled(Boolean filled);

  void setShape(Shape newShape, MouseEvent mouseEvent);

  Boolean getVariablePointsNumber();

  void setVariablePointsNumber(Boolean variablePointsNumber);

  LayerType getLayerType();

  /** Patient-space position of the handle points, or {@code null} when never anchored. */
  default SpatialAnchor getAnchor() {
    return null;
  }

  /** Sets the patient-space position and fires {@link #PROPERTY_ANCHOR} when it changes. */
  default void setAnchor(SpatialAnchor anchor) {
    // Graphics without patient-space support ignore the anchor
  }

  /** Records the patient-space position of the handle points from the plane they lie on. */
  default void anchor(PlaneGeometry geometry) {
    if (geometry != null && isGraphicComplete() && !getPts().isEmpty()) {
      setAnchor(SpatialAnchor.of(geometry, getPts()));
    }
  }

  /** Anchors the graphic on the plane of the view, when the view has a located plane. */
  default void anchorOn(ViewCanvas<?> view) {
    if (view != null && view.getMeasurableLayer() != null) {
      anchor(view.getMeasurableLayer().getPlaneGeometry());
    }
  }

  /**
   * True for a tool that draws a sequence, one graphic per click: it stays selected after each
   * graphic, even when the user asked to go back to the selection once a graphic is drawn.
   */
  default boolean isSequenceTool() {
    return false;
  }

  void removeAllPropertyChangeListener();

  void setLayer(GraphicLayer layer);

  GraphicLayer getLayer();

  /**
   * This is the method for building a new graphic with a list of points. This method is an adapter
   * as the constructor must have no parameter for serialization.
   */
  Graphic buildGraphic(List<Point2D> pts) throws InvalidShapeException;

  void setLayerType(LayerType layerType);

  void setClassID(Integer classID);

  Integer getClassID();

  void setLabel(GraphicLabel label);
}
