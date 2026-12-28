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

import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.List;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.UIManager;
import javax.swing.table.TableCellRenderer;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.SeriesState;
import org.weasis.core.api.util.FontItem;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.AbstractKOSpecialElement;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.items.ObjectItem;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.dicom.explorer.main.SeriesListPane.ObjectRow;
import org.weasis.dicom.explorer.main.SeriesListPane.Row;
import org.weasis.dicom.explorer.main.SeriesListPane.SeriesRow;
import org.weasis.dicom.explorer.main.SeriesListPane.StudyRow;
import org.weasis.launcher.UiOrientation;

/**
 * Paints a row of the compact list over the whole width: a study as a band with its fold arrow, a
 * series or an object on two lines while the panel is narrow (the description has a line of its
 * own), on one line with aligned columns once it is wide. A detail that does not fit is left out
 * rather than cut. The positions count from the leading edge, so a right-to-left panel mirrors.
 */
final class SeriesListRenderer extends JComponent implements TableCellRenderer {

  /** Logical width from which a series takes one line. */
  static final int WIDE = 440;

  private static final int PAD = 6;
  private static final int GUTTER = 14; // the fold arrow of a study, the open mark of a series
  private static final int GAP = 6;
  private static final int NUMBER_WIDTH = 44;

  private final transient SeriesListPane pane;
  private final transient DicomExplorer explorer;
  private transient Row row;
  private boolean selected;
  private boolean hover;
  private boolean transferHover;
  private boolean ltr = true;

  SeriesListRenderer(DicomExplorer explorer, SeriesListPane pane) {
    this.explorer = explorer;
    this.pane = pane;
  }

  // ----- geometry shared with the pane

  /** Whether the series and the objects take two lines in a panel of that width in pixels. */
  static boolean isTwoLines(ListDensity density, int width) {
    return density != ListDensity.SMALL && width < GuiUtils.getScaleLength(WIDE);
  }

  /** Height in pixels of a series or object row. */
  int itemHeight(ListDensity density, boolean twoLines) {
    // The two lines of the large density leave room for a larger picture
    int extra = twoLines && density == ListDensity.LARGE ? 16 : 0;
    int height = GuiUtils.getScaleLength(density.getRowHeight() + extra);
    int title = getFontMetrics(FontItem.SMALL.getFont()).getHeight();
    int text = twoLines ? title + getFontMetrics(FontItem.MINI.getFont()).getHeight() : title;
    return Math.max(height, text + GuiUtils.getScaleLength(twoLines ? 8 : 4));
  }

  /** Width in pixels, at the end of the rows, of the button of a transfer with its margins. */
  static int transferWidth() {
    return GuiUtils.getScaleLength(TransferButton.ROW_SIZE + 2 * PAD);
  }

  /** The end of the texts of a series or an object. */
  private int textEnd() {
    return getWidth() - (pane.hasTransfers() ? transferWidth() : GuiUtils.getScaleLength(PAD));
  }

  private void paintTransfer(Graphics2D g) {
    Transfer transfer =
        pane.hasTransfers() && row instanceof SeriesRow s ? Transfer.of(s.item().series()) : null;
    if (transfer != null) {
      int side = Math.min(GuiUtils.getScaleLength(TransferButton.ROW_SIZE), getHeight() - 2);
      int x = getWidth() - (transferWidth() + side) / 2;
      TransferButton.paint(
          g,
          new Rectangle(lead(x, side), (getHeight() - side) / 2, side, side),
          transfer,
          transferHover);
    }
  }

  /** Height in pixels of a study row. */
  int studyHeight(ListDensity density) {
    int text = getFontMetrics(FontItem.SMALL_SEMIBOLD.getFont()).getHeight();
    return text + GuiUtils.getScaleLength(density == ListDensity.SMALL ? 6 : 10);
  }

  // ----- renderer

  @Override
  public Component getTableCellRendererComponent(
      JTable table, Object value, boolean isSelected, boolean hasFocus, int index, int column) {
    row = pane.rowAt(index);
    // The selection of the explorer: it stays while the keyboard is on a study row
    selected =
        row instanceof SeriesRow s
            ? explorer.getSelectionList().isSelected(s.item().series())
            : isSelected;
    hover = pane.isHovered(index);
    transferHover = pane.isTransferHovered(index);
    ltr = table.getComponentOrientation().isLeftToRight();
    setComponentOrientation(table.getComponentOrientation());
    setToolTipText(StringUtil.hasText(tooltip()) ? tooltip() : null);
    return this;
  }

