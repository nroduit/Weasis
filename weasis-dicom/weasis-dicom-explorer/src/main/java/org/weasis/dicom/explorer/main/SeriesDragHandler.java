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

import java.awt.Point;
import java.awt.datatransfer.Transferable;
import java.awt.dnd.DragSource;
import java.awt.dnd.DragSourceMotionListener;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import org.weasis.core.api.gui.util.DragGhost;
import org.weasis.core.api.media.data.SeriesThumbnail;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.ui.editor.image.SequenceHandler;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.explorer.DicomSeriesHandler;

/**
 * Drags a series of the list or of a card onto a view with the flavor the views accept, showing its
 * thumbnail under the pointer in every window of Weasis as the thumbnails do; imports the DICOM
 * files dropped on the component.
 */
final class SeriesDragHandler extends SequenceHandler {
  private final Supplier<DicomSeries> dragged;
  private final Function<DicomSeries, Icon> fallbackIcon;
  private final Runnable done;
  private final DragSourceMotionListener motion = e -> moveGhost(e.getLocation());
  private Point ghostOffset;

  /**
   * @param dragged the series under the press, null when nothing can be dragged
   * @param fallbackIcon the icon to drag when the series thumbnail is not built yet
   * @param done called when the drag ends
   */
  SeriesDragHandler(
      Supplier<DicomSeries> dragged, Function<DicomSeries, Icon> fallbackIcon, Runnable done) {
    super(false, true);
    this.dragged = Objects.requireNonNull(dragged);
    this.fallbackIcon = Objects.requireNonNull(fallbackIcon);
    this.done = Objects.requireNonNull(done);
  }

  @Override
  public int getSourceActions(JComponent c) {
    return COPY;
  }

  @Override
  public Transferable createTransferable(JComponent c) {
    return dragged.get();
  }

  @Override
  public void exportAsDrag(JComponent comp, InputEvent e, int action) {
    DicomSeries series = dragged.get();
    Icon icon = series == null ? null : ghostIcon(series);
    if (icon != null && e instanceof MouseEvent me) {
      ghostOffset = new Point(icon.getIconWidth() / 2, icon.getIconHeight() / 2);
      Point p = me.getPoint();
      SwingUtilities.convertPointToScreen(p, comp);
      DragGhost.start(icon, ghostOffset, p);
      DragSource.getDefaultDragSource().addDragSourceMotionListener(motion);
    }
    super.exportAsDrag(comp, e, action);
  }

  @Override
  protected void exportDone(JComponent source, Transferable data, int action) {
    DragSource.getDefaultDragSource().removeDragSourceMotionListener(motion);
    if (ghostOffset != null) {
      ghostOffset = null;
      DragGhost.stop();
    }
    done.run();
  }

  private void moveGhost(Point screen) {
    if (ghostOffset != null) {
      DragGhost.move(screen);
    }
  }

  private Icon ghostIcon(DicomSeries series) {
    if (series.getTagValue(TagW.Thumbnail) instanceof SeriesThumbnail thumbnail
        && thumbnail.getIcon() != null) {
      return thumbnail.getIcon();
    }
    return fallbackIcon.apply(series);
  }

  @Override
  protected boolean dropFiles(List<Path> files) {
    return DicomSeriesHandler.dropDicomFiles(files);
  }
}
