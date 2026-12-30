/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.media.data.TagW.TagType;
import org.weasis.core.ui.model.imp.XmlGraphicModel;

/**
 * The graphics of an object whose frames are shown one after the other by one image element, as a
 * video is: one model per frame, so that a drawing belongs to the frame it was made on and shows
 * when that frame is displayed.
 *
 * <p>The model of the frame shown is the one the element holds in {@link TagW#PresentationModel},
 * as for any image; the models of the other frames that carry drawings wait here. A frame without
 * drawings keeps no model: the empty model shown goes on to the next frame, so that a video that
 * plays does not make a model per frame. Each model references its frame, and its export as a
 * presentation state or a report names it.
 *
 * <p>Event dispatch thread only.
 */
public final class FrameGraphics {

  /** On an element shown frame by frame: its {@link FrameGraphics}. */
  public static final TagW TAG = new TagW("FrameGraphics", TagType.OBJECT);

  private final Map<Integer, GraphicModel> byFrame = new TreeMap<>();
  private int shownFrame;
  private int shownCount;

  /** The graphics by frame of the element, made at the first call. */
  public FrameGraphics() {
    // A model is made for a frame when it is first asked for
  }

  public static FrameGraphics of(MediaElement media) {
    if (media.getTagValue(TAG) instanceof FrameGraphics known) {
      return known;
    }
    FrameGraphics created = new FrameGraphics();
    media.setTag(TAG, created);
    return created;
  }

  /**
   * Every model of the element that carries drawings to keep: the one of each frame for an element
   * shown frame by frame, in the order of the frames, else the one of the image.
   */
  public static List<GraphicModel> modelsOf(MediaElement media) {
    GraphicModel shown =
        media.getTagValue(TagW.PresentationModel) instanceof GraphicModel model ? model : null;
    if (media.getTagValue(TAG) instanceof FrameGraphics frames) {
      return frames.models(shown);
    }
    return shown != null && shown.hasSerializableGraphics() ? List.of(shown) : List.of();
  }

  /**
   * The frame a model references, from 1 as DICOM counts frames; 0 when it references the whole
   * object.
   */
  public static int frameOf(GraphicModel model) {
    if (model != null && model.getReferencedSeries() != null) {
      for (ReferencedSeries series : model.getReferencedSeries()) {
        for (ReferencedImage image : series.getImages()) {
          List<Integer> frames = image.getFrames();
          if (frames != null && !frames.isEmpty()) {
            return frames.getFirst() + 1;
          }
        }
      }
    }
    return 0;
  }

  /** The frame whose model is shown, from 1; 0 before the first frame is told. */
  public int shownFrame() {
    return shownFrame;
  }

  /** The frames that carry drawings, in increasing order. */
  public int[] frames(GraphicModel shown) {
    park(shown);
    return byFrame.keySet().stream().mapToInt(Integer::intValue).toArray();
  }

  /** Whether drawings were added to, or removed from, the frame shown since it is shown. */
  public boolean changedSinceShown(GraphicModel shown) {
    return count(shown) != shownCount;
  }

  /**
   * The model to show for a frame: the one that waits for it, else an empty one. The model of the
   * frame left is kept when it carries drawings.
   *
   * @param frame the frame displayed, from 1; 0 when its number is not known: the model shown then
   *     stays, as for an object without frames
   * @param shown the model the element shows now, may be null
   */
  public GraphicModel show(int frame, ImageElement image, GraphicModel shown) {
    if (frame <= 0) {
      return shown;
    }
    if (frame == shownFrame && shown != null) {
      // The frame is told again: what was drawn on it meanwhile is seen
      shownCount = count(shown);
      return shown;
    }
    park(shown);
    GraphicModel next = byFrame.get(frame);
    if (next == null) {
      if (shown != null && shownFrame != 0 && count(shown) == 0 && shown.getModels().isEmpty()) {
        // Nothing was drawn on the frame left: its model goes on with the video
        next = shown;
        next.setReferencedSeries(new XmlGraphicModel(image, frame).getReferencedSeries());
      } else if (shown != null && shownFrame == 0) {
        // What was drawn before the first frame was told belongs to that frame
        next = shown;
        next.setReferencedSeries(new XmlGraphicModel(image, frame).getReferencedSeries());
      } else {
        next = new XmlGraphicModel(image, frame);
      }
    }
    shownFrame = frame;
    shownCount = count(next);
    return next;
  }

  private List<GraphicModel> models(GraphicModel shown) {
    park(shown);
    List<GraphicModel> list = new ArrayList<>(byFrame.values());
    if (shownFrame == 0 && shown != null && shown.hasSerializableGraphics()) {
      list.add(shown);
    }
    return list;
  }

  /** Keeps the model shown under its frame when it carries drawings, forgets it otherwise. */
  private void park(GraphicModel shown) {
    if (shownFrame > 0) {
      if (count(shown) > 0) {
        byFrame.put(shownFrame, shown);
      } else {
        byFrame.remove(shownFrame);
      }
    }
  }

  private static int count(GraphicModel model) {
    return model != null && model.hasSerializableGraphics() ? model.getModels().size() : 0;
  }
}
