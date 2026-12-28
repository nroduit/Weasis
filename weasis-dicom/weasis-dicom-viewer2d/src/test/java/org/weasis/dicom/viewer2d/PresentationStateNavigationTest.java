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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.dcm4che3.data.Tag;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.TagD;

/**
 * The states applied by modality, and the images of interest of a stack: their marks on the scroll
 * slider and the jump from one to the next.
 */
@DisplayNameGeneration(ReplaceUnderscores.class)
class PresentationStateNavigationTest {

  private static DicomImageElement image(String uid) {
    DicomImageElement image = mock(DicomImageElement.class);
    when(image.getTagValue(TagD.get(Tag.SOPInstanceUID))).thenReturn(uid);
    return image;
  }

  private static List<DicomImageElement> stack(String... uids) {
    List<DicomImageElement> stack = new ArrayList<>();
    for (String uid : uids) {
      stack.add(image(uid));
    }
    return stack;
  }

  @Test
  void the_latest_state_is_applied_for_the_modalities_of_the_setting() {
    assertAll(
        () -> assertTrue(PRManager.appliesByModality("XC", "XC")),
        () -> assertTrue(PRManager.appliesByModality("xc, GM ;OP", "OP")),
        () -> assertTrue(PRManager.appliesByModality("XC\\DX", "dx")),
        () -> assertFalse(PRManager.appliesByModality("XC", "CT")),
        () -> assertFalse(PRManager.appliesByModality("", "XC")),
        () -> assertFalse(PRManager.appliesByModality(null, "XC")),
        () -> assertFalse(PRManager.appliesByModality("XC", null)));
  }

  @Test
  void the_marks_are_the_positions_of_the_images_of_interest_from_1() {
    List<DicomImageElement> stack = stack("1", "2", "3", "4", "5");
    assertAll(
        () ->
            assertArrayEquals(
                new int[] {2, 5}, InterestNavigator.positions(stack, Set.of("2", "5"))),
        () -> assertArrayEquals(new int[0], InterestNavigator.positions(stack, Set.of("9"))),
        () ->
            assertArrayEquals(
                new int[0],
                InterestNavigator.positions(stack, Set.of("1", "2", "3", "4", "5")),
                "every image is of interest: nothing to tell apart"));
  }

  @Test
  void the_frames_of_an_image_of_interest_give_one_mark() {
    List<DicomImageElement> stack = stack("1", "2", "2", "2", "3");
    assertArrayEquals(new int[] {2}, InterestNavigator.positions(stack, Set.of("2")));
  }

  @Test
  void next_and_previous_go_round_the_stack() {
    List<DicomImageElement> stack = stack("1", "2", "3", "4", "5");
    Set<String> interest = Set.of("2", "5");
    assertAll(
        () ->
            assertSame(
                stack.get(4), InterestNavigator.neighbor(stack, interest, stack.get(1), true)),
        () ->
            assertSame(
                stack.get(1), InterestNavigator.neighbor(stack, interest, stack.get(4), true)),
        () ->
            assertSame(
                stack.get(1), InterestNavigator.neighbor(stack, interest, stack.get(2), false)),
        () ->
            assertSame(
                stack.get(4), InterestNavigator.neighbor(stack, interest, stack.get(0), false)),
        () -> assertSame(stack.get(1), InterestNavigator.neighbor(stack, interest, null, true)),
        () -> assertSame(stack.get(4), InterestNavigator.neighbor(stack, interest, null, false)));
  }

  @Test
  void the_only_image_of_interest_has_no_neighbor() {
    List<DicomImageElement> stack = stack("1", "2", "2", "3");
    assertAll(
        () -> assertNull(InterestNavigator.neighbor(stack, Set.of("2"), stack.get(1), true)),
        () -> assertNull(InterestNavigator.neighbor(stack, Set.of("2"), stack.get(2), false)),
        () -> assertNull(InterestNavigator.neighbor(List.of(), Set.of("2"), null, true)));
  }
}
