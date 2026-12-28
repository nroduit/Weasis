/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d.mpr;

import java.util.Optional;
import org.joml.Vector3d;

/**
 * Converts between the patient (LPS, mm) and the two spaces an MPR works in: the volume, scaled so
 * that a unit is the smallest voxel side, and the cube of the slices the crosshair lives in, whose
 * center is the center of the volume.
 *
 * @param origin the position of the first voxel
 * @param axisX unit vector of the volume rows in the patient
 * @param axisY unit vector of the volume columns in the patient
 * @param axisZ unit vector of the volume depth in the patient; the frame may be left-handed
 * @param size the size of the volume, in units
 * @param unit the length of a unit, in mm
 * @param sliceSize the side of the slices, in units
 */
record VolumeFrame(
    Vector3d origin,
    Vector3d axisX,
    Vector3d axisY,
    Vector3d axisZ,
    Vector3d size,
    double unit,
    int sliceSize) {

  /** The frame of a volume, empty when it was built without patient coordinates. */
  static Optional<VolumeFrame> of(Volume<?, ?> volume) {
    if (volume == null || volume.isBasic() || volume.getStack() == null) {
      return Optional.empty();
    }
    return Optional.of(
        new VolumeFrame(
            volume.getVolumeOrigin(),
            volume.getVolumeAxisX(),
            volume.getVolumeAxisY(),
            volume.getVolumeAxisZ(),
            new Vector3d(volume.getSize()).mul(volume.getVoxelRatio()),
            volume.getMinPixelRatio(),
            volume.getSliceSize()));
  }

  Vector3d center() {
    return new Vector3d(size).mul(0.5);
  }

  Vector3d directionToPatient(Vector3d d) {
    return new Vector3d(axisX).mul(d.x).fma(d.y, axisY).fma(d.z, axisZ);
  }

  Vector3d directionToVolume(Vector3d d) {
    return new Vector3d(d.dot(axisX), d.dot(axisY), d.dot(axisZ));
  }

  Vector3d toPatient(Vector3d p) {
    return directionToPatient(p).mul(unit).add(origin);
  }

  Vector3d toVolume(Vector3d lps) {
    return directionToVolume(new Vector3d(lps).sub(origin)).div(unit);
  }

  Vector3d crosshairToVolume(Vector3d crosshair) {
    return new Vector3d(crosshair).sub(half(), half(), half()).add(center());
  }

  Vector3d volumeToCrosshair(Vector3d p) {
    return new Vector3d(p).sub(center()).add(half(), half(), half());
  }

  private double half() {
    return sliceSize / 2.0;
  }
}
