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

import java.io.IOException;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.VR;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The value of an element, read once: two values are equal when their keys are, whatever the way
 * they are written (number formats, padding, character sets).
 *
 * @param vr the value representation
 * @param values the values as stored, without padding; for a binary element its length in bytes
 * @param key the normalized form that is compared, empty for an element without a value
 */
public record ElementValue(VR vr, List<String> values, String key) implements Content {

  private static final Logger LOGGER = LoggerFactory.getLogger(ElementValue.class);

  /** Two numbers closer than this, relative to the largest one, differ by their rounding. */
  static final double ROUNDING = 1e-6;

  /** Empty components at the end of a person name or of one of its groups, PS3.5 §6.2.1. */
  private static final Pattern TRAILING_PN = Pattern.compile("\\^+(?==)|[\\^=]+$"); // NOSONAR

  public ElementValue {
    values = List.copyOf(values);
  }

  /** Reads an element that is not a sequence with items. */
  static ElementValue read(Attributes owner, int tag, String creator) {
    VR.Holder holder = new VR.Holder();
    Object raw = owner.getValue(creator, tag, holder);
    VR vr = holder.vr == null ? VR.UN : holder.vr;
    if (vr == VR.SQ) {
      return new ElementValue(VR.SQ, List.of(), "");
    }
    if (vr.isInlineBinary()) {
      return binary(owner, tag, creator, vr, raw);
    }
    String[] strings = owner.getStrings(creator, tag);
    if (strings == null) {
      return new ElementValue(vr, List.of(), "");
    }
    return of(vr, strings);
  }

  static ElementValue of(VR vr, String... strings) {
    List<String> values = new ArrayList<>(strings.length);
    List<String> keys = new ArrayList<>(strings.length);
    boolean empty = true;
    for (String s : strings) {
      String value = s == null ? "" : s.strip();
      values.add(value);
      keys.add(normalize(vr, value));
      empty &= value.isEmpty();
    }
    return empty
        ? new ElementValue(vr, List.of(), "")
        : new ElementValue(vr, values, String.join("\\", keys));
  }

  private static String normalize(VR vr, String value) {
    if (isNumeric(vr)) {
      BigDecimal number = number(value);
      return number == null ? value : number.stripTrailingZeros().toString();
    }
    return vr == VR.PN ? TRAILING_PN.matcher(value).replaceAll("") : value;
  }

  private static ElementValue binary(Attributes owner, int tag, String creator, VR vr, Object raw) {
    try {
      byte[] bytes = raw == null ? null : owner.getBytes(creator, tag);
      if (bytes == null || bytes.length == 0) {
        return new ElementValue(vr, List.of(), "");
      }
      byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes); // NON-NLS
      return new ElementValue(
          vr, List.of(String.valueOf(bytes.length)), HexFormat.of().formatHex(hash));
    } catch (IOException | RuntimeException e) {
      LOGGER.debug("Cannot read the content of a binary element", e);
      // never equal to a content that was read
      return new ElementValue(vr, List.of("?"), "?");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  static boolean isNumeric(VR vr) {
    return switch (vr) {
      case DS, IS, FD, FL, SL, SS, SV, UL, US, UV -> true;
      default -> false;
    };
  }

  private static BigDecimal number(String text) {
    try {
      return new BigDecimal(text);
    } catch (NumberFormatException e) {
      return null;
    }
  }

  public boolean isEmpty() {
    return key.isEmpty();
  }

  public boolean isBinary() {
    return vr.isInlineBinary();
  }

  /** The length in bytes of a binary element, -1 when it could not be read. */
  public long byteLength() {
    if (!isBinary() || isEmpty()) {
      return 0;
    }
    return "?".equals(key) ? -1 : Long.parseLong(values.getFirst());
  }

  /** The values as DICOM writes them, separated by a backslash. */
  public String text() {
    return String.join("\\", values);
  }

  /** The number held by a numeric element with one value, NaN for anything else. */
  public double number() {
    if (!isNumeric(vr) || values.size() != 1) {
      return Double.NaN;
    }
    BigDecimal number = number(values.getFirst());
    return number == null ? Double.NaN : number.doubleValue();
  }

  /** Same meaning, not the same writing. */
  public boolean sameAs(ElementValue other) {
    return key.equals(other.key);
  }

  /** Whether the values are numbers that differ only by their rounding. */
  boolean isRoundingOf(ElementValue other) {
    if (!isNumeric(vr) || !isNumeric(other.vr) || values.size() != other.values.size()) {
      return false;
    }
    double[] gaps = new double[values.size()];
    double largest = 0;
    for (int i = 0; i < gaps.length; i++) {
      BigDecimal a = number(values.get(i));
      BigDecimal b = number(other.values.get(i));
      if (a == null || b == null) {
        return false;
      }
      double x = a.doubleValue();
      double y = b.doubleValue();
      gaps[i] = Math.abs(x - y);
      largest = Math.max(largest, Math.max(Math.abs(x), Math.abs(y)));
    }
    // the noise around zero of a direction cosine is measured against its other components
    for (double gap : gaps) {
      if (gap > ROUNDING * largest) {
        return false;
      }
    }
    return true;
  }
}
