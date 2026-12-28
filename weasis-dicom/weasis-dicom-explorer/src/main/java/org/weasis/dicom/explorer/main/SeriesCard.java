/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JComponent;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.ToolTipManager;
import javax.swing.TransferHandler;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.SeriesImporter;
import org.weasis.core.api.media.data.SeriesState;
import org.weasis.core.api.media.data.SeriesThumbnail;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.api.util.FontItem;
import org.weasis.core.api.util.FontTools;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ResourceIconPath;
import org.weasis.core.ui.editor.image.PlayViewButton;
import org.weasis.core.ui.editor.image.ViewButton;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.AbstractKOSpecialElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.HiddenSeriesManager;
import org.weasis.dicom.codec.ObjectKind;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.items.ExplorerActions;
import org.weasis.dicom.explorer.items.Interest;
import org.weasis.dicom.explorer.items.ObjectItem;
import org.weasis.dicom.explorer.items.SeriesBadge;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.dicom.explorer.items.StudyContents;
import org.weasis.dicom.explorer.wado.LoadSeries;
import org.weasis.launcher.UiOrientation;

/**
 * A card of the card modes: the picture of a series (or the icon of a non-image object) with its
 * facts. Upright, except in a single column at the small density: sideways there (picture on the
 * left), so a narrow panel reads it like a list row with a picture. A series card behaves like a
 * thumbnail: same selection, context menu, keys, double click and drag onto a view.
 */
final class SeriesCard extends JComponent implements CardGridPanel.Cell {

  /** What the cards share with the pane that holds them. */
  interface Context {
    DicomExplorer explorer();

    CardThumbnails images();

    /** The images shown while the pointer scrubs a picture. */
    SeriesFrames frames();

    boolean isFocusedObject(ObjectItem item);

    void focusObject(ObjectItem item);
  }

  private static final int PAD = 6;
  private static final int SIDE_PICTURE = 56;

  /** How long the pointer stays on a picture before it browses the images, in milliseconds. */
  private static final int BROWSE_DELAY = 150;

  /** An icon painted over the picture and what it says. */
  private record Mark(Rectangle bounds, String tooltip) {}

  private final Context context;
  private final SeriesItem series;
  private final ObjectItem object;
  private boolean hover;
  private Point pressPoint;

  /** The image under the pointer while it scrubs the picture, -1 when it does not. */
  private int scrub = -1;

  /** Runs while the pointer has just come on the picture: crossing a card leaves it as it is. */
  private final Timer browseDelay = new Timer(BROWSE_DELAY, _ -> startBrowsing());

  private boolean browsing;
  private Point pointer;

  /** What the last painting placed: the icons, the line of the marks, a title that is cut. */
  private final List<Mark> marks = new ArrayList<>();

  private Rectangle marksLine;
  private boolean titleCut;

  private BufferedImage lastFrame;
  private int lastRevision;

  /** Pauses and resumes the download, shown over the picture while there is one. */
  private PlayViewButton transferButton;

