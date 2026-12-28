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
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.util.TagUtils;
import org.weasis.dicom.codec.compare.AttributePath.Step;

/**
 * The elements of a dataset by their place, each with the dataset that owns it. For a multi-frame
 * object the attributes of its functional groups stand beside those of the root, as in the
 * single-frame object of the same image, so that both kinds can be compared.
 */
final class ElementMap {

  /** The pixels are compared by other means; their description (Rows, Bits Stored) is kept. */
  private static final Set<Integer> PIXELS =
      Set.of(Tag.PixelData, Tag.FloatPixelData, Tag.DoubleFloatPixelData);

  /** An element and the dataset it is read from: its character set and its byte order are there. */
  record Located(Attributes owner, int tag, String creator) {

    Sequence sequence() {
      return owner.getSequence(creator, tag);
    }

    ElementValue value() {
      return ElementValue.read(owner, tag, creator);
    }
  }

  private ElementMap() {}

  /** The elements of an object, seen from its frame. */
  static SortedMap<Step, Located> of(ObjectHeader header) {
    SortedMap<Step, Located> map = new TreeMap<>();
    Attributes dataset = header.dataset();
    if (header.meta() != null) {
      map.putAll(of(header.meta()));
    }
    map.putAll(of(dataset));
    Attributes shared = dataset.getNestedDataset(Tag.SharedFunctionalGroupsSequence);
    Sequence perFrame = dataset.getSequence(Tag.PerFrameFunctionalGroupsSequence);
    if (shared != null) {
      map.remove(Step.of(Tag.SharedFunctionalGroupsSequence, null));
      lift(shared, map);
    }
    if (perFrame != null && header.frame() < perFrame.size()) {
      map.remove(Step.of(Tag.PerFrameFunctionalGroupsSequence, null));
      lift(perFrame.get(header.frame()), map);
    }
    return map;
  }

  /** The elements of one dataset or of one item. */
  static SortedMap<Step, Located> of(Attributes dataset) {
    SortedMap<Step, Located> map = new TreeMap<>();
    for (int tag : dataset.tags()) {
      // the block a private creator reserves is not a content: the creator is in the path
      if (TagUtils.isGroupLength(tag) || TagUtils.isPrivateCreator(tag) || PIXELS.contains(tag)) {
        continue;
      }
      String creator = TagUtils.isPrivateTag(tag) ? dataset.privateCreatorOf(tag) : null;
      map.put(Step.of(tag, creator), new Located(dataset, tag, creator));
    }
    return map;
  }

  /** Puts the attributes of each functional group at the root; a group that clashes stays whole. */
  private static void lift(Attributes groups, SortedMap<Step, Located> root) {
    for (var group : of(groups).entrySet()) {
      Sequence items = group.getValue().sequence();
      SortedMap<Step, Located> content =
          items != null && items.size() == 1 ? of(items.getFirst()) : null;
      if (content == null || content.keySet().stream().anyMatch(root::containsKey)) {
        root.put(group.getKey(), group.getValue());
      } else {
        root.putAll(content);
      }
    }
  }

  /** What names an item among the others of its sequence, null when nothing does. */
  static String codeOf(Attributes item) {
    for (int tag : new int[] {Tag.CodeValue, Tag.LongCodeValue, Tag.URNCodeValue}) {
      String code = item.getString(tag);
      if (code != null) {
        return item.getString(Tag.CodingSchemeDesignator, "") + ":" + code;
      }
    }
    return null;
  }

  /**
   * The names of the items of a sequence that is read alone: their codes when each one has its own,
   * else their ranks. A reference to another object is no name here, it changes with every image.
   */
  static List<String> itemNames(Sequence items) {
    List<String> names = new ArrayList<>(items.size());
    if (items.size() > 1) {
      for (Attributes item : items) {
        String code = codeOf(item);
        if (code == null || names.contains(code)) {
          names.clear();
          break;
        }
        names.add(code);
      }
    }
    if (names.isEmpty()) {
      for (int i = 1; i <= items.size(); i++) {
        names.add(String.valueOf(i));
      }
    }
    return names;
  }
}