  private String tooltip() {
    return switch (row) {
      case StudyRow st -> {
        List<String> parts = studyFacts(st);
        parts.addFirst(ItemTexts.studyTitle(st.study()));
        parts.add(ItemTexts.opensWith(explorer, st.study()));
        yield join(parts);
      }
      case SeriesRow s -> {
        List<String> parts = new ArrayList<>(List.of(title(s.item())));
        parts.addAll(seriesFacts(s.item()));
        parts.addAll(ItemTexts.marks(explorer, s.item()));
        yield join(parts);
      }
      case ObjectRow o -> {
        List<String> parts = new ArrayList<>();
        parts.add(objectTip(o.item()));
        parts.add(ItemTexts.objectNewTip(explorer, o.item()));
        parts.removeIf(p -> !StringUtil.hasText(p));
        yield join(parts);
      }
      case null -> null;
    };
  }

  private static String objectTip(ObjectItem item) {
    if (item.element() instanceof AbstractKOSpecialElement ko) {
      return ko.getDocumentTitle();
    }
    return item.descriptor().provenance() == null
        ? item.descriptor().creator()
        : item.descriptor().provenance().describe();
  }

  @Override
  protected void paintComponent(Graphics graphics) {
    if (row == null) {
      return;
    }
    Graphics2D g = (Graphics2D) graphics.create();
    try {
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      if (row instanceof StudyRow st) {
        paintStudy(g, st);
      } else {
        paintItem(g);
      }
    } finally {
      g.dispose();
    }
  }

  private void paintStudy(Graphics2D g, StudyRow st) {
    Color base = CardThumbnails.color("List.background", Color.DARK_GRAY);
    Color fg = CardThumbnails.color("List.foreground", Color.LIGHT_GRAY);
    Color back = CardThumbnails.blend(base, fg, hover ? 0.2 : 0.12);
    int w = getWidth();
    int h = getHeight();
    g.setColor(back);
    g.fillRect(0, 0, w, h);
    g.setColor(base);
    g.fillRect(0, h - 1, w, 1); // between two folded studies
    if (selected) {
      int bar = GuiUtils.getScaleLength(3);
      g.setColor(CardThumbnails.relatedColor());
      g.fillRect(lead(0, bar), 0, bar, h);
    }

    boolean folded = pane.isCollapsed(st.contents().studyUID());
    int gutter = GuiUtils.getScaleLength(PAD + GUTTER);
    Icon arrow = UIManager.getIcon(folded ? "Tree.collapsedIcon" : "Tree.expandedIcon"); // NON-NLS
    if (arrow != null) {
      int x = GuiUtils.getScaleLength(PAD);
      arrow.paintIcon(this, g, lead(x, arrow.getIconWidth()), (h - arrow.getIconHeight()) / 2);
    }

    Font font = FontItem.SMALL_SEMIBOLD.getFont();
    int right = w - GuiUtils.getScaleLength(PAD);
    int used = text(g, font, fg, ItemTexts.studyTitle(st.study()), gutter, right - gutter, 0, h);
    Font mini = FontItem.MINI.getFont();
    int free = right - gutter - used - 2 * GuiUtils.getScaleLength(GAP);
    String facts = fitting(studyFacts(st), g.getFontMetrics(mini), free);
    trailing(g, mini, CardThumbnails.blend(fg, back, 0.38), facts, right, free, h);
  }

  private void paintItem(Graphics2D g) {
    Color base = CardThumbnails.color("List.background", Color.DARK_GRAY);
    Color fg = CardThumbnails.color("List.foreground", Color.LIGHT_GRAY);
    Color back = base;
    Color text = fg;
    if (selected) {
      back = CardThumbnails.color(SeriesSelectionModel.SELECTION_BACKGROUND, Color.GRAY);
      text = CardThumbnails.color(SeriesSelectionModel.SELECTION_FOREGROUND, fg);
    } else if (pane.isRelated(row)) {
      // Reverse highlighting: the series the focused object references, the objects referencing
      // the selected series
      back = CardThumbnails.blend(base, CardThumbnails.relatedColor(), 0.25);
    } else if (hover) {
      back = CardThumbnails.blend(base, fg, 0.06);
    }
    g.setColor(back);
    g.fillRect(0, 0, getWidth(), getHeight());

    if (row instanceof SeriesRow s) {
      int mark = GuiUtils.getScaleLength(7);
      SeriesState.of(s.item().series())
          .paintOpenMark(
              g, lead(GuiUtils.getScaleLength(PAD), mark), (getHeight() - mark) / 2, mark);
    }
    Color muted = CardThumbnails.blend(text, back, selected ? 0.25 : 0.38);
    Color accent = selected ? text : CardThumbnails.relatedColor();
    paintTransfer(g);
    int x = GuiUtils.getScaleLength(PAD + GUTTER);
    x += paintPicture(g, x);
    if (pane.isTwoLines()) {
      paintTwoLines(g, x, back, text, muted, accent);
    } else {
      paintOneLine(g, x, back, text, muted, accent);
    }
  }

