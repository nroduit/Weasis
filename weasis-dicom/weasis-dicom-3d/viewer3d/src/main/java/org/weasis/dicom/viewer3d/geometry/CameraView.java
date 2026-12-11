/*
 * Copyright (c) 2022 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer3d.geometry;

import static org.weasis.dicom.viewer3d.geometry.Camera.getQuaternion;

import org.joml.Quaterniondc;
import org.joml.Vector3dc;
import org.weasis.dicom.viewer3d.Messages;

public enum CameraView implements View {
  INITIAL(Messages.common("default"), getQuaternion(-75, 0, 15)),
  FRONT(Messages.getString("CameraView.front"), getQuaternion(-90, 0, 0)),
  BACK(Messages.getString("CameraView.back"), getQuaternion(-90, 0, 180)),
  TOP(Messages.getString("CameraView.top"), getQuaternion(0, 0, 180)),
  BOTTOM(Messages.getString("CameraView.bottom"), getQuaternion(180, 0, 0)),
  LEFT(Messages.getString("CameraView.left"), getQuaternion(-90, 0, -90)),
  RIGHT(Messages.getString("CameraView.right"), getQuaternion(-90, 0, 90));

  private final Quaterniondc rotation;
  private final String title;

  CameraView(String title, Quaterniondc rotation) {
    this.title = title;
    this.rotation = rotation;
  }

  public String title() {
    return title;
  }

  @Override
  public Vector3dc position() {
    return Camera.POSITION_ZERO;
  }

  @Override
  public double zoom() {
    return Camera.DEFAULT_ZOOM;
  }

  @Override
  public String toString() {
    return title;
  }

  @Override
  public Quaterniondc rotation() {
    return rotation;
  }

  public static CameraView getCameraView(String view) {
    try {
      return CameraView.valueOf(view);
    } catch (Exception ignore) {
      // Do nothing
    }
    return INITIAL;
  }
}
