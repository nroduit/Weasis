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

import com.formdev.flatlaf.FlatClientProperties;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import javax.swing.TransferHandler;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.util.FontItem;
import org.weasis.core.ui.editor.image.DefaultView2d;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.launcher.UiOrientation;

/**
 * The preview mode: the selected series in a large picture whose images are browsed by moving the
 * pointer across it (nothing is opened, nothing is downloaded), above the series cards. The picture
 * keeps the image where the pointer left it, and opening the series shows that image. In a wide
 * panel the facts of the series sit beside the picture, else a line under it.
 */
final class PreviewPane extends JPanel implements ExplorerBody, Scrollable {

  /** Width (logical pixels) from which the facts sit beside the picture. */
  static final int WIDE = 520;

  private static final int PAD = 6;

  private final DicomExplorer explorer;
  private final SeriesCardsPane cards;
  private final JScrollPane cardsScroll;
  private final Stage stage = new Stage();
  private final SeriesFollower follower = new SeriesFollower(_ -> stage.repaint());
  private final SeriesSelectionModel.SelectionChangeListener selectionListener =
      _ -> followSelection();

  private DicomSeries shown;
  private int index;
  private BufferedImage lastFrame;
  private int lastRevision;

  PreviewPane(DicomExplorer explorer) {
    super(new BorderLayout());
    this.explorer = Objects.requireNonNull(explorer);
    this.cards = new SeriesCardsPane(explorer);
    setOpaque(false);
    cardsScroll = new JScrollPane(cards);
    cardsScroll.setBorder(
        BorderFactory.createMatteBorder(
            1, 0, 0, 0, CardThumbnails.color("Separator.foreground", Color.GRAY)));
    cardsScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
    cardsScroll.getVerticalScrollBar().setUnitIncrement(16);
    add(stage, BorderLayout.NORTH);
    add(cardsScroll, BorderLayout.CENTER);
    explorer.getSelectionList().addSelectionChangeListener(selectionListener);
    addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentResized(ComponentEvent e) {
            stage.revalidate();
          }
        });
  }

  @Override
  public JComponent component() {
    return this;
  }

  @Override
  public void refresh() {
    cards.refresh();
    followSelection();
    revalidate();
    repaint();
  }

  /** Previews the lead of the selection, else a selected series, else the first one shown. */
  private void followSelection() {
    List<DicomSeries> list = cards.shownSeries();
    SeriesSelectionModel selection = explorer.getSelectionList();
    DicomSeries next = selection.getLeadSelection();
    if (next == null || !list.contains(next)) {
      next = selection.stream().filter(list::contains).findFirst().orElse(null);
    }
    if (next == null && !list.isEmpty()) {
      next = list.getFirst();
    }
    if (next != shown) {
      shown = next;
      lastFrame = null;
      int count = shown == null ? 0 : stage.frames.count(shown);
      index = count / 2;
      stage.frames.retain(shown == null ? List.of() : List.of(shown));
      stage.revalidate();
    }
    follower.follow(shown == null ? List.of() : List.of(shown));
    stage.repaint();
  }

  @Override
  public void reveal(DicomSeries series) {
    cards.reveal(series);
  }

  @Override
  public List<DicomSeries> shownSeries() {
    return cards.shownSeries();
  }

  @Override
  public void scrollTo(DicomSeries series) {
    cards.scrollTo(series);
  }

  @Override
  public void applyDensity(ListDensity density) {
    cards.applyDensity(density);
  }

  @Override
  public void dispose() {
    explorer.getSelectionList().removeSelectionChangeListener(selectionListener);
    follower.dispose();
    stage.dispose();
    cards.dispose();
  }

  /** The series item of the previewed series, read again for fresh counts and flags. */
  private SeriesItem shownItem() {
    if (shown == null) {
      return null;
    }
    MediaSeriesGroup study = explorer.getDataExplorerModel().getParent(shown, DicomModel.study);
    return study == null ? null : SeriesItem.of(shown, study);
  }

  /** Opens the series in its default viewer, then shows the image of the preview. */
  static void openAt(DicomSeries series, DicomImageElement media, DicomModel model) {
    ThumbnailMouseAndKeyAdapter.openSeriesInDefaultPlugin(series, model);
    if (media == null) {
      return;
    }
    for (ViewerPlugin<?> plugin : GuiUtils.getUICore().getViewerPlugins()) {
      if (plugin instanceof ImageViewerPlugin<?> viewer) {
        viewer
            .whenReady()
            .thenRun(() -> GuiExecutor.execute(() -> showImage(viewer, series, media)));
      }
    }
  }

  @SuppressWarnings("unchecked")
  private static void showImage(
      ImageViewerPlugin<?> viewer, DicomSeries series, DicomImageElement media) {
    for (ViewCanvas<?> canvas : viewer.getImagePanels()) {
      if (canvas.getSeries() == series
          && canvas instanceof DefaultView2d<?> view
          && view.getImage() != media) {
        DefaultView2d<DicomImageElement> view2d = (DefaultView2d<DicomImageElement>) view;
        int i = series.getImageIndex(media, null, view2d.getCurrentSortComparator());
        if (i < 0) {
          continue;
        }
        if (view2d.getEventManager().getSelectedViewPane() == view2d) {
          // The slider of the selected view moves the view and keeps its own value right
          view2d
              .getEventManager()
              .getAction(ActionW.SCROLL_SERIES)
              .ifPresent(s -> s.setSliderValue(i + 1));
        } else {
          view2d.setImage(media);
        }
        return;
      }
    }
  }

  // --- Scrollable: the pane fills the viewport, the cards scroll on their own under the picture

  @Override
  public Dimension getPreferredScrollableViewportSize() {
    return getPreferredSize();
  }

  @Override
  public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
    return GuiUtils.getScaleLength(24);
  }

  @Override
  public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
    return orientation == SwingConstants.VERTICAL ? visibleRect.height : visibleRect.width;
  }

  @Override
  public boolean getScrollableTracksViewportWidth() {
    return true;
  }

  @Override
  public boolean getScrollableTracksViewportHeight() {
    return true;
  }

  /** The picture with its facts and the open button. */
  private final class Stage extends JPanel {
    private final SeriesFrames frames = new SeriesFrames(this::repaint);
    private final CardThumbnails images = new CardThumbnails(this::repaint);
    private final JButton open = new JButton(Messages.common("open"));
    private Point pressPoint;

    Stage() {
      super(null);
      setOpaque(false);
      open.setFont(FontItem.SMALL.getFont());
      open.putClientProperty(
          FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_BORDERLESS);
      open.setToolTipText(Messages.getString("DicomExplorer.preview_open"));
      open.addActionListener(_ -> openShown());
      add(open);
      // Texts are read when shown: built under a command, they would keep the command's mask
      ToolTipManager.sharedInstance().registerComponent(this);
      MouseAdapter mouse =
          new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
              scrubAt(e.getPoint());
            }

            @Override
            public void mousePressed(MouseEvent e) {
              pressPoint =
                  SwingUtilities.isLeftMouseButton(e)
                          && picture().contains(e.getPoint())
                          && !pressTransfer(e.getPoint())
                      ? e.getPoint()
                      : null;
            }

            @Override
            public void mouseReleased(MouseEvent e) {
              pressPoint = null;
            }

            @Override
            public void mouseDragged(MouseEvent e) {
              if (pressPoint != null
                  && shown != null
                  && pressPoint.distance(e.getPoint()) > GuiUtils.getScaleLength(5)) {
                pressPoint = null;
                getTransferHandler().exportAsDrag(Stage.this, e, TransferHandler.COPY);
              }
            }

            @Override
            public void mouseClicked(MouseEvent e) {
              if (SwingUtilities.isLeftMouseButton(e)
                  && e.getClickCount() == 2
                  && !isOnTransfer(e.getPoint())
                  && picture().contains(e.getPoint())) {
                openShown();
              }
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
              if (shown != null && picture().contains(e.getPoint())) {
                setIndex(index + e.getWheelRotation());
              }
            }
          };
      addMouseListener(mouse);
      addMouseMotionListener(mouse);
      addMouseWheelListener(mouse);
      setTransferHandler(
          new SeriesDragHandler(
              () -> shown,
              s -> {
                BufferedImage image = images.get(s, GuiUtils.getScaleLength(64));
                return image == null ? null : (Icon) new ImageIcon(image);
              },
              () -> pressPoint = null));
    }

    void dispose() {
      frames.dispose();
      images.dispose();
    }

    private void openShown() {
      if (shown != null) {
        List<DicomImageElement> medias = frames.medias(shown);
        DicomImageElement media = index < medias.size() ? medias.get(index) : null;
        openAt(shown, media, explorer.getDataExplorerModel());
      }
    }

    private void scrubAt(Point p) {
      Rectangle r = picture();
      if (shown != null && r.contains(p)) {
        int count = frames.count(shown);
        setIndex(SeriesFrames.indexAt((p.x - r.x) / (double) r.width, count));
      }
    }

    private void setIndex(int i) {
      int count = shown == null ? 0 : frames.count(shown);
      int next = count == 0 ? 0 : Math.clamp(i, 0, count - 1);
      if (next != index) {
        index = next;
        repaint();
      }
    }

    private boolean isWide() {
      return getWidth() >= GuiUtils.getScaleLength(WIDE);
    }

    private int lineHeight() {
      return getFontMetrics(FontItem.SMALL_SEMIBOLD.getFont()).getHeight();
    }

    private int miniHeight() {
      return getFontMetrics(FontItem.MINI.getFont()).getHeight();
    }

    /** The line under the picture, kept free when there is a single image. */
    private int hintHeight() {
      return miniHeight() + GuiUtils.getScaleLength(2);
    }

    /** The height of the picture: 3/4 of its width, at most half of the pane. */
    private int pictureHeight(int width) {
      int max = GuiUtils.getScaleLength(360);
      int paneHeight = PreviewPane.this.getHeight();
      if (paneHeight > 0) {
        max = Math.min(max, paneHeight / 2);
      }
      return Math.clamp(
          width * 3L / 4, GuiUtils.getScaleLength(90), Math.max(max, GuiUtils.getScaleLength(90)));
    }

    private Rectangle picture() {
      int pad = GuiUtils.getScaleLength(PAD);
      int w = getWidth() - 2 * pad;
      if (isWide()) {
        int ph = pictureHeight((int) (w * 0.6));
        int pw = Math.min(ph * 4 / 3, (int) (w * 0.6));
        return new Rectangle(pad, pad, pw, ph);
      }
      return new Rectangle(pad, pad, w, pictureHeight(w));
    }

    @Override
    public Dimension getPreferredSize() {
      int pad = GuiUtils.getScaleLength(PAD);
      int width = PreviewPane.this.getWidth();
      if (shown == null || width <= 0) {
        return new Dimension(width, 0);
      }
      Rectangle r = picture();
      int h;
      if (isWide()) {
        int facts = lineHeight() + 4 * miniHeight() + open.getPreferredSize().height + 2 * pad;
        h = Math.max(r.height + hintHeight(), facts);
      } else {
        h =
            r.height
                + hintHeight()
                + pad
                + Math.max(lineHeight() + miniHeight(), open.getPreferredSize().height);
      }
      return new Dimension(width, h + 2 * pad);
    }

    @Override
    public void doLayout() {
      int pad = GuiUtils.getScaleLength(PAD);
      Dimension b = open.getPreferredSize();
      Rectangle r = picture();
      open.setVisible(shown != null);
      if (isWide()) {
        int x = r.x + r.width + 2 * pad;
        int y = r.y + lineHeight() + 4 * miniHeight() + 2 * pad;
        open.setBounds(x, y, b.width, b.height);
      } else {
        int y = r.y + r.height + hintHeight() + pad;
        open.setBounds(getWidth() - pad - b.width, y, b.width, b.height);
      }
    }

    /** The picture only browses the images: how is told by the line under it. */
    @Override
    public String getToolTipText(MouseEvent event) {
      return shown != null && isOnTransfer(event.getPoint())
          ? TransferButton.tooltip(Transfer.of(shown))
          : null;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
      if (shown == null) {
        return;
      }
      Graphics2D g = (Graphics2D) graphics.create();
      try {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(
            RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        paintStage(g);
      } finally {
        g.dispose();
      }
    }

    private Rectangle transferButton() {
      return TransferButton.inPicture(picture(), GuiUtils.getScaleLength(6));
    }

    private boolean isOnTransfer(Point p) {
      return Transfer.of(shown) != null && transferButton().contains(p);
    }

    private boolean pressTransfer(Point p) {
      if (!isOnTransfer(p)) {
        return false;
      }
      Transfer.toggle(shown);
      repaint();
      return true;
    }

    private void paintStage(Graphics2D g) {
      int pad = GuiUtils.getScaleLength(PAD);
      Rectangle r = picture();
      int count = frames.count(shown);
      int size = (int) Math.ceil(Math.max(r.width, r.height) * g.getTransform().getScaleX());
      BufferedImage frame = frames.get(shown, index, size);
      int revision = SeriesFrames.revisionOf(shown);
      if (frame != null) {
        lastFrame = frame;
        lastRevision = revision;
      } else if (revision != lastRevision) {
        lastFrame = null; // its regions to hide may have changed
      }
      BufferedImage image = lastFrame != null ? lastFrame : images.get(shown, size);
      CardThumbnails.draw(g, image, r.x, r.y, r.width, r.height);
      SeriesCard.drawScrubPosition(g, index, count, r);
      Transfer transfer = Transfer.of(shown);
      if (transfer != null) {
        TransferButton.paint(g, transferButton(), transfer, false);
      }

      Color fg = CardThumbnails.color("Label.foreground", Color.LIGHT_GRAY);
      Color back = CardThumbnails.color("Panel.background", Color.DARK_GRAY);
      Color muted = CardThumbnails.blend(fg, back, 0.38);
      SeriesItem item = shownItem();
      String title = title(item);
      String facts = facts(item, count);
      String position =
          count > 1 ? Messages.format("DicomExplorer.preview_image", index + 1, count) : "";
      String flags = item == null ? "" : String.join(" · ", ItemTexts.flags(explorer, item));
      String study = item == null ? "" : ItemTexts.studyTitle(item.study());
      Font titleFont = FontItem.SMALL_SEMIBOLD.getFont();
      Font mini = FontItem.MINI.getFont();
      FontMetrics tfm = g.getFontMetrics(titleFont);
      FontMetrics mfm = g.getFontMetrics(mini);
      if (count > 1) {
        String hint = Messages.getString("DicomExplorer.preview_browse");
        g.setFont(mini);
        g.setColor(muted);
        int y = r.y + r.height + GuiUtils.getScaleLength(2);
        g.drawString(SeriesCard.fit(hint, mfm, r.width), r.x, y + mfm.getAscent());
      }
      if (isWide()) {
        int x = r.x + r.width + 2 * pad;
        int w = getWidth() - x - pad;
        int y = r.y;
        g.setFont(titleFont);
        g.setColor(fg);
        g.drawString(SeriesCard.fit(title, tfm, w), x, y + tfm.getAscent());
        y += tfm.getHeight();
        g.setFont(mini);
        for (String line : List.of(facts, position, study)) {
          g.setColor(muted);
          g.drawString(SeriesCard.fit(line, mfm, w), x, y + mfm.getAscent());
          y += mfm.getHeight();
        }
        g.setColor(CardThumbnails.relatedColor());
        g.drawString(SeriesCard.fit(flags, mfm, w), x, y + mfm.getAscent());
      } else {
        int x = r.x;
        int y = r.y + r.height + hintHeight() + pad;
        int w = open.getX() - x - pad;
        String line1 = position.isEmpty() ? title : title + " · " + (index + 1) + " / " + count;
        g.setFont(titleFont);
        g.setColor(fg);
        g.drawString(SeriesCard.fit(line1, tfm, w), x, y + tfm.getAscent());
        y += tfm.getHeight();
        g.setFont(mini);
        List<String> parts = new ArrayList<>();
        if (!facts.isEmpty()) {
          parts.add(facts);
        }
        if (!flags.isEmpty()) {
          parts.add(flags);
        }
        g.setColor(muted);
        g.drawString(
            SeriesCard.fit(UiOrientation.join(" · ", parts), mfm, w), x, y + mfm.getAscent());
      }
    }

    private String title(SeriesItem item) {
      String number = item == null ? "" : ItemTexts.number(item);
      String description = ItemTexts.describe(shown);
      String prefix = number.isEmpty() ? "" : "#" + number + " ";
      String title = prefix + description;
      return StringUtil.hasText(title) ? title.trim() : "";
    }

    private String facts(SeriesItem item, int count) {
      List<String> parts = new ArrayList<>();
      if (item != null && StringUtil.hasText(item.modality())) {
        parts.add(item.modality());
      }
      int images = item == null ? count : Math.max(item.imageCount(), count);
      if (images > 0) {
        parts.add(Messages.format("DicomExplorer.card_images", images));
      }
      String time = item == null ? "" : ItemTexts.time(item.date());
      if (!time.isEmpty()) {
        parts.add(time);
      }
      return UiOrientation.join(" · ", parts);
    }
  }
}
