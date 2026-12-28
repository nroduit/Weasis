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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.command.CommandFailure;

class CaptureSpacesTest {

  private static void assertPoint(double x, double y, Point2D point) {
    assertAll(() -> assertEquals(x, point.getX(), 1e-9), () -> assertEquals(y, point.getY(), 1e-9));
  }

  @Test
  void aPixelOfACroppedAndScaledFileGoesBackToItsImagePixel() {
    // the pane shows the image at zoom 2 with image (10, 20) at its corner
    AffineTransform canvasToImage =
        CaptureSpaces.fromAxes(
            new Point2D.Double(10, 20),
            new Point2D.Double(510, 20),
            new Point2D.Double(10, 520),
            1000);
    // the file is the canvas cropped at (100, 40) and halved
    AffineTransform toImage = CaptureSpaces.fileToImage(canvasToImage, 100, 40, 0.5);
    Object pane = new Object();
    String id = CaptureSpaces.register(pane, 400, 300, toImage);
    CaptureSpaces.Space space = CaptureSpaces.require(id, pane);
    assertAll(
        // file (0, 0) is canvas (100, 40), which is image (10 + 50, 20 + 20)
        () -> assertPoint(60, 40, space.toImage(0, 0, false)),
        // file (30, 10) is canvas (160, 60)
        () -> assertPoint(90, 50, space.toImage(30, 10, false)),
        // the middle of the 0-1000 scale is the middle of the file: (200, 150), canvas (500, 340)
        () -> assertPoint(260, 190, space.toImage(500, 500, true)));
  }

  @Test
  void aRotatedRenderingIsFollowed() {
    // a quarter turn: the x axis of the rendering runs down the image
    AffineTransform toImage =
        CaptureSpaces.fromAxes(
            new Point2D.Double(100, 0), new Point2D.Double(100, 50), new Point2D.Double(50, 0), 50);
    assertPoint(90, 30, toImage.transform(new Point2D.Double(30, 10), null));
  }

  @Test
  void anUnknownCaptureNamesTheVerbThatMakesOne() {
    CommandFailure failure =
        assertThrows(CommandFailure.class, () -> CaptureSpaces.require("c0", new Object()));
    assertEquals("view2d:capture", failure.error().producedBy());
  }

  @Test
  void aCaptureOfAnotherPaneIsRefused() {
    String id = CaptureSpaces.register(new Object(), 10, 10, new AffineTransform());
    assertThrows(IllegalArgumentException.class, () -> CaptureSpaces.require(id, new Object()));
  }

  @Test
  void onlyTheLastCapturesAreKept() {
    Object pane = new Object();
    String first = CaptureSpaces.register(pane, 10, 10, new AffineTransform());
    for (int i = 0; i < CaptureSpaces.KEPT; i++) {
      CaptureSpaces.register(pane, 10, 10, new AffineTransform());
    }
    assertThrows(CommandFailure.class, () -> CaptureSpaces.require(first, pane));
  }

  @Test
  void theGridStepGivesAboutEightLines() {
    assertAll(
        () -> assertEquals(100, CaptureOverlay.gridStep(800, 600)),
        () -> assertEquals(200, CaptureOverlay.gridStep(1500, 900)),
        () -> assertEquals(20, CaptureOverlay.gridStep(128, 128)),
        () -> assertEquals(10, CaptureOverlay.gridStep(40, 30)));
  }

  @Test
  void theGridIsDrawnOnACopy() {
    BufferedImage image = new BufferedImage(200, 100, BufferedImage.TYPE_BYTE_GRAY);
    BufferedImage grid = CaptureOverlay.grid(image, 50);
    assertAll(
        () -> assertEquals(200, grid.getWidth()),
        () -> assertEquals(100, grid.getHeight()),
        () -> assertEquals(0, image.getRGB(50, 80) & 0xff),
        () -> assertNotEquals(0, grid.getRGB(50, 80) & 0xff),
        () -> assertEquals(0, grid.getRGB(75, 80) & 0xff));
  }

  @Test
  void aMontageSpreadsItsTilesOverTheRangeWithBothEnds() {
    assertAll(
        () -> assertEquals(List.of(1, 34, 67, 100), CaptureOverlay.montageImages(1, 100, null, 4)),
        () -> assertEquals(List.of(10, 11, 12), CaptureOverlay.montageImages(10, 12, null, 16)),
        () -> assertEquals(List.of(5, 15, 25), CaptureOverlay.montageImages(5, 30, 10, 3)),
        () -> assertEquals(List.of(5, 15, 25), CaptureOverlay.montageImages(5, 25, 10, 9)),
        () -> assertEquals(List.of(7), CaptureOverlay.montageImages(7, 7, null, 4)));
  }

  @Test
  void aMontageRefusesARangeOutOfOrder() {
    assertAll(
        () ->
            assertThrows(
                IllegalArgumentException.class, () -> CaptureOverlay.montageImages(0, 5, null, 4)),
        () ->
            assertThrows(
                IllegalArgumentException.class, () -> CaptureOverlay.montageImages(9, 5, null, 4)),
        () ->
            assertThrows(
                IllegalArgumentException.class, () -> CaptureOverlay.montageImages(1, 5, 0, 4)));
  }

  @Test
  void theTilesOfAMontageArePlacedRowByRow() {
    List<BufferedImage> tiles = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      tiles.add(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB));
    }
    List<CaptureOverlay.Tile> placed = new ArrayList<>();
    BufferedImage montage = CaptureOverlay.montage(tiles, List.of(1, 5, 9), 2, placed);
    assertAll(
        () -> assertEquals(80, montage.getWidth()),
        () -> assertEquals(60, montage.getHeight()),
        () -> assertEquals(new CaptureOverlay.Tile(1, 0, 0, 40, 30), placed.get(0)),
        () -> assertEquals(new CaptureOverlay.Tile(5, 40, 0, 40, 30), placed.get(1)),
        () -> assertEquals(new CaptureOverlay.Tile(9, 0, 30, 40, 30), placed.get(2)));
  }
}
