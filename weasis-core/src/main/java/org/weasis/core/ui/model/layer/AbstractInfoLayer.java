/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.model.layer;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.font.TextLayout;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.text.Bidi;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.prefs.Preferences;
import javax.swing.Icon;
import javax.swing.UIManager;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.DecFormatter;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.image.ImageOpNode;
import org.weasis.core.api.image.OpManager;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.image.util.Unit;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.service.BundlePreferences;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.api.util.FontTools;
import org.weasis.core.ui.editor.image.DisplayByteLut;
import org.weasis.core.ui.editor.image.HistogramData;
import org.weasis.core.ui.editor.image.HistogramView;
import org.weasis.core.ui.editor.image.PixelInfo;
import org.weasis.core.ui.editor.image.ShowPopup;
import org.weasis.core.ui.editor.image.SynchData;
import org.weasis.core.ui.editor.image.ViewButton;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.model.utils.imp.DefaultUUID;
import org.weasis.core.ui.pref.ViewSetting;
import org.weasis.core.util.StringUtil;
import org.weasis.opencv.op.lut.ColorLut;
import org.weasis.opencv.op.lut.WlParams;
import org.weasis.opencv.op.lut.colormap.ColorMap;
import org.weasis.opencv.op.lut.colormap.ColorMapCompiler;
import org.weasis.opencv.op.lut.colormap.ColorMapDomain;
import org.weasis.opencv.op.lut.colormap.ColorMapSampler;
import org.weasis.opencv.op.lut.colormap.DomainKind;

