/*
 * Copyright (c) 2024 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d.mpr;

import java.awt.Color;
import java.beans.PropertyChangeListener;
import java.util.Objects;
import org.joml.Matrix4d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.weasis.core.api.image.measure.PlaneGeometry;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.imp.XmlGraphicModel;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.geometry.GeometryOfSlice;
import org.weasis.dicom.viewer2d.EventManager;
import org.weasis.dicom.viewer2d.View2d;
import org.weasis.dicom.viewer2d.mip.MipView.Type;
import org.weasis.dicom.viewer2d.mpr.MprView.Plane;

public class MprAxis {

  private final Plane plane;
  private final AxisDirection axisDirection;
  private final Matrix4d transformation;
  private MprView mprView;
  private VolImageIO rawIO;
  private DicomImageElement imageElement;
  private int thicknessExtension;

  public MprAxis(Plane plane) {
    this.plane = plane;
    this.thicknessExtension = 0;
    this.transformation = new Matrix4d();
    this.axisDirection = new AxisDirection(plane);
  }

  public void reset() {
    setThicknessExtension(0);
    updateImage();
  }

  public int getSliceIndex() {
    if (rawIO == null || mprView == null) {
      return 0;
    }
    int sliceSize = rawIO.getVolume().getSliceSize();
    int index = (int) (mprView.mprController.getAxesControl().getCenterAlongAxis(mprView));
    return isNeuroScrollOrder() ? sliceSize - 1 - index : index;
  }

  public void setSliceIndex(int sliceIndex) {
    if (rawIO == null || mprView == null) {
      return;
    }
    int sliceSize = rawIO.getVolume().getSliceSize();
    int index = isNeuroScrollOrder() ? sliceSize - 1 - sliceIndex : sliceIndex;
    mprView.mprController.getAxesControl().setCenterAlongAxis(mprView, index);
  }

  /**
   * The volume axes follow the radiology reading order (head to feet, anterior to posterior, right
   * to left), so the slice index is the volume depth. The neuroimaging order reverses it (feet to
   * head, posterior to anterior, left to right).
   */
  private static boolean isNeuroScrollOrder() {
    return EventManager.getInstance()
        .getOptions()
        .getBooleanProperty(View2d.P_MPR_SCROLL_NEURO, false);
  }

  public AxisDirection getAxisDirection() {
    return axisDirection;
  }

  public void setTransformation(Matrix4d transformation) {
    this.transformation.set(transformation);
    updateImage();
  }

  private void updateRotation() {
    if (mprView != null) {
      Vector3d crossHair = mprView.mprController.getCrossHairPosition();
      Quaterniond rotation = mprView.mprController.getRotation(plane);
      transformation.set(getRealVolumeTransformation(rotation, crossHair));
      updateImage();
    }
  }

  public Matrix4d getRealVolumeTransformation(Quaterniond rotation, Vector3d volumeCenter) {
    if (rawIO == null) {
      return new Matrix4d();
    }
    Volume<?, ?> volume = rawIO.getVolume();
    int sliceImageSize = volume.getSliceSize();
    Vector3d voxelRatio = volume.getVoxelRatio();
    // volSize is the volume dimensions in voxelRatio-scaled space (used for interpolation)
    Vector3d volSize = new Vector3d(volume.getSize()).mul(voxelRatio);
    // center is the volume center in voxelRatio-scaled space
    Vector3d center = new Vector3d(volSize).mul(0.5);
    Vector3d crossHair;
    if (volumeCenter == null) {
      crossHair = getMprView().mprController.getCrossHairPosition();
    } else {
      crossHair = new Vector3d(volumeCenter);
    }

    // The center of the slice image in slice coordinates
    double halfSlice = sliceImageSize / 2.0;
    // volCenter is the slice image center position (same coordinate system as crossHair)
    Vector3d volCenter = new Vector3d(halfSlice, halfSlice, halfSlice);
    // crossHairOffset is the offset from slice center to crosshair in sliceSize-space
    Vector3d crossHairOffset = new Vector3d(crossHair).sub(volCenter);

    Matrix4d matrix4d = new Matrix4d();
    Quaterniond r = new Quaterniond(rotation);

    // Build the transformation:
    // The rotation happens around the volume center.
    // When the plane is tilted, we compute the perpendicular distance
    // by projecting the crosshair offset onto the slice's rotated normal direction.

    switch (plane) {
      case AXIAL -> {
        Vector3d sliceNormal = new Vector3d(0, 0, 1);
        r.transform(sliceNormal);
        double perpendicularOffset = crossHairOffset.dot(sliceNormal);
        matrix4d.translate(center).rotate(r).translate(-halfSlice, -halfSlice, perpendicularOffset);
      }
      case CORONAL -> {
        Vector3d sliceNormal = new Vector3d(0, 1, 0);
        r.transform(sliceNormal);
        double perpendicularOffset = crossHairOffset.dot(sliceNormal);
        matrix4d
            .translate(center)
            .rotate(r)
            .rotateX(-Math.toRadians(90))
            .scale(1.0, -1.0, 1.0)
            .translate(-halfSlice, -halfSlice, perpendicularOffset);
      }
      case SAGITTAL -> {
        Vector3d sliceNormal = new Vector3d(1, 0, 0);
        r.transform(sliceNormal);
        double perpendicularOffset = crossHairOffset.dot(sliceNormal);
        matrix4d
            .translate(center)
            .rotate(r)
            .rotateY(Math.toRadians(90))
            .rotateZ(Math.toRadians(90))
            .translate(-halfSlice, -halfSlice, perpendicularOffset);
      }
    }
    return matrix4d;
  }

  public void setThicknessExtension(int extend) {
    this.thicknessExtension = extend;
    if (extend > 0
        && mprView != null
        && mprView.mprController.getMipTypeOption().getSelectedItem() == Type.NONE) {
      // Not through the action, which computes the views while it holds the lock the image loader
      // needs to read the projection
      mprView.mprController.getMipTypeOption().setSelectedItemWithoutTriggerAction(Type.MAX);
      mprView.mprController.updateAllViews();
    }
  }

  public int getThicknessExtension() {
    if (mprView == null
        || mprView.mprController.getMipTypeOption().getSelectedItem() == Type.NONE) {
      return 0;
    }
    return thicknessExtension;
  }

  /** Follows the graphics of the view: adopts them once anchored, drops them when removed. */
  private final PropertyChangeListener graphicEdits =
      evt -> {
        if (mprView == null || !(evt.getSource() instanceof Graphic g)) {
          return;
        }
        String name = evt.getPropertyName();
        MprGraphicStore store = mprView.mprController.getGraphicStore();
        boolean changed;
        if (Graphic.ACTION_REMOVE.equals(name)) {
          changed = store.remove(g);
        } else if (Graphic.PROPERTY_ANCHOR.equals(name)) {
          changed = store.adopt(g);
        } else {
          return;
        }
        if (changed) {
          mprView.mprController.onGraphicsEdited(this);
        }
      };

  public void updateImage() {
    if (mprView != null) {
      GeometryOfSlice oldGeometry = imageElement.getSliceGeometry();
      GraphicModel oldModel = (GraphicModel) imageElement.getTagValue(TagW.PresentationModel);

      mprView.getImageLayer().setImage(null, null);
      imageElement.removeImageFromCache();
      mprView.setImage(imageElement);

      GeometryOfSlice geometry = imageElement.getSliceGeometry();
      if (!Objects.equals(oldGeometry, geometry)) {
        if (geometry == null) {
          parkGraphics(oldGeometry, oldModel);
        } else {
          reprojectGraphics(oldModel);
        }
      }
      // Update segmentation overlays using volume-based reslicing
      mprView.updateSegmentation();
      // mprView.center();
      mprView.repaint();
    }
  }

  /** Basic volume without patient geometry: the model is kept per exact plane, as before. */
  private void parkGraphics(GeometryOfSlice oldGeometry, GraphicModel oldModel) {
    GraphicModel model = rawIO.getGraphicModel(null);
    imageElement.setTag(TagW.PresentationModel, model);
    mprView.updateGraphicManager(imageElement, true);
    if (oldModel != null && oldModel.hasSerializableGraphics()) {
      rawIO.setGraphicModel(oldGeometry, oldModel);
    }
    mprView.restartGraphicUndo();
  }

  /** Rebuilds the model of the new plane from the anchored graphics of the whole volume. */
  private void reprojectGraphics(GraphicModel oldModel) {
    mprView.mprController.getGraphicStore().adopt(oldModel);
    rebuildGraphics();
  }

  /** Builds the model of the view again from what the volume holds, whatever the view shows now. */
  void rebuildGraphics() {
    if (mprView == null || imageElement == null || imageElement.getPlaneGeometry() == null) {
      return;
    }
    MprGraphicStore store = mprView.mprController.getGraphicStore();
    XmlGraphicModel model = new XmlGraphicModel(imageElement);
    model.addGraphicChangeHandler(graphicEdits);
    imageElement.setTag(TagW.PresentationModel, model);
    mprView.updateGraphicManager(imageElement, true);
    PlaneGeometry geometry = imageElement.getPlaneGeometry();
    if (geometry != null) {
      store.populate(mprView, geometry, halfThickness());
    }
    // the model was rebuilt for the new plane: its history is the one of that plane
    mprView.restartGraphicUndo();
  }

  /**
   * An undo or a redo has replaced the model of the plane: the store of the volume follows, or the
   * graphic that was undone would come back with the next change of plane.
   */
  void graphicsRestored(GraphicModel replaced, GraphicModel restored) {
    if (mprView == null || imageElement.getPlaneGeometry() == null) {
      return;
    }
    mprView.mprController.getGraphicStore().replace(replaced, restored);
    restored.addGraphicChangeHandler(graphicEdits);
    refreshFootprints();
    mprView.mprController.onGraphicsEdited(this);
  }

  void refreshFootprints() {
    PlaneGeometry geometry = mprView == null ? null : imageElement.getPlaneGeometry();
    if (geometry != null) {
      mprView.mprController.getGraphicStore().refreshFootprints(mprView, geometry, halfThickness());
      mprView.repaint();
    }
  }

  private double halfThickness() {
    GeometryOfSlice geometry = imageElement.getSliceGeometry();
    double thickness = geometry == null ? 0 : geometry.getSliceThickness();
    return Math.max(thickness / 2, 0.01);
  }

  public DicomImageElement getImageElement() {
    return imageElement;
  }

  public Plane getPlane() {
    return plane;
  }

  public Matrix4d getTransformation() {
    return transformation;
  }

  public void setRawIO(VolImageIO rawIO) {
    this.rawIO = rawIO;
    this.imageElement = new DicomImageElement(rawIO, 0);
  }

  public VolImageIO getRawIO() {
    return rawIO;
  }

  public void dispose() {
    if (imageElement != null) {
      imageElement.removeImageFromCache();
      imageElement.dispose();
    }
  }

  public void setMprView(MprView mprView) {
    this.mprView = mprView;
  }

  public MprView getMprView() {
    return mprView;
  }

  public boolean isAdjusting() {
    return mprView != null && mprView.mprController.isAdjusting();
  }

  public void changePositionAlongAxis(Vector3d position, double positionValue) {
    if (plane == Plane.AXIAL) {
      position.z = positionValue;
    } else if (plane == Plane.CORONAL) {
      position.y = positionValue;
    } else {
      position.x = positionValue;
    }
  }

  public Vector3d getAxisDirection(boolean vertical) {
    Vector3d direction =
        new Vector3d(vertical ? axisDirection.getAxisY() : axisDirection.getAxisX());
    mprView.mprController.getAxesControl().getGlobalRotation().transform(direction);
    return direction;
  }

  public Color getAxisDColor(boolean vertical) {
    Vector3d direction = getAxisDirection(vertical);
    return axisDirection.getDirectionColor(direction);
  }
}