  private SeriesCard(Context context, SeriesItem series, ObjectItem object) {
    this.context = Objects.requireNonNull(context);
    this.series = series;
    this.object = object;
    browseDelay.setRepeats(false);
    setOpaque(false);
    setFocusable(true);
    addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseEntered(MouseEvent e) {
            hover = true;
            repaint();
          }

          @Override
          public void mouseExited(MouseEvent e) {
            hover = false;
            transferHover = false;
            stopBrowsing();
            repaint();
          }
        });
    if (series != null) {
      installSeriesBehavior();
    } else {
      installObjectBehavior();
    }
    // Texts are read when shown: built under a command, they would keep the command's mask
    ToolTipManager.sharedInstance().registerComponent(this);
  }

  static SeriesCard of(Context context, SeriesItem item) {
    return new SeriesCard(context, Objects.requireNonNull(item), null);
  }

  static SeriesCard of(Context context, ObjectItem item) {
    return new SeriesCard(context, null, Objects.requireNonNull(item));
  }

  DicomSeries getSeries() {
    return series == null ? null : series.series();
  }

  private void installSeriesBehavior() {
    DicomExplorer explorer = context.explorer();
    DicomSeries dicomSeries = series.series();
    LoadSeries loader =
        dicomSeries.getSeriesLoader() instanceof LoadSeries loadSeries ? loadSeries : null;
    // The thumbnail adapter owns the selection, the context menu, the keys and the double click
    ThumbnailMouseAndKeyAdapter adapter =
        new ThumbnailMouseAndKeyAdapter(dicomSeries, explorer.getDataExplorerModel(), loader);
    addMouseListener(adapter);
    addKeyListener(adapter);
    setTransferHandler(
        new SeriesDragHandler(
            () -> dicomSeries,
            s -> {
              BufferedImage image = context.images().get(s, GuiUtils.getScaleLength(64));
              return image == null ? null : (Icon) new ImageIcon(image);
            },
            () -> pressPoint = null));
    MouseAdapter drag =
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            boolean left = SwingUtilities.isLeftMouseButton(e);
            pressPoint = left && !pressTransferButton(e.getPoint()) ? e.getPoint() : null;
          }

          @Override
          public void mouseReleased(MouseEvent e) {
            pressPoint = null;
          }

          @Override
          public void mouseDragged(MouseEvent e) {
            if (pressPoint != null
                && pressPoint.distance(e.getPoint()) > GuiUtils.getScaleLength(5)) {
              pressPoint = null;
              getTransferHandler().exportAsDrag(SeriesCard.this, e, TransferHandler.COPY);
            }
          }
        };
    addMouseListener(drag);
    addMouseMotionListener(drag);
    addMouseMotionListener(
        new MouseAdapter() {
          @Override
          public void mouseMoved(MouseEvent e) {
            hoverTransfer(isOnTransferButton(e.getPoint()));
            pointAt(e.getPoint());
          }
        });
  }

  private boolean isOnTransferButton(Point p) {
    return transferButton != null && transferButton.isVisible() && transferButton.contains(p);
  }

  /** Pauses or resumes the download when the point is on the button; false elsewhere. */
  boolean pressTransferButton(Point p) {
    if (!isOnTransferButton(p)) {
      return false;
    }
    toggleTransfer(series.series());
    return true;
  }

  /** The center of the pause / resume button, null while the card has none. */
  Point transferButtonCenter() {
    if (transferButton == null || !transferButton.isVisible()) {
      return null;
    }
    Icon icon = transferButton.getIcon();
    return new Point(
        (int) transferButton.x + icon.getIconWidth() / 2,
        (int) transferButton.y + icon.getIconHeight() / 2);
  }

  /** Pauses the download of a series, or resumes it. */
  static void toggleTransfer(DicomSeries series) {
    SeriesImporter loader = series.getSeriesLoader();
    if (loader == null) {
      return;
    }
    if (loader.isStopped()) {
      loader.resume();
    } else {
      loader.stop();
    }
  }

  /** Browses the images of the series with the pointer across the picture, after a short stay. */
  void pointAt(Point p) {
    if (!isBrowsable(p) || isOnTransferButton(p)) {
      stopBrowsing();
      return;
    }
    if (markAt(p) != null) {
      return; // Keeps the image shown while the icon tells what it is
    }
    pointer = p;
    if (browsing) {
      showImageAt(p);
    } else if (!browseDelay.isRunning()) {
      browseDelay.start();
    }
  }

  /** The image under the pointer, -1 when the card shows its own picture. */
  int browsedImage() {
    return scrub;
  }

  /** The point is on a picture that has several images to show. */
  private boolean isBrowsable(Point p) {
    return series != null
        && pictureBounds().contains(p)
        && context.frames().count(series.series()) > 1;
  }

  void startBrowsing() {
    if (pointer != null) {
      browsing = true;
      showImageAt(pointer);
    }
  }

  private void stopBrowsing() {
    browseDelay.stop();
    browsing = false;
    pointer = null;
    lastFrame = null;
    if (scrub >= 0) {
      scrub = -1;
      repaint(pictureBounds());
    }
  }

  private void showImageAt(Point p) {
    Rectangle picture = pictureBounds();
    int count = context.frames().count(series.series());
    int index = SeriesFrames.indexAt((p.x - picture.x) / (double) picture.width, count);
    if (index != scrub) {
      scrub = index;
      repaint(picture);
    }
  }

  @Override
  public void removeNotify() {
    stopBrowsing();
    super.removeNotify();
  }

  private Mark markAt(Point p) {
    for (Mark mark : marks) {
      if (mark.bounds().contains(p)) {
        return mark;
      }
    }
    return null;
  }

  private void installObjectBehavior() {
    addMouseListener(
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            if (SwingUtilities.isLeftMouseButton(e)) {
              requestFocusInWindow();
              context.focusObject(object);
            }
          }

          @Override
          public void mouseClicked(MouseEvent e) {
            if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
              SeriesListPane.openObject(object, context.explorer().getDataExplorerModel());
            }
          }
        });
  }

  /** The picture browses its images; the button and the icons over it and the texts explain. */
  @Override
  public String getToolTipText(MouseEvent event) {
    if (series == null) {
      return objectTooltip();
    }
    Point p = event.getPoint();
    Transfer transfer = isOnTransferButton(p) ? Transfer.of(series.series()) : null;
    if (transfer != null) {
      return TransferButton.tooltip(transfer);
    }
    Mark mark = markAt(p);
    if (mark != null) {
      return mark.tooltip();
    }
    if (isBrowsable(p)) {
      return null;
    }
    String text = marksLine != null && marksLine.contains(p) ? marksTooltip() : "";
    return html(text.isEmpty() ? seriesTooltip() : text);
  }

  /** Under the card, out of the way of its picture; at the pointer for what is over the picture. */
  @Override
  public Point getToolTipLocation(MouseEvent event) {
    Point p = event.getPoint();
    // A location without text would keep the last tooltip open over the picture
    if (isOnTransferButton(p) || markAt(p) != null || getToolTipText(event) == null) {
      return null;
    }
    Rectangle visible = getVisibleRect();
    int x = getComponentOrientation().isLeftToRight() ? 0 : getWidth();
    return new Point(x, visible.y + visible.height + GuiUtils.getScaleLength(2));
  }

  private static String html(String lines) {
    return lines.isEmpty() ? null : GuiUtils.HTML_START + lines + GuiUtils.HTML_END;
  }

  private static String line(String text) {
    return text + GuiUtils.HTML_BR;
  }

  /** What the card does not show: a title that is cut, the date, the size, the missing images. */
  private String seriesTooltip() {
    StringBuilder tip = new StringBuilder();
    if (titleCut) {
      tip.append(line("<b>" + ItemTexts.escape(title()) + "</b>")); // NON-NLS
    }
    series.series().addFactsToolTips(tip);
    if (series.series().getSeriesLoader() instanceof LoadSeries loader
        && loader.getMissingImageCount() > 0) {
      tip.append(
          line(
              Bundles.labeled(
                  Messages.getString("DicomExplorer.transfer_missing"),
                  loader.getMissingImageCount())));
    }
    return tip.append(marksTooltip()).toString();
  }

  /** What the last line of the card stands for: images of interest, derivation, objects. */
  private String marksTooltip() {
    StringBuilder tip = new StringBuilder();
    SeriesThumbnail.Badge badge =
        InterestBadge.of(
            Interest.of(series.series()),
            series.series().getTagValue(TagW.Derivation) instanceof String derivation
                ? derivation
                : null);
    if (badge != null) {
      tip.append(line(badge.tooltip()));
    }
    Set<ObjectKind> kinds = StudyContents.kindsReferencing(series.seriesUID());
    if (!kinds.isEmpty()) {
      tip.append(line(referencedBy(kinds)));
    }
    return tip.toString();
  }

  private static String referencedBy(Set<ObjectKind> kinds) {
    return Bundles.labeled(
        Messages.getString("DicomExplorer.facet_objects"),
        kinds.stream().map(FacetChipBar::kindLabel).collect(Collectors.joining(", ")));
  }

  /** What an icon over the picture stands for: the objects behind it, or the badge of a plugin. */
  private String iconTooltip(ResourceIconPath icon) {
    Set<ObjectKind> kinds = StudyContents.kindsOfIcon(series.seriesUID(), icon);
    if (!kinds.isEmpty()) {
      return referencedBy(kinds);
    }
    return ExplorerActions.badges(series.series()).stream()
        .filter(badge -> icon.equals(badge.icon()) && StringUtil.hasText(badge.label()))
        .map(SeriesBadge::label)
        .findFirst()
        .orElse(null);
  }

  private String objectTooltip() {
    if (object.element() instanceof AbstractKOSpecialElement ko) {
      return ko.getDocumentTitle();
    }
    String tip =
        object.descriptor().provenance() == null
            ? object.descriptor().creator()
            : object.descriptor().provenance().describe();
    return StringUtil.hasText(tip) ? tip : null;
  }

  // ----- texts

  private String tag() {
    return series != null
        ? StringUtil.getEmptyStringIfNull(series.modality())
        : object.kind().getId().toUpperCase();
  }

  private String title() {
    if (series != null) {
      String description = ItemTexts.describe(series.series());
      return description.isEmpty() ? ItemTexts.number(series) : description; // NOSONAR never null
    }
    return StringUtil.getEmptyStringIfNull(object.label());
  }

  private String meta() {
    List<String> parts = new ArrayList<>();
    if (series != null) {
      String number = ItemTexts.number(series);
      if (!number.isEmpty() && !number.equals(title())) {
        parts.add("#" + number);
      }
      if (series.imageCount() > 0) {
        parts.add(Messages.format("DicomExplorer.card_images", series.imageCount()));
      }
      String time = ItemTexts.time(series.date());
      if (!time.isEmpty()) {
        parts.add(time);
      }
    } else {
      int n = object.descriptor().referencedImages();
      if (n > 0) {
        parts.add(Messages.format("DicomExplorer.card_images", n));
      }
      String time = ItemTexts.time(object.date());
      if (!time.isEmpty()) {
        parts.add(time);
      }
    }
    return UiOrientation.join(" · ", parts);
  }

  private String badges() {
    if (series != null) {
      return String.join(" · ", ItemTexts.flags(context.explorer(), series));
    }
    return StringUtil.getEmptyStringIfNull(object.descriptor().creator());
  }

  // ----- geometry

  private boolean isSideways() {
    return getParent() instanceof CardGridPanel grid && isSideways(grid.columns());
  }

  private boolean isSideways(int columns) {
    return columns == 1 && context.explorer().getListDensity() == ListDensity.SMALL;
  }

  private int textHeight() {
    FontMetrics title = getFontMetrics(FontItem.SMALL_SEMIBOLD.getFont());
    FontMetrics mini = getFontMetrics(FontItem.MINI.getFont());
    return title.getHeight() + 2 * mini.getHeight() + GuiUtils.getScaleLength(2);
  }

  private static int pictureHeight(int width) {
    int pad = GuiUtils.getScaleLength(PAD);
    int h = (width - 2 * pad) * 3 / 4;
    return Math.clamp(h, GuiUtils.getScaleLength(48), GuiUtils.getScaleLength(220));
  }

  @Override
  public int cellHeight(int width, int columns) {
    int pad = GuiUtils.getScaleLength(PAD);
    if (isSideways(columns)) {
      return Math.max(GuiUtils.getScaleLength(SIDE_PICTURE), textHeight()) + 2 * pad;
    }
    return pad + pictureHeight(width) + pad + textHeight() + pad;
  }

  // ----- painting

  private boolean isSelected() {
    return series != null && context.explorer().getSelectionList().contains(series.series());
  }

  private boolean isRelated() {
    DicomExplorer explorer = context.explorer();
    return series != null
        ? explorer.isRelatedSeries(series.seriesUID())
        : explorer.isRelatedObject(object.descriptor().sopInstanceUID())
            || context.isFocusedObject(object);
  }

  @Override
  protected void paintComponent(Graphics graphics) {
    Graphics2D g = (Graphics2D) graphics.create();
    try {
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      paintCard(g);
    } finally {
      g.dispose();
    }
  }

  private void paintCard(Graphics2D g) {
    int w = getWidth();
    int h = getHeight();
    int pad = GuiUtils.getScaleLength(PAD);
    int arc = GuiUtils.getScaleLength(8);
    Color base = CardThumbnails.color("List.background", Color.DARK_GRAY);
    Color fg = CardThumbnails.color("List.foreground", Color.LIGHT_GRAY);
    boolean selected = isSelected();
    Color back =
        selected
            ? CardThumbnails.color(SeriesSelectionModel.SELECTION_BACKGROUND, Color.GRAY)
            : CardThumbnails.blend(base, fg, hover ? 0.12 : 0.06);
    Color text =
        selected ? CardThumbnails.color(SeriesSelectionModel.SELECTION_FOREGROUND, fg) : fg;
    // Secondary text: the main text toward the card, readable on both themes
    Color muted = CardThumbnails.blend(text, back, selected ? 0.25 : 0.38);
    g.setColor(back);
    g.fillRoundRect(0, 0, w, h, arc, arc);
    if (isRelated()) {
      float stroke = GuiUtils.getScaleLength(2);
      g.setColor(CardThumbnails.relatedColor());
      g.setStroke(new BasicStroke(stroke));
      g.drawRoundRect(1, 1, w - 3, h - 3, arc, arc);
    } else if (isFocusOwner()) {
      g.setColor(CardThumbnails.blend(back, fg, 0.35));
      g.drawRoundRect(0, 0, w - 1, h - 1, arc, arc);
    }

    Rectangle picture = pictureBounds();
    int tx;
    int ty;
    if (isSideways()) {
      tx = picture.x + picture.width + GuiUtils.getScaleLength(8);
      ty = Math.max(pad, (h - textHeight()) / 2);
    } else {
      tx = pad;
      ty = picture.y + picture.height + pad;
    }
    paintPicture(g, picture.x, picture.y, picture.width, picture.height);
    paintTexts(g, tx, ty, w - tx - pad, back, text, muted);
  }

  private Rectangle pictureBounds() {
    int pad = GuiUtils.getScaleLength(PAD);
    if (isSideways()) {
      int side = GuiUtils.getScaleLength(SIDE_PICTURE);
      return new Rectangle(pad, (getHeight() - side) / 2, side, side);
    }
    int w = getWidth();
    return new Rectangle(pad, pad, w - 2 * pad, pictureHeight(w));
  }

  private void paintPicture(Graphics2D g, int x, int y, int w, int h) {
    if (series != null) {
      int size = Math.max(w, h);
      BufferedImage image = null;
      if (scrub >= 0) {
        BufferedImage frame = context.frames().get(series.series(), scrub, size);
        int revision = SeriesFrames.revisionOf(series.series());
        if (frame != null) {
          lastFrame = frame;
          lastRevision = revision;
        } else if (revision != lastRevision) {
          lastFrame = null; // its regions to hide may have changed
        }
        image = lastFrame;
      }
      if (image == null) {
        image = context.images().get(series.series(), size);
      }
      CardThumbnails.draw(g, image, x, y, w, h);
      if (image == null) {
        drawCentered(g, tag(), x, y, w, h, Color.GRAY);
      }
      if (scrub >= 0) {
        drawScrubPosition(
            g, scrub, context.frames().count(series.series()), new Rectangle(x, y, w, h));
      }
      paintMarks(g, new Rectangle(x, y, w, h));
      return;
    }
    int arc = GuiUtils.getScaleLength(6);
    g.setColor(CardThumbnails.color("Panel.background", Color.DARK_GRAY));
    g.fillRoundRect(x, y, w, h, arc, arc);
    int size = GuiUtils.getScaleLength(24);
    Icon icon = object.icon() == null ? null : ResourceUtil.getIcon(object.icon(), size, size);
    if (icon != null) {
      icon.paintIcon(
          this, g, x + (w - icon.getIconWidth()) / 2, y + (h - icon.getIconHeight()) / 2);
    } else {
      drawCentered(g, tag(), x, y, w, h, Color.GRAY);
    }
  }

  /**
   * What the thumbnail draws over the picture: open or active, part of a split series, images
   * present and announced, then the running transfer or the objects that reference the series.
   */
  private void paintMarks(Graphics2D g, Rectangle r) {
    int inset = GuiUtils.getScaleLength(3);
    marks.clear();
    SeriesState state = SeriesState.of(series.series());
    state.paintOpenMark(g, r.x + inset, r.y + inset, GuiUtils.getScaleLength(10));
    if (scrub < 0) {
      g.setFont((isSideways() ? FontItem.MICRO_SEMIBOLD : FontItem.MINI_SEMIBOLD).getFont());
      FontMetrics fm = g.getFontMetrics();
      String split = state.splitLabel();
      if (split != null) {
        FontTools.paintColorFontOutline(
            g,
            split,
            r.x + (float) r.width - inset - fm.stringWidth(split),
            r.y + (float) inset + fm.getAscent(),
            GuiUtils.IconColor.ACTIONS_BLUE.getColor());
      }
      // A small picture keeps its room: the line beside it gives the count of a complete series
      String count = isSideways() && !state.isPartial() ? null : state.countLabel();
      if (count != null) {
        FontTools.paintColorFontOutline(
            g,
            count,
            r.x + (float) inset,
            r.y + (float) r.height - inset - fm.getDescent(),
            state.countColor());
      }
    }
    if (!paintTransfer(g, r, inset)) {
      paintIcons(g, r, inset);
    }
  }

  /** The progress and the pause / resume button of a running or stopped transfer. */
  private boolean paintTransfer(Graphics2D g, Rectangle r, int inset) {
    JProgressBar bar = placeTransfer(r, inset);
    if (bar == null) {
      return false;
    }
    int bx = r.x + r.width - bar.getWidth();
    int by = r.y + r.height - bar.getHeight();
    g.translate(bx, by);
    bar.paint(g);
    g.translate(-bx, -by);
    ViewButton.drawButtonBackground(g, this, transferButton, transferButton.getIcon());
    return true;
  }

  /** Places the button beside the progress bar and returns the bar, null without transfer. */
  JProgressBar placeTransfer(Rectangle r, int inset) {
    SeriesThumbnail thumbnail = thumbnail();
    JProgressBar bar = thumbnail == null ? null : thumbnail.getProgressBar();
    SeriesImporter loader = series.series().getSeriesLoader();
    boolean shown = bar != null && bar.isVisible() && loader != null;
    if (transferButton != null) {
      transferButton.setVisible(shown);
    }
    if (!shown) {
      return null;
    }
    if (transferButton == null) {
      transferButton = new PlayViewButton((_, _, _) -> toggleTransfer(series.series()));
      transferButton.setVisible(true);
    }
    transferButton.setState(
        loader.isStopped() ? PlayViewButton.eState.PLAY : PlayViewButton.eState.PAUSE);
    Icon icon = transferButton.getIcon();
    transferButton.x = r.x + r.width - bar.getWidth() - (double) icon.getIconWidth() - inset;
    transferButton.y = r.y + r.height - (double) icon.getIconHeight() - 2.0 * inset;
    return bar;
  }

  /** The icons of the objects that reference the series and of the plugins, from the bottom. */
  private void paintIcons(Graphics2D g, Rectangle r, int inset) {
    Set<ResourceIconPath> paths =
        ExplorerActions.withBadgeIcons(
            HiddenSeriesManager.getRelatedIcons(series.seriesUID()), series.series());
    if (paths == null) {
      return;
    }
    int y = r.y + r.height;
    for (ResourceIconPath path : paths) {
      Icon icon = ResourceUtil.getIcon(path);
      y -= icon.getIconHeight() + inset;
      if (y < r.y) {
        return;
      }
      int x = r.x + r.width - icon.getIconWidth() - inset;
      icon.paintIcon(this, g, x, y);
      String tooltip = iconTooltip(path);
      if (tooltip != null) {
        marks.add(
            new Mark(new Rectangle(x, y, icon.getIconWidth(), icon.getIconHeight()), tooltip));
      }
    }
  }

  /** The position of the scrubbed image: a bar along the bottom and "n / N" in a corner. */
  static void drawScrubPosition(Graphics2D g, int index, int count, Rectangle r) {
    if (count <= 1) {
      return;
    }
    int bar = Math.max(2, GuiUtils.getScaleLength(3));
    g.setColor(new Color(255, 255, 255, 60));
    g.fillRect(r.x, r.y + r.height - bar, r.width, bar);
    g.setColor(CardThumbnails.color("Component.accentColor", new Color(0x3d8bfd)));
    int done = (int) Math.round(r.width * (index + 1) / (double) count);
    g.fillRect(r.x, r.y + r.height - bar, done, bar);
    String s = (index + 1) + " / " + count;
    g.setFont(FontItem.MINI.getFont());
    FontMetrics fm = g.getFontMetrics();
    int pad = GuiUtils.getScaleLength(3);
    int tw = fm.stringWidth(s) + 2 * pad;
    int th = fm.getHeight();
    int tx = r.x + r.width - tw - pad;
    int ty = r.y + pad;
    if (tw + 2 * pad > r.width) {
      return;
    }
    g.setColor(new Color(0, 0, 0, 150));
    g.fillRoundRect(tx, ty, tw, th, th / 2, th / 2);
    g.setColor(Color.WHITE);
    g.drawString(s, tx + pad, ty + fm.getAscent());
  }

  private void drawCentered(Graphics2D g, String s, int x, int y, int w, int h, Color color) {
    g.setFont(FontItem.SMALL_SEMIBOLD.getFont());
    FontMetrics fm = g.getFontMetrics();
    g.setColor(color);
    g.drawString(s, x + (w - fm.stringWidth(s)) / 2, y + (h - fm.getHeight()) / 2 + fm.getAscent());
  }

  private void paintTexts(
      Graphics2D g, int x, int y, int width, Color back, Color text, Color muted) {
    Font titleFont = FontItem.SMALL_SEMIBOLD.getFont();
    Font mini = FontItem.MINI.getFont();
    FontMetrics tfm = g.getFontMetrics(titleFont);
    FontMetrics mfm = g.getFontMetrics(mini);
    int cx = x;
    String tag = tag();
    if (!tag.isEmpty()) {
      Font tagFont = FontItem.MINI_SEMIBOLD.getFont();
      FontMetrics gfm = g.getFontMetrics(tagFont);
      int tw = gfm.stringWidth(tag) + GuiUtils.getScaleLength(8);
      int th = gfm.getHeight();
      int top = y + (tfm.getHeight() - th) / 2;
      // A neutral chip: the modality is read, not alerted
      g.setColor(CardThumbnails.blend(back, text, 0.22));
      g.fillRoundRect(cx, top, tw, th, th / 2, th / 2);
      g.setColor(text);
      g.setFont(tagFont);
      g.drawString(tag, cx + GuiUtils.getScaleLength(4), top + gfm.getAscent());
      cx += tw + GuiUtils.getScaleLength(5);
    }
    g.setFont(titleFont);
    g.setColor(text);
    String title = title();
    titleCut = tfm.stringWidth(title) > x + width - cx;
    g.drawString(fit(title, tfm, x + width - cx), cx, y + tfm.getAscent());
    int line = y + tfm.getHeight() + GuiUtils.getScaleLength(2);
    g.setFont(mini);
    g.setColor(muted);
    g.drawString(fit(meta(), mfm, width), x, line + mfm.getAscent());
    line += mfm.getHeight();
    String badges = badges();
    marksLine =
        series == null || badges.isEmpty() ? null : new Rectangle(x, line, width, mfm.getHeight());
    if (!badges.isEmpty()) {
      g.setColor(series != null ? CardThumbnails.relatedColor() : muted);
      g.drawString(fit(badges, mfm, width), x, line + mfm.getAscent());
    }
  }

  /** The text cut with an ellipsis to the width. */
  static String fit(String s, FontMetrics fm, int width) {
    if (s == null || s.isEmpty() || fm.stringWidth(s) <= width) {
      return s == null ? "" : s;
    }
    String ellipsis = "…";
    int end = s.length();
    while (end > 0 && fm.stringWidth(s.substring(0, end)) + fm.stringWidth(ellipsis) > width) {
      end--;
    }
    return end == 0 ? "" : s.substring(0, end) + ellipsis;
  }
}
