/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.vps;

import java.util.List;

/**
 * The images that form the volume of a presentation state, all of one series (PS3.3 C.11.23).
 *
 * @param seriesInstanceUID the series, null when the object does not name it
 * @param instances the images, in no given order
 */
public record VolumeInput(String seriesInstanceUID, List<Instance> instances) {

  /** An image and the numbers of its frames, null for all of them. */
  public record Instance( // NOSONAR a carrier, never compared
      String sopClassUID, String sopInstanceUID, int[] frames) {}

  public VolumeInput {
    instances = List.copyOf(instances);
  }
}