  /** The picture of a series or the icon of an object; returns the width it takes. */
  private int paintPicture(Graphics2D g, int x) {
    int side = pane.pictureSize();
    if (side <= 0) {
      return 0;
    }
    int px = lead(x, side);
    int py = (getHeight() - side) / 2;
    if (row instanceof SeriesRow s) {
      CardThumbnails.draw(g, pane.images().get(s.item().series(), side), px, py, side, side);
    } else if (row instanceof ObjectRow o && o.item().icon() != null) {
      int size = Math.min(side, GuiUtils.getScaleLength(20));
      ResourceUtil.getIcon(o.item().icon(), size, size)
          .paintIcon(this, g, px + (side - size) / 2, py + (side - size) / 2);
    }
    return side + GuiUtils.getScaleLength(GAP);
  }

  private void paintTwoLines(
      Graphics2D g, int x, Color back, Color text, Color muted, Color accent) {
    Font font = FontItem.SMALL.getFont();
    Font mini = FontItem.MINI.getFont();
    int first = g.getFontMetrics(font).getHeight();
    int second = g.getFontMetrics(mini).getHeight();
    int top = (getHeight() - first - second) / 2;
    int right = textEnd();
    text(g, font, text, title(), x, right - x, top, first);

    int gap = GuiUtils.getScaleLength(GAP);
    int cx = x + badge(g, x, top + first, second, back, text) + gap;
    int free = right - cx;
    FontMetrics fm = g.getFontMetrics(mini);
    // The marks (images of interest, objects, download) count more than the time
    int marksWidth = marks().isEmpty() ? 0 : Math.min(fm.stringWidth(marks()) + gap, free / 2);
    String facts = fitting(facts(), fm, free - marksWidth);
    int used = text(g, mini, muted, facts, cx, free, top + first, second);
    if (marksWidth > 0) {
      int mx = used == 0 ? cx : cx + used + gap;
      text(g, mini, accent, marks(), mx, right - mx, top + first, second);
    }
  }

  private void paintOneLine(
      Graphics2D g, int x, Color back, Color text, Color muted, Color accent) {
    int w = getWidth();
    int h = getHeight();
    int gap = GuiUtils.getScaleLength(GAP);
    Font font = FontItem.SMALL.getFont();
    Font mini = FontItem.MINI.getFont();
    FontMetrics fm = g.getFontMetrics(mini);

    // The columns at the end, by importance, while the description keeps most of the width
    int right = textEnd();
    if (w >= GuiUtils.getScaleLength(340)) {
      int column = fm.stringWidth("00:00"); // NON-NLS
      trailing(g, mini, muted, time(), right, column, h);
      right -= column + gap;
    }
    if (w >= GuiUtils.getScaleLength(230)) {
      int column = fm.stringWidth(Messages.format("DicomExplorer.card_images", 999));
      trailing(g, mini, muted, images(), right, column + gap, h);
      right -= column + 2 * gap;
    }
    if (w >= GuiUtils.getScaleLength(280) && !marks().isEmpty()) {
      int column = Math.min(fm.stringWidth(marks()), w / 4);
      trailing(g, mini, accent, marks(), right, column, h);
      right -= column + gap;
    }

    int cx = x + Math.max(GuiUtils.getScaleLength(26), badge(g, x, 0, h, back, text)) + gap;
    if (w >= GuiUtils.getScaleLength(280)) {
      int column = GuiUtils.getScaleLength(NUMBER_WIDTH);
      trailing(g, mini, muted, number(), cx + column, column, h);
      cx += column + gap;
    }
    text(g, font, text, title(), cx, right - cx, 0, h);
  }

  // ----- drawing from the leading edge

  /** The abscissa of something of that width at {@code x} from the leading edge. */
  private int lead(int x, int width) {
    return ltr ? x : getWidth() - x - width;
  }

  /** Draws a text centered in the line, cut to the width; returns the width it takes. */
  private int text(
      Graphics2D g, Font font, Color color, String s, int x, int width, int y, int height) {
    FontMetrics fm = g.getFontMetrics(font);
    String shown = SeriesCard.fit(s, fm, width);
    if (shown.isEmpty()) {
      return 0;
    }
    int tw = fm.stringWidth(shown);
    g.setFont(font);
    g.setColor(color);
    g.drawString(shown, lead(x, tw), y + (height - fm.getHeight()) / 2 + fm.getAscent());
    return tw;
  }

  /** Draws a text that ends at {@code end} from the leading edge. */
  private void trailing(
      Graphics2D g, Font font, Color color, String s, int end, int width, int height) {
    FontMetrics fm = g.getFontMetrics(font);
    String shown = SeriesCard.fit(s, fm, width);
    text(g, font, color, shown, end - fm.stringWidth(shown), width, 0, height);
  }

