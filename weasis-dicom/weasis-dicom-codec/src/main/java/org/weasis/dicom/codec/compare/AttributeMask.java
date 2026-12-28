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

import java.util.List;
import java.util.Optional;
import org.weasis.core.api.media.data.AnonymizationAction;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.compare.AttributePath.Step;
import org.weasis.dicom.codec.utils.DicomMediaUtils;

/**
 * Applies the identity mask in force to the result of a comparison: the stored values are compared,
 * the masked ones are shown.
 */
public final class AttributeMask {

  private AttributeMask() {}

  /** Whether the mask takes the attribute, or a sequence that holds it, out of the display. */
  public static boolean isHidden(AttributePath path) {
    IdentityMask mask = IdentityMask.active().orElse(null);
    return mask != null
        && path.steps().stream()
            .map(step -> action(mask, step))
            .anyMatch(a -> a == AnonymizationAction.REMOVE || a == AnonymizationAction.CLEAR);
  }

  /** Whether the value is shown as it is stored. */
  public static boolean isKept(AttributePath path) {
    IdentityMask mask = IdentityMask.active().orElse(null);
    return mask == null
        || path.steps().stream().allMatch(step -> action(mask, step) == AnonymizationAction.KEEP);
  }

  private static AnonymizationAction action(IdentityMask mask, Step step) {
    TagW tag = DicomMediaUtils.maskingTag(step.tag(), step.creator());
    return tag == null ? AnonymizationAction.KEEP : mask.actionFor(tag);
  }

  /** The text of a value under the mask, empty when the mask hides it. */
  public static Optional<String> text(AttributePath path, ElementValue value) {
    if (isHidden(path)) {
      return Optional.empty();
    }
    TagW tag = DicomMediaUtils.maskingTag(path.leaf().tag(), path.leaf().creator());
    if (tag == null || value.isEmpty() || isKept(path)) {
      return Optional.of(value.text());
    }
    Object source = temporal(value);
    Object masked = IdentityMask.maskValue(tag, source == null ? value.text() : source);
    return masked == null ? Optional.empty() : Optional.of(masked.toString());
  }

  /** A date as a temporal, the only form the mask can shift. */
  private static Object temporal(ElementValue value) {
    List<String> values = value.values();
    if (values.size() != 1) {
      return null;
    }
    return switch (value.vr()) {
      case DA -> TagD.getDicomDate(values.getFirst());
      case DT -> TagD.getDicomDateTime(values.getFirst());
      case TM -> TagD.getDicomTime(values.getFirst());
      default -> null;
    };
  }
}