public abstract class AbstractInfoLayer<E extends ImageElement> extends DefaultUUID
    implements LayerAnnotation<E> {

  protected static final Color highlight = new Color(255, 153, 153);
  public static final AtomicBoolean applyToAllView = new AtomicBoolean(true);
  protected static final Map<LayerItem, Boolean> defaultDisplayPreferences =
      new EnumMap<>(LayerItem.class);

  static {
    for (LayerItem item : LayerItem.values()) {
      defaultDisplayPreferences.put(item, item.isVisible());
    }
  }

  protected static final int P_BORDER = 10;

  public record ImageProperties(
      int width,
      int height,
      double pixelSize,
      double rescaleX,
      double rescaleY,
      Unit pixelUnit,
      String pixelDescription) {}

  protected final Map<LayerItem, Boolean> displayPreferences = new EnumMap<>(LayerItem.class);
  protected boolean visible = true;
  protected static final Color color = Color.yellow;
  protected final ViewCanvas<E> view2DPane;
  protected PixelInfo pixelInfo = null;
  protected final Rectangle pixelInfoBound;
  protected final Rectangle preloadingProgressBound;
  protected int border = P_BORDER;
  protected boolean minimumSizeChecked = true;
  protected double thickLength = 15.0;
  protected boolean showBottomScale = true;
  protected String name;
  protected boolean useGlobalPreferences;

  private final Map<Position, Point2D> positions = new EnumMap<>(Position.class);
  private Map<LayerItem, Boolean> captureOverride;
  private final Map<String, InfoValue> infoValues = new LinkedHashMap<>();

  protected AbstractInfoLayer(ViewCanvas<E> view2DPane) {
    this(view2DPane, true);
  }

  protected AbstractInfoLayer(ViewCanvas<E> view2DPane, boolean useGlobalPreferences) {
    this.view2DPane = Objects.requireNonNull(view2DPane);
    this.pixelInfoBound = new Rectangle();
    this.preloadingProgressBound = new Rectangle();
    this.useGlobalPreferences = useGlobalPreferences;
    positions.put(Position.TopLeft, new Point2D.Double(0, 0));
    positions.put(Position.TopRight, new Point2D.Double(0, 0));
    positions.put(Position.BottomLeft, new Point2D.Double(0, 0));
    positions.put(Position.BottomRight, new Point2D.Double(0, 0));
  }

  @Override
  public Point2D getPosition(Position position) {
    return positions.get(position);
  }

  @Override
  public void setPosition(Position position, double x, double y) {
    Point2D p = positions.get(position);
    if (p != null) {
      p.setLocation(x, y);
    }
  }

  protected void setDefaultCornerPositions(Rectangle bound) {
    setPosition(Position.TopLeft, border, border);
    setPosition(Position.TopRight, (double) bound.width - border, border);
    setPosition(
        Position.BottomRight, (double) bound.width - border, (double) bound.height - border);
  }

  protected void drawExtendedActions(Graphics2D g2d) {
    if (view2DPane.getViewButtons().isEmpty()) {
      return;
    }

    int space = GuiUtils.getScaleLength(10);
    Point2D topRight = getPosition(Position.TopRight);
    SynchData synchData = (SynchData) view2DPane.getActionValue(ActionW.SYNCH_LINK.cmd());
    boolean tile = synchData != null && SynchData.Mode.TILE.equals(synchData.getMode());
    Point2D.Double midy = calculateMiddleYPosition(space, topRight, tile);

    for (ViewButton b : view2DPane.getViewButtons()) {
      if (shouldDrawButton(b, tile)) {
        positionAndDrawButton(g2d, b, space, topRight, midy);
      }
    }
  }

  /** The buttons of the middle are centered, or below the ones of the corner in a low view. */
  private Point2D.Double calculateMiddleYPosition(int space, Point2D topRight, boolean tile) {
    int height = 0;
    double cornerEnd = 0;
    for (ViewButton b : view2DPane.getViewButtons()) {
      if (b.isVisible()
          && b.getPosition()
              == GridBagConstraints.EAST) { // absolute side: a button drawn in the image corner
        height += b.getIcon().getIconHeight() + space;
      } else if (b.getPosition()
              == GridBagConstraints.NORTHEAST // absolute side: a button drawn in the image corner
          && shouldDrawButton(b, tile)) {
        cornerEnd = Math.max(cornerEnd, topRight.getY() + b.getIcon().getIconHeight() + space);
      }
    }
    double centered = view2DPane.getJComponent().getHeight() * 0.5 - (height - space) * 0.5;
    return new Point2D.Double(topRight.getX(), Math.max(centered, cornerEnd));
  }

  protected boolean shouldDrawButton(ViewButton b, boolean tile) {
    return b.isVisible() && !(tile && ActionW.KO_SELECTION.getTitle().equals(b.getName()));
  }

  protected void positionAndDrawButton(
      Graphics2D g2d, ViewButton b, int space, Point2D topRight, Point2D.Double midy) {
    Icon icon = b.getIcon();
    int position = b.getPosition();

    switch (position) {
      case GridBagConstraints.EAST -> { // absolute side: a button drawn in the image corner
        b.x = midy.x - icon.getIconWidth();
        b.y = midy.y;
        midy.y += icon.getIconHeight() + space;
      }
      case GridBagConstraints.NORTHEAST -> { // absolute side: a button drawn in the image corner
        b.x = topRight.getX() - icon.getIconWidth();
        b.y = topRight.getY();
        topRight.setLocation(topRight.getX() - icon.getIconWidth() - space, topRight.getY());
      }
      case GridBagConstraints.SOUTHEAST -> { // absolute side: a button drawn in the image corner
        Point2D bottomRight = getPosition(Position.BottomRight);
        b.x = bottomRight.getX() - icon.getIconWidth();
        b.y = bottomRight.getY() - icon.getIconHeight();
        bottomRight.setLocation(
            bottomRight.getX() - icon.getIconWidth() - space, bottomRight.getY());
      }
      case GridBagConstraints.NORTHWEST -> { // absolute side: a button drawn in the image corner
        Point2D topLeft = getPosition(Position.TopLeft);
        b.x = topLeft.getX();
        b.y = topLeft.getY();
        topLeft.setLocation(topLeft.getX() + icon.getIconWidth() + space, topLeft.getY());
      }
      case GridBagConstraints.SOUTHWEST -> { // absolute side: a button drawn in the image corner
        Point2D bottomLeft = getPosition(Position.BottomLeft);
        b.x = bottomLeft.getX();
        b.y = bottomLeft.getY() - icon.getIconHeight();
        bottomLeft.setLocation(bottomLeft.getX() + icon.getIconWidth() + space, bottomLeft.getY());
      }
    }
    ViewButton.drawButtonBackground(g2d, view2DPane.getJComponent(), b, icon);
  }

  public ViewCanvas<E> getView2DPane() {
    return view2DPane;
  }

  protected void setLayerValue(Map<LayerItem, Boolean> prefMap, LayerItem item) {
    prefMap.put(item, getDisplayPreferences(item));
  }

  public static Map<LayerItem, Boolean> getDefaultDisplayPreferences() {
    return defaultDisplayPreferences;
  }

  public static void applyPreferences(Preferences prefs) {
    if (prefs != null) {
      Preferences p = prefs.node(ViewSetting.PREFERENCE_NODE);
      Preferences pref = p.node("infolayer"); // NON-NLS
      applyToAllView.set(pref.getBoolean("allViews", true));

      for (Entry<LayerItem, Boolean> v : defaultDisplayPreferences.entrySet()) {
        v.setValue(pref.getBoolean(v.getKey().getKey(), v.getValue()));
      }
    }
  }

  public static void savePreferences(Preferences prefs) {
    if (prefs != null) {
      Preferences p = prefs.node(ViewSetting.PREFERENCE_NODE);
      Preferences pref = p.node("infolayer"); // NON-NLS
      BundlePreferences.putBooleanPreferences(pref, "allViews", applyToAllView.get());

      for (Entry<LayerItem, Boolean> v : defaultDisplayPreferences.entrySet()) {
        BundlePreferences.putBooleanPreferences(pref, v.getKey().getKey(), v.getValue());
      }
    }
  }

  public static Boolean setDefaultDisplayPreferencesValue(LayerItem item, Boolean selected) {
    Boolean selected2 =
        Optional.ofNullable(defaultDisplayPreferences.get(item)).orElse(Boolean.FALSE);
    defaultDisplayPreferences.put(item, selected);
    return !Objects.equals(selected, selected2);
  }

  @Override
  public void resetToDefault() {
    displayPreferences.putAll(defaultDisplayPreferences);
  }

  @Override
  public boolean isShowBottomScale() {
    return showBottomScale;
  }

  @Override
  public void setShowBottomScale(Boolean showBottomScale) {
    this.showBottomScale = showBottomScale;
  }

  @Override
  public Boolean getVisible() {
    return visible;
  }

  @Override
  public void setVisible(Boolean visible) {
    this.visible = Optional.ofNullable(visible).orElse(getType().getVisible());
  }

  @Override
  public Integer getLevel() {
    return getType().getLevel();
  }

  @Override
  public void setLevel(Integer i) {
    // Do nothing
  }

  @Override
  public int getBorder() {
    return border;
  }

  @Override
  public void setBorder(int border) {
    this.border = border;
  }

  @Override
  public boolean isMinimumSizeChecked() {
    return minimumSizeChecked;
  }

  @Override
  public void setMinimumSizeChecked(boolean checked) {
    this.minimumSizeChecked = checked;
  }

  /** Whether {@code bound} is large enough for the annotations, when that is checked. */
  protected boolean fitsMinimumSize(Rectangle bound, int minWidth, int minHeight) {
    return !minimumSizeChecked || (minWidth <= bound.width && minHeight <= bound.height);
  }

  @Override
  public LayerType getType() {
    return LayerType.IMAGE_ANNOTATION;
  }

  @Override
  public void setType(LayerType type) {
    // Cannot change this type
  }

  @Override
  public void setName(String layerName) {
    this.name = layerName;
  }

  @Override
  public String getName() {
    return name;
  }

  @Override
  public String toString() {
    return Optional.ofNullable(getName()).orElse(getType().getDefaultName());
  }

  /**
   * Shows the given items, and the layer when {@code shown}, instead of the view and global
   * preferences until the returned action runs: for the paint of one capture, which must not change
   * what any view shows.
   */
  public Runnable overrideForCapture(boolean shown, Map<LayerItem, Boolean> items) {
    boolean previousVisible = visible;
    Map<LayerItem, Boolean> previous = captureOverride;
    visible = shown;
    captureOverride = new EnumMap<>(items);
    return () -> {
      visible = previousVisible;
      captureOverride = previous;
    };
  }

  @Override
  public boolean getDisplayPreferences(LayerItem item) {
    if (captureOverride != null && captureOverride.containsKey(item)) {
      return captureOverride.get(item);
    }
    if (useGlobalPreferences && applyToAllView.get()) {
      return Optional.ofNullable(defaultDisplayPreferences.get(item)).orElse(Boolean.FALSE);
    }
    return Optional.ofNullable(
            displayPreferences.getOrDefault(item, defaultDisplayPreferences.get(item)))
        .orElse(Boolean.FALSE);
  }

  @Override
  public boolean setDisplayPreferencesValue(LayerItem displayItem, boolean selected) {
    Boolean selected2 = getDisplayPreferences(displayItem);
    displayPreferences.put(displayItem, selected);
    return !Objects.equals(selected, selected2);
  }

  @Override
  public Rectangle getPreloadingProgressBound() {
    return preloadingProgressBound;
  }

  @Override
  public Collection<InfoValue> getInfoValues() {
    List<InfoValue> list = new ArrayList<>();
    for (InfoValue value : infoValues.values()) {
      if (value.isPainted()) {
        list.add(value);
      }
    }
    return list;
  }

  /** Forgets where the values were drawn: called when a paint starts. */
  protected void clearInfoValues() {
    infoValues.values().forEach(InfoValue::clear);
  }

  /**
   * Paints a line of the corner text whose part from {@code valueStart} to {@code valueEnd} is a
   * value that can be clicked: the value gets a hover background and opens {@code editor} on a
   * click. Without editor, the line is painted as plain text.
   *
   * @return the area of the value in view coordinates
   */
  protected Rectangle paintInfoValue(
      Graphics2D g2,
      String id,
      String text,
      int valueStart,
      int valueEnd,
      float x,
      float y,
      Color textColor,
      ShowPopup editor,
      String tooltip) {
    Rectangle area = addInfoValue(g2, id, text, valueStart, valueEnd, x, y, editor, tooltip);
    FontTools.paintColorFontOutline(g2, text, x, y, textColor);
    if (editor != null && Color.WHITE.equals(textColor)) {
      markEditable(g2, text, valueStart, valueEnd, x, y);
    }
    return area;
  }

  /** The color of the values that can be clicked: close to white, cool enough to stand out. */
  private static final Color EDITABLE_TINT = new Color(0xA8, 0xD8, 0xFF);

  /**
   * Repaints a value that can be clicked in a pale tint, on the selected view only, so that the
   * values to click stand out where the user works; the other views keep plain white text. Not in a
   * capture, whose view is not the selected one.
   */
  protected void markEditable(
      Graphics2D g2, String text, int valueStart, int valueEnd, float x, float y) {
    if (view2DPane.getEventManager() == null
        || view2DPane.getEventManager().getSelectedViewPane() != view2DPane) {
      return;
    }
    FontMetrics fm = g2.getFontMetrics();
    int end = Math.clamp(valueEnd, 0, text.length());
    int start = Math.clamp(valueStart, 0, end);
    if (requiresBidi(text)) {
      // The value is not where the characters before it end: the whole line is painted again in
      // the tint, clipped to the place the value takes on screen.
      float[] span = valueSpan(g2, text, start, end);
      Shape oldClip = g2.getClip();
      g2.clip(
          new Rectangle2D.Float(
              x + span[0], y - fm.getAscent(), span[1], (float) fm.getAscent() + fm.getDescent()));
      FontTools.paintColorFontOutline(g2, text, x, y, EDITABLE_TINT);
      g2.setClip(oldClip);
      return;
    }
    float vx = x + fm.stringWidth(text.substring(0, start));
    FontTools.paintColorFontOutline(g2, text.substring(start, end), vx, y, EDITABLE_TINT);
  }

  private static boolean requiresBidi(String text) {
    return Bidi.requiresBidi(text.toCharArray(), 0, text.length());
  }

  /**
   * Where the characters from {@code start} to {@code end} of a line are drawn: the offset from the
   * start of the line and the width. In a text read left to right it is the width of what comes
   * before; in a line holding right-to-left text the value sits where the layout puts it.
   */
  private static float[] valueSpan(Graphics2D g2, String text, int start, int end) {
    FontMetrics fm = g2.getFontMetrics();
    if (start >= end || !requiresBidi(text)) {
      return new float[] {
        fm.stringWidth(text.substring(0, start)), fm.stringWidth(text.substring(start, end))
      };
    }
    TextLayout layout = new TextLayout(text, g2.getFont(), g2.getFontRenderContext());
    Rectangle2D bounds = layout.getLogicalHighlightShape(start, end).getBounds2D();
    return new float[] {(float) bounds.getX(), (float) bounds.getWidth()};
  }

  /**
   * Makes a part of a line of the corner text a value that can be clicked, without painting the
   * text: for a line that holds several values, call it for each before painting the line.
   *
   * @return the area of the value in view coordinates
   */
  protected Rectangle addInfoValue(
      Graphics2D g2,
      String id,
      String text,
      int valueStart,
      int valueEnd,
      float x,
      float y,
      ShowPopup editor,
      String tooltip) {
    FontMetrics fm = g2.getFontMetrics();
    int end = Math.clamp(valueEnd, 0, text.length());
    int start = Math.clamp(valueStart, 0, end);
    int pad = GuiUtils.getScaleLength(2);
    float[] span = valueSpan(g2, text, start, end);
    Rectangle area =
        new Rectangle(
            Math.round(x + span[0]) - pad,
            Math.round(y) - fm.getAscent() - pad,
            Math.round(span[1]) + 2 * pad,
            fm.getAscent() + fm.getDescent() + 2 * pad);
    if (editor != null) {
      InfoValue value = infoValues.computeIfAbsent(id, InfoValue::new);
      value.update(area, editor, tooltip);
      if (value.isHover()) {
        Color oldColor = g2.getColor();
        Color bck = UIManager.getColor("Button.background");
        g2.setColor(bck == null ? Color.DARK_GRAY : bck);
        int arc = GuiUtils.getScaleLength(7);
        g2.fillRoundRect(area.x, area.y, area.width, area.height, arc, arc);
        g2.setColor(oldColor);
      }
    }
    return area;
  }

  @Override
  public Rectangle getPixelInfoBound() {
    return pixelInfoBound;
  }

  /** The value under the pointer with its label, empty when the pointer shows nothing. */
  protected String pixelText(String label) {
    if (pixelInfo == null || pixelInfo.isEmpty()) {
      return "";
    }
    return Bundles.labeled(
        label, pixelInfo.getPixelValueText() + " - " + pixelInfo.getPixelPositionText());
  }

  @Override
  public void setPixelInfo(PixelInfo pixelInfo) {
    this.pixelInfo = pixelInfo;
  }

  @Override
  public PixelInfo getPixelInfo() {
    return pixelInfo;
  }

  public Rectangle2D getOutLine(Line2D l) {
    Rectangle2D r = l.getBounds2D();
    r.setFrame(r.getX() - 1.0, r.getY() - 1.0, r.getWidth() + 2.0, r.getHeight() + 2.0);
    return r;
  }

  protected double getPixelMin() {
    E img = view2DPane.getImage();
    if (img != null) {
      return img.getPixelMin();
    }
    return 0.0;
  }

  protected double getPixelMax() {
    E img = view2DPane.getImage();
    if (img != null) {
      return img.getPixelMax();
    }
    return 0.0;
  }

  public void drawLUT(Graphics2D g2, Rectangle bound, float midFontHeight) {
    WlParams p = getWinLeveParameters();
    if (p != null && bound.height > 350) {
      DisplayByteLut lut = getLut(p);
      ColorMap fixedMap = fixedMap(lut);
      if (fixedMap != null) {
        drawFixedLUT(g2, bound, midFontHeight, fixedMap);
        return;
      }
      byte[][] table = lut.getByteLut().lutTable();
      float length = table[0].length;

      int width = 0;
      for (ViewButton b : view2DPane.getViewButtons()) {
        if (b.isVisible()
            && b.getPosition()
                == GridBagConstraints.EAST) { // absolute side: a button drawn in the image corner
          int w = b.getIcon().getIconWidth() + 5;
          if (w > width) {
            width = w;
          }
        }
      }
      float x = bound.width - 30f - width;
      float y = bound.height / 2f - length / 2f;

      g2.setPaint(Color.BLACK);
      Rectangle2D.Float rect = new Rectangle2D.Float(x - 11f, y - 2f, 12f, 2f);
      g2.draw(rect);
      int separation = 4;
      float step = length / separation;
      for (int i = 1; i < separation; i++) {
        float posY = y + i * step;
        rect.setRect(x - 6f, posY - 1f, 7f, 2f);
        g2.draw(rect);
      }
      rect.setRect(x - 11f, y + length, 12f, 2f);
      g2.draw(rect);
      rect.setRect(x - 2f, y - 2f, 23f, length + 4f);
      g2.draw(rect);

      g2.setPaint(Color.WHITE);

      double pixMin = getPixelMin();
      double pixMax = getPixelMax();
      HistogramData data =
          new HistogramData(
              new float[0], lut, 0, null, p, pixMin, pixMax, view2DPane.getMeasurableLayer());
      data.updateVoiLut(view2DPane);
      double binFactor = (pixMax - pixMin) / (length - 1);
      double stepWindow = (pixMax - pixMin) / separation;

      float shiftY = midFontHeight / 2f - g2.getFontMetrics().getDescent();
      Line2D.Float line = new Line2D.Float();
      for (int i = 0; i <= separation; i++) {
        float posY = y + i * step;
        line.setLine(x - 5f, posY, x - 1f, posY);
        g2.draw(line);
        double level = data.getLayer().pixelToRealValue((separation - i) * stepWindow + pixMin);
        String str = DecFormatter.allNumber(level);
        FontTools.paintFontOutline(
            g2, str, x - g2.getFontMetrics().stringWidth(str) - 7, posY + shiftY);
      }
      rect.setRect(x - 1f, y - 1f, 21f, length + 2f);
      g2.draw(rect);

      int limit = table[0].length - 1;
      for (int k = 0; k <= limit; k++) {
        double level = data.getLayer().pixelToRealValue((limit - k) * binFactor + pixMin);
        Color cLut = data.getFinalVoiLutColor(level);
        g2.setPaint(cLut);
        rect.setRect(x, y + k, 19f, 1f);
        g2.draw(rect);
      }
    }
  }

  // A map anchored to physical values is not stretched over the window: null for the others.
  private static ColorMap fixedMap(DisplayByteLut lut) {
    ColorMap map = lut.getByteLut().source();
    if (map == null || map.domain().kind() != DomainKind.FIXED) {
      return null;
    }
    return lut.isInvert() ? map.reversed() : map;
  }

  /**
   * Color bar of a fixed-domain map: the bar spans the map's own range, labelled in its unit,
   * whatever the window is.
   */
  private void drawFixedLUT(Graphics2D g2, Rectangle bound, float midFontHeight, ColorMap map) {
    int length = ColorMapCompiler.BYTE_LUT_ENTRIES;
    float x = bound.width - 30f - eastButtonsWidth();
    float y = bound.height / 2f - length / 2f;
    int separation = 4;
    float step = length / (float) separation;

    g2.setPaint(Color.BLACK);
    Rectangle2D.Float rect = new Rectangle2D.Float(x - 2f, y - 2f, 23f, length + 4f);
    g2.draw(rect);

    g2.setPaint(Color.WHITE);
    ColorMapDomain domain = map.domain();
    String unit = StringUtil.hasText(domain.unit()) ? " " + domain.unit() : "";
    float shiftY = midFontHeight / 2f - g2.getFontMetrics().getDescent();
    Line2D.Float line = new Line2D.Float();
    for (int i = 0; i <= separation; i++) {
      float posY = y + i * step;
      line.setLine(x - 5f, posY, x - 1f, posY);
      g2.draw(line);
      double value = domain.denormalize((separation - i) / (double) separation);
      String str = DecFormatter.allNumber(value) + unit;
      FontTools.paintFontOutline(
          g2, str, x - g2.getFontMetrics().stringWidth(str) - 7, posY + shiftY);
    }
    rect.setRect(x - 1f, y - 1f, 21f, length + 2f);
    g2.draw(rect);

    ColorMapSampler sampler = map.sampler();
    for (int k = 0; k < length; k++) {
      double value = domain.denormalize((length - 1 - k) / (double) (length - 1));
      g2.setPaint(sampler.sample(value).withAlpha(1f).toColor());
      rect.setRect(x, y + k, 19f, 1f);
      g2.draw(rect);
    }
  }

  private int eastButtonsWidth() {
    int width = 0;
    for (ViewButton b : view2DPane.getViewButtons()) {
      if (b.isVisible()
          && b.getPosition()
              == GridBagConstraints.EAST) { // absolute side: a button drawn in the image corner
        width = Math.max(width, b.getIcon().getIconWidth() + 5);
      }
    }
    return width;
  }

  private WlParams getWinLeveParameters() {
    if (view2DPane != null) {
      OpManager dispOp = view2DPane.getDisplayOpManager();
      Optional<ImageOpNode> wlOp = dispOp.getNode(WindowOp.OP_NAME);
      if (wlOp.isPresent() && wlOp.get() instanceof WindowOp windowOp) {
        return windowOp.getWindLevelParameters();
      }
    }
    return null;
  }

  private DisplayByteLut getLut(WlParams p) {
    DisplayByteLut lut = null;
    if (view2DPane != null) {
      int channels = view2DPane.getSourceImage().channels();
      if (channels == 1) {
        DisplayByteLut disLut = HistogramView.buildDisplayByteLut(view2DPane);
        if (disLut == null) {
          disLut = new DisplayByteLut(ColorLut.GRAY.getByteLut());
        }
        disLut.setInvert(p.isInverseLut());
        lut = disLut;
      }
    }

    if (lut == null) {
      lut = new DisplayByteLut(ColorLut.GRAY.getByteLut());
    }
    return lut;
  }

  public void drawScale(
      Graphics2D g2d, Rectangle bound, float fontHeight, ImageProperties imgProps) {
    drawScale(g2d, bound, fontHeight, imgProps, new Rectangle(bound.width, bound.height));
  }

  /**
   * Draws the two scales in the room left by the text: a scale is centered in the view, moved or
   * shortened to stay in its room, and not drawn when the room is too small.
   *
   * @param room the width left for the horizontal scale and the height left for the vertical one,
   *     labels included
   */
  public void drawScale(
      Graphics2D g2d, Rectangle bound, float fontHeight, ImageProperties imgProps, Rectangle room) {
    if (imgProps == null) {
      return;
    }

    double zoomFactor = view2DPane.getViewModel().getViewScale();

    double scale = imgProps.pixelSize / zoomFactor;
    FontMetrics metrics = g2d.getFontMetrics();
    int labelWidth = 5 + metrics.stringWidth("0.25 mm"); // NON-NLS
    if (StringUtil.hasText(imgProps.pixelDescription)) {
      labelWidth = Math.max(labelWidth, 5 + metrics.stringWidth(imgProps.pixelDescription));
    }
    int maxX = scaleLength(zoomFactor * imgProps.width * imgProps.rescaleX, bound.width);
    maxX = Math.min(maxX, room.width - labelWidth);
    double scaleSizex = maxX > 0 ? adjustShowScale(scale, maxX) : 0.0;

    if (showBottomScale && scaleSizex > 50.0d) {
      Unit[] unit = {imgProps.pixelUnit};
      String str = adjustLengthDisplay(scaleSizex * scale, unit);
      g2d.setStroke(new BasicStroke(1.0F));
      g2d.setPaint(Color.BLACK);

      int labelStart = room.x + room.width - labelWidth;
      double posx = centered(bound.width, scaleSizex, room.x, labelStart);
      double posy = bound.height - border - 1.5; // - 1.5 is for outline
      Line2D line = new Line2D.Double(posx, posy, posx + scaleSizex, posy);
      g2d.draw(getOutLine(line));
      line.setLine(posx, posy - thickLength, posx, posy);
      g2d.draw(getOutLine(line));
      line.setLine(posx + scaleSizex, posy - thickLength, posx + scaleSizex, posy);
      g2d.draw(getOutLine(line));
      int divisor = !str.contains("5") ? !str.contains("2") ? 10 : 2 : 5;
      double midThick = thickLength * 2.0 / 3.0;
      double smallThick = thickLength / 3.0;
      double divSquare = scaleSizex / divisor;
      for (int i = 1; i < divisor; i++) {
        line.setLine(posx + divSquare * i, posy, posx + divSquare * i, posy - midThick);
        g2d.draw(getOutLine(line));
      }
      if (divSquare > 90) {
        double secondSquare = divSquare / 10.0;
        for (int i = 0; i < divisor; i++) {
          for (int k = 1; k < 10; k++) {
            double secBar = posx + divSquare * i + secondSquare * k;
            line.setLine(secBar, posy, secBar, posy - smallThick);
            g2d.draw(getOutLine(line));
          }
        }
      }

      g2d.setPaint(Color.white);
      line.setLine(posx, posy, posx + scaleSizex, posy);
      g2d.draw(line);
      line.setLine(posx, posy - thickLength, posx, posy);
      g2d.draw(line);
      line.setLine(posx + scaleSizex, posy - thickLength, posx + scaleSizex, posy);
      g2d.draw(line);

      for (int i = 0; i < divisor; i++) {
        line.setLine(posx + divSquare * i, posy, posx + divSquare * i, posy - midThick);
        g2d.draw(line);
      }
      if (divSquare > 90) {
        double secondSquare = divSquare / 10.0;
        for (int i = 0; i < divisor; i++) {
          for (int k = 1; k < 10; k++) {
            double secBar = posx + divSquare * i + secondSquare * k;
            line.setLine(secBar, posy, secBar, posy - smallThick);
            g2d.draw(line);
          }
        }
      }
      if (StringUtil.hasText(imgProps.pixelDescription)) {
        FontTools.paintFontOutline(
            g2d,
            imgProps.pixelDescription,
            (float) (posx + scaleSizex + 5),
            (float) posy - fontHeight);
      }
      str += " " + unit[0].getAbbreviation();
      FontTools.paintFontOutline(g2d, str, (float) (posx + scaleSizex + 5), (float) posy);
    }

    int maxY = scaleLength(zoomFactor * imgProps.height * imgProps.rescaleY, bound.height);
    maxY = Math.min(maxY, room.height - Math.round(fontHeight) - 5);
    double scaleSizeY = maxY > 0 ? adjustShowScale(scale, maxY) : 0.0;

    if (scaleSizeY > 30.0d) {
      Unit[] unit = {imgProps.pixelUnit};
      String str = adjustLengthDisplay(scaleSizeY * scale, unit);

      float strokeWidth = g2d.getFont().getSize() / 15.0f;
      strokeWidth = Math.max(strokeWidth, 1.0f);
      g2d.setStroke(new BasicStroke(strokeWidth));
      g2d.setPaint(Color.black);

      double posx = border - 1.5f; // -1.5 for outline
      double posy = centered(bound.height, scaleSizeY, room.y + fontHeight + 5.0, room.getMaxY());
      Line2D line = new Line2D.Double(posx, posy, posx, posy + scaleSizeY);
      g2d.draw(getOutLine(line));
      line.setLine(posx, posy, posx + thickLength, posy);
      g2d.draw(getOutLine(line));
      line.setLine(posx, posy + scaleSizeY, posx + thickLength, posy + scaleSizeY);
      g2d.draw(getOutLine(line));
      int divisor = !str.contains("5") ? !str.contains("2") ? 10 : 2 : 5;
      double divSquare = scaleSizeY / divisor;
      double midThick = thickLength * 2.0 / 3.0;
      double smallThick = thickLength / 3.0;
      for (int i = 0; i < divisor; i++) {
        line.setLine(posx, posy + divSquare * i, posx + midThick, posy + divSquare * i);
        g2d.draw(getOutLine(line));
      }
      if (divSquare > 90) {
        double secondSquare = divSquare / 10.0;
        for (int i = 0; i < divisor; i++) {
          for (int k = 1; k < 10; k++) {
            double secBar = posy + divSquare * i + secondSquare * k;
            line.setLine(posx, secBar, posx + smallThick, secBar);
            g2d.draw(getOutLine(line));
          }
        }
      }

      g2d.setPaint(Color.WHITE);
      line.setLine(posx, posy, posx, posy + scaleSizeY);
      g2d.draw(line);
      line.setLine(posx, posy, posx + thickLength, posy);
      g2d.draw(line);
      line.setLine(posx, posy + scaleSizeY, posx + thickLength, posy + scaleSizeY);
      g2d.draw(line);
      for (int i = 0; i < divisor; i++) {
        line.setLine(posx, posy + divSquare * i, posx + midThick, posy + divSquare * i);
        g2d.draw(line);
      }
      if (divSquare > 90) {
        double secondSquare = divSquare / 10.0;
        for (int i = 0; i < divisor; i++) {
          for (int k = 1; k < 10; k++) {
            double secBar = posy + divSquare * i + secondSquare * k;
            line.setLine(posx, secBar, posx + smallThick, secBar);
            g2d.draw(line);
          }
        }
      }

      FontTools.paintFontOutline(
          g2d, str + " " + unit[0].getAbbreviation(), (int) posx, (int) (posy - 5 * strokeWidth));
    }
  }

  private static int scaleLength(double imageLength, int viewLength) {
    return (int) Math.min(imageLength, viewLength / 2.0);
  }

  /** The start of a scale centered in the view, moved to stay between two limits. */
  static double centered(int viewLength, double length, double min, double max) {
    return Math.max(min, Math.min((viewLength - length) / 2.0, max - length));
  }

  public static double adjustShowScale(double ratio, int maxLength) {
    int digits = (int) ((Math.log(maxLength * ratio) / Math.log(10)) + 1);
    double scaleLength = Math.pow(10, digits);
    double scaleSize = scaleLength / ratio;

    int loop = 0;
    while ((int) scaleSize > maxLength) {
      scaleLength /= findGeometricSuite(scaleLength);
      scaleSize = scaleLength / ratio;
      loop++;
      if (loop > 50) {
        return 0.0;
      }
    }
    return scaleSize;
  }

  public static double findGeometricSuite(double length) {
    int shift = (int) ((Math.log(length) / Math.log(10)) + 0.1);
    int firstDigit = (int) (length / Math.pow(10, shift) + 0.5);
    if (firstDigit == 5) {
      return 2.5;
    }
    return 2.0;
  }

  public static String adjustLengthDisplay(double scaleLength, Unit[] unit) {
    double adjustScaleLength = scaleLength;

    Unit adjustUnit = unit[0];

    if (scaleLength < 1.0) {
      Unit down = adjustUnit;
      while ((down = down.getNextSmallerUnit().orElse(null)) != null) {
        double length = scaleLength * down.getConversionRatio(unit[0].getFactorToMeters());
        if (length > 1) {
          adjustUnit = down;
          adjustScaleLength = length;
          break;
        }
      }
    } else if (scaleLength > 10.0) {
      Unit up = adjustUnit;
      while ((up = up.getNextLargerUnit().orElse(null)) != null) {
        double length = scaleLength * up.getConversionRatio(unit[0].getFactorToMeters());
        if (length < 1) {
          break;
        }
        adjustUnit = up;
        adjustScaleLength = length;
      }
    }
    // Trick to keep the value as a return parameter
    unit[0] = adjustUnit;
    if (adjustScaleLength < 1.0) {
      return adjustScaleLength < 0.001
          ? DecFormatter.scientificFormat(adjustScaleLength)
          : DecFormatter.fourDecimal(adjustScaleLength);
    }
    return adjustScaleLength > 50000.0
        ? DecFormatter.scientificFormat(adjustScaleLength)
        : DecFormatter.twoDecimal(adjustScaleLength);
  }
}
