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

/** What a volumetric presentation state asks for and Weasis does not show. */
public enum Unapplied {
  CROPPING("the cropping of the volume"),
  SEVERAL_INPUTS("the volumes after the first one"),
  COLOR("the colors"),
  VOI_TABLE("the table of the VOI LUT"),
  PRESENTATION_TABLE("the table of the presentation LUT"),
  ELLIPSOID("the ellipsoids"),
  IMAGE_ANNOTATION("the annotations placed on the screen"),
  ANIMATION("the animation"),
  PROJECTION("a projection that differs between the planes"),
  OTHER_PLANES("the planes that are not perpendicular to the first one");

  private final String description;

  Unapplied(String description) {
    this.description = description;
  }

  /** In English, for the commands and the logs. */
  public String description() {
    return description;
  }
}
