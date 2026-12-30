/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.Filter;
import org.weasis.core.api.gui.util.ShortcutManager;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewportPane;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.items.Interest;
import org.weasis.dicom.explorer.main.InterestOpener;
import org.weasis.dicom.viewer2d.mpr.MprView;

/**
 * The images of interest of the series of a view (key images, images a presentation state or a
 * segmentation points at, images with drawings), as the explorer counts them: the marks of the
 * scroll slider, the jump to the previous and to the next one, and the filter of the stack.
 */
final class InterestNavigator {

  private static final int[] NO_MARK = new int[0];

  // The marks of the last view asked for: the slider asks again at each image
  private record Marks( // NOSONAR a carrier, never compared
      DicomSeries series,
      Object filter,
      Comparator<DicomImageElement> sort,
      int size,
      Set<String> images,
      int[] positions) {}

  private static Marks last;

  private InterestNavigator() {}

  private static DicomSeries seriesOf(ViewCanvas<DicomImageElement> view) {
    return view != null && !(view instanceof MprView) && view.getSeries() instanceof DicomSeries s
        ? s
        : null;
  }

  @SuppressWarnings("unchecked")
  private static Filter<DicomImageElement> filterOf(ViewCanvas<DicomImageElement> view) {
    return (Filter<DicomImageElement>) view.getActionValue(ActionW.FILTERED_SERIES.cmd());
  }

  private static String uid(DicomImageElement image) {
    return TagD.getTagValue(image, Tag.SOPInstanceUID, String.class);
  }

  /** The images of interest of the series of the view; empty for a view of derived images. */
  static Set<String> images(ViewCanvas<DicomImageElement> view) {
    DicomSeries series = seriesOf(view);
    return series == null ? Set.of() : Interest.of(series).images();
  }

  /**
   * The positions of the images of interest on the scroll slider of the view, from 1; none when the
   * stack shows them only, or when every image is one.
   */
  static synchronized int[] marks(ViewCanvas<DicomImageElement> view) {
    DicomSeries series = seriesOf(view);
    if (series == null) {
      return NO_MARK;
    }
    Filter<DicomImageElement> filter = filterOf(view);
    if (filter instanceof InterestOpener.InterestFilter) {
      return NO_MARK;
    }
    Set<String> images = Interest.of(series).images();
    if (images.isEmpty()) {
      return NO_MARK;
    }
    Comparator<DicomImageElement> sort = view.getCurrentSortComparator();
    int size = series.size(filter);
    Marks cached = last;
    if (cached != null
        && cached.series == series
        && cached.filter == filter
        && cached.sort == sort
        && cached.size == size
        && cached.images.equals(images)) {
      return cached.positions;
    }
    int[] positions = positions(series.copyOfMedias(filter, sort), images);
    last = new Marks(series, filter, sort, size, images, positions);
    return positions;
  }

  static int[] positions(Iterable<DicomImageElement> stack, Set<String> images) {
    List<Integer> found = new ArrayList<>();
    int position = 0;
    String previous = null;
    for (DicomImageElement image : stack) {
      position++;
      String uid = uid(image);
      // one mark for an image of several frames would hide where its frames of interest are, but
      // the frames are not told apart by the sources: the first frame carries the mark
      if (images.contains(uid) && !uid.equals(previous)) {
        found.add(position);
      }
      previous = uid;
    }
    if (found.size() == position) {
      return NO_MARK;
    }
    return found.stream().mapToInt(Integer::intValue).toArray();
  }

  /**
   * Shows the next or the previous image of interest of the stack, going round at its ends.
   *
   * @return false when the series has none, or only the one shown
   */
  static boolean move(View2d view, boolean forward) {
    Set<String> images = images(view);
    if (images.isEmpty()) {
      return false;
    }
    List<DicomImageElement> stack =
        new ArrayList<>(
            view.getSeries().copyOfMedias(filterOf(view), view.getCurrentSortComparator()));
    DicomImageElement target = neighbor(stack, images, view.getImage(), forward);
    if (target == null) {
      return false;
    }
    view.showImage(target);
    return true;
  }

  static DicomImageElement neighbor(
      List<DicomImageElement> stack, Set<String> images, DicomImageElement current, boolean next) {
    int size = stack.size();
    if (size == 0) {
      return null;
    }
    int start = stack.indexOf(current);
    String currentUid = current == null ? null : uid(current);
    for (int i = 1; i <= size; i++) {
      int index = Math.floorMod(start < 0 ? (next ? i - 1 : -i) : start + (next ? i : -i), size);
      DicomImageElement candidate = stack.get(index);
      String uid = uid(candidate);
      // the other frames of the image shown are not another image of interest
      if (candidate != current && images.contains(uid) && !uid.equals(currentUid)) {
        return candidate;
      }
    }
    return null;
  }

  static boolean isFiltered(ViewCanvas<DicomImageElement> view) {
    return filterOf(view) instanceof InterestOpener.InterestFilter;
  }

  /** Keeps the images of interest only in the stack of the view, or gives the whole stack back. */
  static void setFiltered(View2d view, boolean filtered) {
    DicomSeries series = seriesOf(view);
    if (series == null || filtered == isFiltered(view)) {
      return;
    }
    if (filtered) {
      Set<String> images = Interest.of(series).images();
      Filter<DicomImageElement> filter = InterestOpener.filterOf(Interest.of(series));
      if (filter == null) {
        return;
      }
      List<DicomImageElement> all =
          new ArrayList<>(series.copyOfMedias(null, view.getCurrentSortComparator()));
      DicomImageElement current = view.getImage();
      DicomImageElement target =
          current != null && filter.passes(current)
              ? current
              : neighbor(all, images, current, true);
      // the filter of a key object and this one are not combined
      view.setActionsInView(ActionW.KO_FILTER.cmd(), false);
      view.getEventManager()
          .getAction(ActionW.KO_FILTER)
          .ifPresent(b -> b.setSelectedWithoutTriggerAction(false));
      view.setActionsInView(ActionW.FILTERED_SERIES.cmd(), filter);
      if (target != null && target != current) {
        view.setImage(target);
      }
    } else {
      view.setActionsInView(ActionW.FILTERED_SERIES.cmd(), null);
    }
    view.getEventManager().updateComponentsListener(view);
    view.repaint();
  }

  /** The menu of the images of interest of a view, null when its series has none. */
  static JMenu menu(View2d view) {
    int count = images(view).size();
    if (count == 0 && !isFiltered(view)) {
      return null;
    }
    JMenu menu = new JMenu(Messages.format("InterestNavigator.title", count));
    ShortcutManager shortcuts = ShortcutManager.getInstance();
    JMenuItem previous = new JMenuItem(Messages.getString("InterestNavigator.previous"));
    previous.setAccelerator(shortcuts.getKeyStroke(ShortcutManager.ID_DICOM_PREV_INTEREST));
    previous.addActionListener(_ -> move(view, false));
    menu.add(previous);
    JMenuItem next = new JMenuItem(Messages.getString("InterestNavigator.next"));
    next.setAccelerator(shortcuts.getKeyStroke(ShortcutManager.ID_DICOM_NEXT_INTEREST));
    next.addActionListener(_ -> move(view, true));
    menu.add(next);
    menu.addSeparator();
    JCheckBoxMenuItem only =
        new JCheckBoxMenuItem(Messages.getString("InterestNavigator.only"), isFiltered(view));
    // the tiles of a viewport share their filter, which is the one of the key objects
    only.setEnabled(!ViewportPane.isTile(view));
    only.addActionListener(_ -> setFiltered(view, only.isSelected()));
    menu.add(only);
    return menu;
  }
}
