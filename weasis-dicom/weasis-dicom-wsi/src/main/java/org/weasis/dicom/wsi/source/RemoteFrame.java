/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wsi.source;

import java.nio.ByteBuffer;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.img.stream.BytesWithImageDescriptor;
import org.dcm4che3.img.stream.ImageDescriptor;
import org.weasis.core.util.StringUtil;

/**
 * One frame received from a server. It answers for this frame only, whatever the index asked.
 *
 * @param bytes the codestream, or the native pixels
 * @param transferSyntax how they are encoded
 * @param descriptor the pixel module they are to be read with
 */
record RemoteFrame( // NOSONAR a carrier, never compared
    byte[] bytes, String transferSyntax, ImageDescriptor descriptor)
    implements BytesWithImageDescriptor {

  @Override
  public ByteBuffer getBytes(int frame) {
    return ByteBuffer.wrap(bytes);
  }

  @Override
  public ImageDescriptor getImageDescriptor() {
    return descriptor;
  }

  @Override
  public String getTransferSyntax() {
    return transferSyntax;
  }

  @Override
  public VR getPixelDataVR() {
    return descriptor.getBitsAllocated() > 8 ? VR.OW : VR.OB;
  }

  /**
   * The transfer syntax of a frame. The bytes tell a codestream from native pixels, whatever the
   * server says: some name the syntax of the stored object for a frame they decompressed, others
   * name none.
   *
   * @param declared the transfer syntax of the answer, may be null
   * @param nativeLength the length of the native pixels
   */
  static String transferSyntaxOf(byte[] bytes, String declared, long nativeLength) {
    // Native pixels may start as a codestream does
    if (isNative(declared) && (bytes.length == nativeLength || bytes.length == nativeLength + 1)) {
      return UID.ExplicitVRLittleEndian;
    }
    String found = codestreamSyntax(bytes);
    if (found != null) {
      return isNative(declared) ? found : declared;
    }
    return UID.RLELossless.equals(declared) ? declared : UID.ExplicitVRLittleEndian;
  }

  static boolean isNative(String transferSyntax) {
    return !StringUtil.hasText(transferSyntax)
        || UID.ExplicitVRLittleEndian.equals(transferSyntax)
        || UID.ImplicitVRLittleEndian.equals(transferSyntax)
        || UID.DeflatedExplicitVRLittleEndian.equals(transferSyntax)
        || UID.ExplicitVRBigEndian.equals(transferSyntax);
  }

  /** The syntax of the codestream the bytes start with, null when they are not one. */
  static String codestreamSyntax(byte[] b) {
    if (startsWith(b, 0xFF, 0xD8, 0xFF)) {
      return jpegSyntax(b);
    }
    // The codestream (SOC, SIZ), or a JP2 file some servers wrap it in
    if (startsWith(b, 0xFF, 0x4F, 0xFF, 0x51) || startsWith(b, 0, 0, 0, 0x0C, 'j', 'P', ' ', ' ')) {
      return UID.JPEG2000;
    }
    if (startsWith(b, 0xFF, 0x0A) || startsWith(b, 0, 0, 0, 0x0C, 'J', 'X', 'L', ' ')) {
      return UID.JPEGXL;
    }
    return null;
  }

  // The frame header (SOF) says the process; every marker before it has a length
  private static String jpegSyntax(byte[] b) {
    int i = 2;
    while (i + 3 < b.length && (b[i] & 0xFF) == 0xFF) {
      int marker = b[i + 1] & 0xFF;
      if (marker == 0xFF) {
        i++; // fill byte
        continue;
      }
      switch (marker) {
        case 0xC0, 0xC2:
          return UID.JPEGBaseline8Bit;
        case 0xC1:
          return UID.JPEGExtended12Bit;
        case 0xC3:
          return UID.JPEGLosslessSV1;
        case 0xF7:
          return UID.JPEGLSNearLossless;
        default:
          i += 2 + ((b[i + 2] & 0xFF) << 8 | b[i + 3] & 0xFF);
      }
    }
    return null;
  }

  private static boolean startsWith(byte[] b, int... prefix) {
    if (b.length < prefix.length) {
      return false;
    }
    for (int i = 0; i < prefix.length; i++) {
      if ((b[i] & 0xFF) != prefix[i]) {
        return false;
      }
    }
    return true;
  }
}