  /** The modality or the kind of object in a neutral chip; returns its width. */
  private int badge(Graphics2D g, int x, int y, int height, Color back, Color text) {
    String tag = tag();
    if (tag.isEmpty()) {
      return 0;
    }
    Font font = FontItem.MINI_SEMIBOLD.getFont();
    FontMetrics fm = g.getFontMetrics(font);
    int inset = GuiUtils.getScaleLength(4);
    int tw = fm.stringWidth(tag) + 2 * inset;
    int th = fm.getHeight();
    int top = y + (height - th) / 2;
    g.setColor(CardThumbnails.blend(back, text, 0.22));
    g.fillRoundRect(lead(x, tw), top, tw, th, th / 2, th / 2);
    text(g, font, text, tag, x + inset, tw, top, th);
    return tw;
  }

  // ----- texts

  /** As many of the first parts as the width takes, joined; a part is never cut. */
  static String fitting(List<String> parts, FontMetrics fm, int width) {
    String result = "";
    for (String part : parts) {
      if (StringUtil.hasText(part)) {
        String longer = result.isEmpty() ? part : UiOrientation.join(" · ", List.of(result, part));
        if (fm.stringWidth(longer) > width) {
          break;
        }
        result = longer;
      }
    }
    return result;
  }

  private static String join(List<String> parts) {
    return UiOrientation.join(" · ", parts);
  }

  /** The download state, the number of series shown and the objects of a study. */
  private List<String> studyFacts(StudyRow st) {
    List<String> facts = new ArrayList<>();
    facts.add(ItemTexts.downloadLine(st.contents()));
    facts.add(Messages.format("DicomExplorer.card_series", st.visible().size()));
    facts.add(ItemTexts.objectCounts(explorer, st.contents()));
    return facts;
  }

  private static List<String> seriesFacts(SeriesItem item) {
    List<String> facts = new ArrayList<>();
    String number = numberBeside(item);
    if (!number.isEmpty()) {
      facts.add("#" + number);
    }
    facts.add(images(item));
    facts.add(ItemTexts.transferState(item));
    facts.add(ItemTexts.time(item.date()));
    return facts;
  }

  private List<String> facts() {
    return switch (row) {
      case SeriesRow s -> seriesFacts(s.item());
      case ObjectRow _ -> List.of(images(), time());
      default -> List.of();
    };
  }

  private String tag() {
    return switch (row) {
      case SeriesRow s -> StringUtil.getEmptyStringIfNull(s.item().modality());
      case ObjectRow o -> o.item().kind().getId().toUpperCase();
      default -> "";
    };
  }

  private String title() {
    return switch (row) {
      case SeriesRow s -> title(s.item());
      case ObjectRow o -> StringUtil.getEmptyStringIfNull(o.item().label());
      default -> "";
    };
  }

  /** The description of a series, else its number so that the line is never empty. */
  static String title(SeriesItem item) {
    String description = ItemTexts.describe(item.series());
    if (!description.isEmpty()) {
      return description;
    }
    String number = ItemTexts.number(item);
    return number.isEmpty() ? "" : "#" + number;
  }

  /** The number of a series, empty when it is already its title. */
  static String numberBeside(SeriesItem item) {
    return ItemTexts.formatted(item.series(), Tag.SeriesDescription).isEmpty()
        ? ""
        : ItemTexts.number(item);
  }

  private String number() {
    return row instanceof SeriesRow s ? numberBeside(s.item()) : "";
  }

  private String images() {
    return switch (row) {
      case SeriesRow s -> images(s.item());
      case ObjectRow o -> images(o.item().descriptor().referencedImages());
      default -> "";
    };
  }

  /** The images of a series, over the announced ones while they arrive. */
  private static String images(SeriesItem item) {
    String arriving =
        Transfer.of(item.series()) == null ? null : SeriesState.of(item.series()).countLabel();
    return arriving == null ? images(item.imageCount()) : arriving;
  }

  private static String images(int count) {
    return count > 0 ? Messages.format("DicomExplorer.card_images", count) : "";
  }

  private String time() {
    return switch (row) {
      case SeriesRow s -> ItemTexts.time(s.item().date());
      case ObjectRow o -> ItemTexts.time(o.item().date());
      default -> "";
    };
  }

  /** What draws attention to a series, or who made an object. */
  private String marks() {
    return switch (row) {
      case SeriesRow s -> String.join(" · ", ItemTexts.marks(explorer, s.item()));
      case ObjectRow o -> ItemTexts.objectMarks(explorer, o.item());
      default -> "";
    };
  }
}
