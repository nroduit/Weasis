/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.compare;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.dcm4che3.data.ElementDictionary;
import org.dcm4che3.util.TagUtils;
import org.weasis.core.util.StringUtil;

/**
 * The place of an element in a dataset, from the root to the element itself.
 *
 * @param steps the sequences crossed, then the element; never empty
 */
public record AttributePath(List<Step> steps) {

  /**
   * One element of a path.
   *
   * @param tag the tag; of a private element without its block number, which a file may change
   * @param creator the private creator, null for a standard element
   * @param item the item entered when the element is a sequence that is crossed, else null
   */
  public record Step(int tag, String creator, String item) implements Comparable<Step> {

    /** The element of that tag in a dataset. */
    public static Step of(int tag, String creator) {
      return new Step(creator == null ? tag : tag & 0xFFFF00FF, creator, null);
    }

    Step inItem(String key) {
      return new Step(tag, creator, key);
    }

    /** The order of the tags in a file. */
    @Override
    public int compareTo(Step other) {
      int order = Integer.compareUnsigned(tag, other.tag);
      if (order == 0) {
        order =
            StringUtil.getEmptyStringIfNull(creator)
                .compareTo(StringUtil.getEmptyStringIfNull(other.creator));
      }
      return order != 0
          ? order
          : StringUtil.getEmptyStringIfNull(item)
              .compareTo(StringUtil.getEmptyStringIfNull(other.item));
    }

    private static final String UNKNOWN_PRIVATE = "PrivateCreatorID"; // NON-NLS

    /** The DICOM keyword, empty when the dictionaries do not know the element. */
    public String keyword() {
      String keyword = StringUtil.getEmptyStringIfNull(ElementDictionary.keywordOf(tag, creator));
      // the name dcm4che gives to every element of a creator it has no dictionary for
      return UNKNOWN_PRIVATE.equals(keyword) ? "" : keyword;
    }

    /** {@code (0018,0050)}, or {@code (0019,xx0A)} for a private element. */
    public String tagText() {
      String text = TagUtils.toString(tag);
      return creator == null ? text : text.substring(0, 6) + "xx" + text.substring(8);
    }
  }

  public AttributePath {
    steps = List.copyOf(steps);
    if (steps.isEmpty()) {
      throw new IllegalArgumentException("An attribute path needs an element");
    }
  }

  static AttributePath child(List<Step> parents, Step leaf) {
    List<Step> steps = new ArrayList<>(parents);
    steps.add(Objects.requireNonNull(leaf));
    return new AttributePath(steps);
  }

  /** The element the path leads to. */
  public Step leaf() {
    return steps.getLast();
  }

  /** The element of the main dataset the path starts from. */
  public Step root() {
    return steps.getFirst();
  }

  /** The number of sequences crossed. */
  public int depth() {
    return steps.size() - 1;
  }

  /** Whether the element, or a sequence that holds it, is private. */
  public boolean isPrivate() {
    return steps.stream().anyMatch(s -> s.creator() != null || TagUtils.isPrivateTag(s.tag()));
  }

  /** {@code (0018,9346)[1]/(0008,0100)}: the items are named by their code or their rank. */
  @Override
  public String toString() {
    StringBuilder text = new StringBuilder();
    for (Step step : steps) {
      if (!text.isEmpty()) {
        text.append('/');
      }
      text.append(step.tagText());
      if (step.item() != null) {
        text.append('[').append(step.item()).append(']');
      }
    }
    return text.toString();
  }
}
