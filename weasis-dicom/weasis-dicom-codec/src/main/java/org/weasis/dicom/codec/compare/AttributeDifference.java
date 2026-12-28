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

import org.dcm4che3.data.VR;

/**
 * One attribute of a comparison.
 *
 * @param path where the attribute is
 * @param vr its value representation
 * @param state how the two sides stand
 * @param reference what the reference holds, null when it does not have the attribute
 * @param compared what the compared side holds, null when it does not have the attribute
 * @param type why it differs
 * @param topic what it is about
 */
public record AttributeDifference(
    AttributePath path,
    VR vr,
    DifferenceState state,
    Content reference,
    Content compared,
    DifferenceClass type,
    AttributeTopic topic) {

  public boolean isEqual() {
    return state == DifferenceState.EQUAL;
  }
}
