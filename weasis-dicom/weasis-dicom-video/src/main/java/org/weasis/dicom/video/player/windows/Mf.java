/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.player.windows;

import java.lang.foreign.AddressLayout;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The functions and the objects of Media Foundation that the player calls, bound through the
 * Foreign Function and Memory API: no native code of Weasis is involved. Media Foundation is a part
 * of Windows; where it is missing (the N editions without the Media Feature Pack, a server without
 * the feature) {@link #isAvailable()} is false and nothing else may be called.
 *
 * <p>The objects are COM objects: a method is called through its rank in the table of the
 * interface, in the order of the Windows headers. The ranks written here belong to interfaces that
 * Windows never changes once published.
 */
public final class Mf {
  static final ValueLayout.OfInt I = ValueLayout.JAVA_INT;
  static final ValueLayout.OfLong J = ValueLayout.JAVA_LONG;
  static final AddressLayout P = ValueLayout.ADDRESS;

  /** MF_VERSION: MF_SDK_VERSION 2, MF_API_VERSION 0x70 (Windows 7 and later). */
  private static final int MF_VERSION = 0x00020070;

  // Stream indexes of a source reader
  static final int FIRST_VIDEO_STREAM = 0xFFFFFFFC;
  static final int FIRST_AUDIO_STREAM = 0xFFFFFFFD;
  static final int ALL_STREAMS = 0xFFFFFFFE;
  static final int ANY_STREAM = 0xFFFFFFFE;
  static final int MEDIA_SOURCE = 0xFFFFFFFF;

  // MF_SOURCE_READER_FLAG
  static final int READERF_ERROR = 0x1;
  static final int READERF_ENDOFSTREAM = 0x2;
  static final int READERF_CURRENTMEDIATYPECHANGED = 0x20;

  /** MFMEDIASOURCE_CAN_SEEK. */
  static final int SOURCE_CAN_SEEK = 0x2;

  static final short VT_I8 = 20;

  /** Bytes of a PROPVARIANT on a 64-bit system; its value is at byte 8. */
  static final long PROPVARIANT_BYTES = 24;

  static final long GUID_BYTES = 16;

  /** A GUID given by value. */
  private static final MemoryLayout GUID =
      MemoryLayout.structLayout(
          I,
          ValueLayout.JAVA_SHORT,
          ValueLayout.JAVA_SHORT,
          MemoryLayout.sequenceLayout(8, ValueLayout.JAVA_BYTE));

  // IUnknown
  static final int QUERY_INTERFACE = 0;
  static final int RELEASE = 2;
  // IMFAttributes
  static final int GET_UINT32 = 7;
  static final int GET_UINT64 = 8;
  static final int GET_GUID = 10;
  static final int GET_ALLOCATED_STRING = 13;
  static final int GET_BLOB = 15;
  static final int SET_UINT32 = 21;
  static final int SET_UINT64 = 22;
  static final int SET_GUID = 24;
  // IMFSample, after the 33 methods of IMFAttributes
  static final int SAMPLE_SET_TIME = 36;
  static final int SAMPLE_GET_DURATION = 37;
  static final int SAMPLE_SET_DURATION = 38;
  static final int SAMPLE_TO_CONTIGUOUS = 41;
  static final int SAMPLE_ADD_BUFFER = 42;
  // IMFMediaBuffer
  static final int BUFFER_LOCK = 3;
  static final int BUFFER_UNLOCK = 4;
  static final int BUFFER_SET_LENGTH = 6;
  // IMF2DBuffer
  static final int BUFFER2D_LOCK = 3;
  static final int BUFFER2D_UNLOCK = 4;
  // IMFSourceReader
  static final int READER_GET_SELECTION = 3;
  static final int READER_SET_SELECTION = 4;
  static final int READER_GET_NATIVE_TYPE = 5;
  static final int READER_GET_CURRENT_TYPE = 6;
  static final int READER_SET_CURRENT_TYPE = 7;
  static final int READER_SET_POSITION = 8;
  static final int READER_READ_SAMPLE = 9;
  static final int READER_GET_ATTRIBUTE = 12;
  // IMFSourceReaderEx, after the methods of IMFSourceReader
  static final int READER_GET_TRANSFORM = 16;
  // IMFSinkWriter
  static final int WRITER_ADD_STREAM = 3;
  static final int WRITER_SET_INPUT_TYPE = 4;
  static final int WRITER_BEGIN = 5;
  static final int WRITER_WRITE_SAMPLE = 6;
  static final int WRITER_FINALIZE = 11;
  // IMFTransform
  static final int TRANSFORM_GET_ATTRIBUTES = 8;

  static final FunctionDescriptor D_P = FunctionDescriptor.of(I, P);
  static final FunctionDescriptor D_PP = FunctionDescriptor.of(I, P, P);
  static final FunctionDescriptor D_PPP = FunctionDescriptor.of(I, P, P, P);
  static final FunctionDescriptor D_PPPP = FunctionDescriptor.of(I, P, P, P, P);
  static final FunctionDescriptor D_PPI = FunctionDescriptor.of(I, P, P, I);
  static final FunctionDescriptor D_PPJ = FunctionDescriptor.of(I, P, P, J);
  static final FunctionDescriptor D_PJ = FunctionDescriptor.of(I, P, J);
  static final FunctionDescriptor D_PI = FunctionDescriptor.of(I, P, I);
  static final FunctionDescriptor D_PPPIP = FunctionDescriptor.of(I, P, P, P, I, P);
  static final FunctionDescriptor D_PII = FunctionDescriptor.of(I, P, I, I);
  static final FunctionDescriptor D_PIP = FunctionDescriptor.of(I, P, I, P);
  static final FunctionDescriptor D_PIPP = FunctionDescriptor.of(I, P, I, P, P);
  static final FunctionDescriptor D_PIIP = FunctionDescriptor.of(I, P, I, I, P);
  static final FunctionDescriptor D_PIIPP = FunctionDescriptor.of(I, P, I, I, P, P);
  static final FunctionDescriptor D_PIIPPPP = FunctionDescriptor.of(I, P, I, I, P, P, P, P);

  private static final Arena ARENA = Arena.global();

  static final MemorySegment GUID_NULL = guid("00000000-0000-0000-0000-000000000000");
  static final MemorySegment MT_MAJOR_TYPE = guid("48eba18e-f8c9-4687-bf11-0a74c9f96a8f");
  static final MemorySegment MT_SUBTYPE = guid("f7e34c9a-42e8-4714-b74b-cb29d72c35e5");
  static final MemorySegment MT_FRAME_SIZE = guid("1652c33d-d6b2-4012-b834-72030849a37d");
  static final MemorySegment MT_FRAME_RATE = guid("c459a2e8-3d2c-4e44-b132-fee5156c7bb0");
  static final MemorySegment MT_PIXEL_ASPECT_RATIO = guid("c6376a1e-8d0a-4027-be45-6d9a0ad39bb6");
  static final MemorySegment MT_AVG_BITRATE = guid("20332624-fb0d-4d9e-bd0d-cbf6786c102e");
  static final MemorySegment MT_INTERLACE_MODE = guid("e2724bb8-e676-4806-b4b2-a8d6efb44ccd");
  static final MemorySegment MT_MPEG2_PROFILE = guid("ad76a80b-2d5c-4e0b-b375-64e520137036");
  static final MemorySegment MT_YUV_MATRIX = guid("3e23d450-2c75-4d25-a00e-b91670d12327");
  static final MemorySegment MT_VIDEO_NOMINAL_RANGE = guid("c21b8ee5-b956-4071-8daf-325edf5cab11");
  static final MemorySegment MT_VIDEO_PRIMARIES = guid("dbfbe4d7-0740-4ee0-8192-850ab0e21935");
  static final MemorySegment MT_TRANSFER_FUNCTION = guid("5fb0fce9-be5c-4935-a811-ec838f8eed93");
  static final MemorySegment SAMPLE_CLEAN_POINT = guid("9cdf01d8-a0f0-43ba-b077-eaa06cbd728a");
  static final MemorySegment SAMPLE_DECODE_TIME = guid("73a954d4-09e2-4861-befc-94bd97c08e6e");
  static final MemorySegment ENCODER_GOP_SIZE = guid("95f31b26-95a4-41aa-9303-246a7fc6eef1");
  static final MemorySegment MT_DEFAULT_STRIDE = guid("644b4e48-1e02-4516-b0eb-c01ca9d49ac6");
  static final MemorySegment MT_MINIMUM_DISPLAY_APERTURE =
      guid("d7388766-18fe-48c6-a177-ee894867c8c4");
  static final MemorySegment MEDIATYPE_VIDEO = guid("73646976-0000-0010-8000-00aa00389b71");
  static final MemorySegment MEDIATYPE_AUDIO = guid("73647561-0000-0010-8000-00aa00389b71");
  static final MemorySegment AUDIOFORMAT_PCM = guid("00000001-0000-0010-8000-00aa00389b71");
  static final MemorySegment MT_AUDIO_NUM_CHANNELS = guid("37e48bf5-645e-4c5b-89de-ada9e29b696a");
  static final MemorySegment MT_AUDIO_SAMPLES_PER_SECOND =
      guid("5faeeae7-0290-4c31-9e8a-c534f68d9dba");
  static final MemorySegment MT_AUDIO_BITS_PER_SAMPLE =
      guid("f2deb57f-40fa-4764-aa33-ed4f2d1ff669");
  static final MemorySegment VIDEOFORMAT_RGB24 = guid("00000014-0000-0010-8000-00aa00389b71");
  static final MemorySegment VIDEOFORMAT_RGB32 = guid("00000016-0000-0010-8000-00aa00389b71");
  static final MemorySegment VIDEOFORMAT_NV12 = guid("3231564e-0000-0010-8000-00aa00389b71");
  static final MemorySegment VIDEOFORMAT_H264 = guid("34363248-0000-0010-8000-00aa00389b71");
  static final MemorySegment VIDEOFORMAT_HEVC = guid("43564548-0000-0010-8000-00aa00389b71");
  static final MemorySegment VIDEOFORMAT_MPEG2 = guid("e06d8026-db46-11cf-b4d1-00805f6cbbea");
  static final MemorySegment READER_ENABLE_VIDEO_PROCESSING =
      guid("fb394f3d-ccf1-42ee-bbb3-f9b845d5681d");
  static final MemorySegment READER_ENABLE_ADVANCED_VIDEO_PROCESSING =
      guid("0f81da2c-b537-4672-a8b2-a681b17307a3");
  static final MemorySegment READER_SOURCE_CHARACTERISTICS =
      guid("6d23f5c8-c5d7-4a9b-9971-5d11f8bca880");
  static final MemorySegment PD_DURATION = guid("6c990d33-bb8e-477a-8598-0d5d96fcd88a");
  static final MemorySegment IID_SOURCE_READER_EX = guid("7b981cf0-560e-4116-9875-b099895f23d7");
  static final MemorySegment XVP_DISABLE_FRC = guid("2c0afa19-7a97-4d5a-9ee8-16d4fc518d8c");
  static final MemorySegment IID_2D_BUFFER = guid("7dc9d5f9-9ed9-44ec-9bbf-0600bb589fbb");
  private static final MemorySegment MFT_CATEGORY_VIDEO_DECODER =
      guid("d6c02d4b-6833-45b4-971a-05a4b04bab91");
  private static final MemorySegment MFT_CATEGORY_VIDEO_ENCODER =
      guid("f79eac7d-e545-4387-bdee-d647d7bde42a");
  private static final MemorySegment MFT_FRIENDLY_NAME =
      guid("314ffbae-5b41-4c95-9c19-4e7d586face3");

  /** MFT_ENUM_FLAG: synchronous, asynchronous and hardware transforms, sorted. */
  private static final int MFT_ENUM_ALL = 0x1 | 0x2 | 0x4 | 0x40;

  /** MFT_ENUM_FLAG: synchronous transforms that are not on a device, sorted. */
  private static final int MFT_ENUM_SOFTWARE = 0x1 | 0x40;

  private static final Linker LINKER = Linker.nativeLinker();
  private static final Map<FunctionDescriptor, MethodHandle> METHODS = new ConcurrentHashMap<>();
  private static final Throwable FAILURE;

  static MethodHandle createAttributes;
  static MethodHandle createMediaType;
  static MethodHandle createSourceReaderFromUrl;
  static MethodHandle createSinkWriterFromUrl;
  static MethodHandle createSample;
  static MethodHandle createMemoryBuffer;
  private static MethodHandle enumTransforms;
  private static MethodHandle taskMemFree;

  static {
    Throwable failure = null;
    try {
      SymbolLookup platform = SymbolLookup.libraryLookup("mfplat.dll", ARENA); // NON-NLS
      SymbolLookup readWrite = SymbolLookup.libraryLookup("mfreadwrite.dll", ARENA); // NON-NLS
      SymbolLookup ole = SymbolLookup.libraryLookup("ole32.dll", ARENA); // NON-NLS
      MethodHandle coInitialize =
          bind(ole, "CoInitializeEx", FunctionDescriptor.of(I, P, I)); // NON-NLS
      MethodHandle startup = bind(platform, "MFStartup", FunctionDescriptor.of(I, I, I)); // NON-NLS
      createAttributes =
          bind(platform, "MFCreateAttributes", FunctionDescriptor.of(I, P, I)); // NON-NLS
      createMediaType = bind(platform, "MFCreateMediaType", D_P); // NON-NLS
      enumTransforms =
          bind(
              platform,
              "MFTEnumEx", // NON-NLS
              FunctionDescriptor.of(I, GUID, I, P, P, P, P));
      createSourceReaderFromUrl = bind(readWrite, "MFCreateSourceReaderFromURL", D_PPP); // NON-NLS
      createSinkWriterFromUrl = bind(readWrite, "MFCreateSinkWriterFromURL", D_PPPP); // NON-NLS
      createSample = bind(platform, "MFCreateSample", D_P); // NON-NLS
      createMemoryBuffer =
          bind(platform, "MFCreateMemoryBuffer", FunctionDescriptor.of(I, I, P)); // NON-NLS
      taskMemFree = bind(ole, "CoTaskMemFree", FunctionDescriptor.ofVoid(P)); // NON-NLS
      keepCom(coInitialize);
      int hr = (int) startup.invoke(MF_VERSION, 0);
      if (hr < 0) {
        throw new IllegalStateException("MFStartup " + hex(hr)); // NON-NLS
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      failure = e;
    } catch (Throwable e) {
      failure = e;
    }
    FAILURE = failure;
  }

  private Mf() {}

  /**
   * The objects of Media Foundation need COM on the thread that calls them. One thread that never
   * ends joins the shared apartment of the process: every other thread is then in it too, without a
   * call of its own, whatever thread opens or closes a video.
   */
  private static void keepCom(MethodHandle coInitialize) throws InterruptedException {
    ComKeeper keeper = new ComKeeper(coInitialize);
    Thread thread = new Thread(keeper, "weasis-video-com"); // NON-NLS
    thread.setDaemon(true);
    thread.start();
    keeper.joined.await();
  }

  /** A class of its own: its thread runs while this one is still being initialized. */
  private static final class ComKeeper implements Runnable {
    private final MethodHandle coInitialize;
    private final java.util.concurrent.CountDownLatch joined =
        new java.util.concurrent.CountDownLatch(1);

    ComKeeper(MethodHandle coInitialize) {
      this.coInitialize = coInitialize;
    }

    @Override
    public void run() {
      try {
        coInitialize.invoke(MemorySegment.NULL, 0); // COINIT_MULTITHREADED
      } catch (Throwable e) {
        // The calls of the other threads then fail and tell it
      }
      joined.countDown();
      while (true) { // NOSONAR kept for the life of the process
        java.util.concurrent.locks.LockSupport.park();
      }
    }
  }

  private static MethodHandle bind(SymbolLookup lookup, String name, FunctionDescriptor type) {
    return LINKER.downcallHandle(lookup.find(name).orElseThrow(), type);
  }

  public static boolean isAvailable() {
    return FAILURE == null;
  }

  /** Why Media Foundation cannot be used, for the log. */
  public static String unavailableReason() {
    return FAILURE == null ? null : FAILURE.toString();
  }

  public static String version() {
    return "Media Foundation"; // NON-NLS
  }

  static String hex(int hr) {
    return String.format("0x%08X", hr); // NON-NLS
  }

  /** A GUID in the memory layout of Windows, from its usual text. */
  static MemorySegment guid(String text) {
    String hex = text.replace("-", "");
    MemorySegment guid = ARENA.allocate(GUID_BYTES, 4);
    guid.set(I, 0, (int) Long.parseLong(hex.substring(0, 8), 16));
    guid.set(ValueLayout.JAVA_SHORT, 4, (short) Integer.parseInt(hex.substring(8, 12), 16));
    guid.set(ValueLayout.JAVA_SHORT, 6, (short) Integer.parseInt(hex.substring(12, 16), 16));
    for (int i = 0; i < 8; i++) {
      guid.set(
          ValueLayout.JAVA_BYTE,
          8 + i, // NOSONAR an offset below 16
          (byte) Integer.parseInt(hex.substring(16 + 2 * i, 18 + 2 * i), 16));
    }
    return guid;
  }

  /**
   * Calls a method of a COM object.
   *
   * @param slot rank of the method in the table of the interface
   * @param type the result and the arguments, the object first
   * @return the HRESULT: negative for a failure
   */
  static int call(MemorySegment object, int slot, FunctionDescriptor type, Object... arguments)
      throws Throwable {
    MemorySegment table = object.reinterpret(P.byteSize()).get(P, 0);
    MemorySegment method = table.reinterpret((slot + 1) * P.byteSize()).get(P, slot * P.byteSize());
    Object[] all = new Object[arguments.length + 2];
    all[0] = method;
    all[1] = object;
    System.arraycopy(arguments, 0, all, 2, arguments.length);
    return (int) METHODS.computeIfAbsent(type, LINKER::downcallHandle).invokeWithArguments(all);
  }

  /** Releases a COM object; nothing for a null one. */
  static void release(MemorySegment object) {
    if (object != null && !MemorySegment.NULL.equals(object)) {
      try {
        call(object, RELEASE, D_P);
      } catch (Throwable e) {
        // Nothing more can be done with it
      }
    }
  }

  /** The object an out argument received, or the null pointer. */
  static MemorySegment out(MemorySegment pointer) {
    return pointer.get(P, 0);
  }

  /**
   * The video decoders Windows has for a coding of a DICOM video, by their names.
   *
   * @param coding MPEG-2, H.264 or HEVC
   */
  public static List<String> decoders(String coding) {
    if (FAILURE != null) {
      return List.of();
    }
    return switch (coding) {
      case "MPEG-2" -> decoders(VIDEOFORMAT_MPEG2); // NON-NLS
      case "H.264" -> decoders(VIDEOFORMAT_H264); // NON-NLS
      case "HEVC" -> decoders(VIDEOFORMAT_HEVC); // NON-NLS
      default -> List.of();
    };
  }

  /**
   * @param subtype the coding, one of the {@code VIDEOFORMAT_} identifiers
   */
  static List<String> decoders(MemorySegment subtype) {
    return transforms(MFT_CATEGORY_VIDEO_DECODER, MFT_ENUM_ALL, subtype, null);
  }

  /**
   * The name of the H.264 encoder that the writer of video files uses: a software one, as the
   * writer is not given a graphics device.
   *
   * @return null when Windows has none
   */
  public static String encoder() {
    List<String> names =
        transforms(MFT_CATEGORY_VIDEO_ENCODER, MFT_ENUM_SOFTWARE, null, VIDEOFORMAT_H264);
    return names.isEmpty() ? null : names.getFirst();
  }

  /**
   * The names of the transforms of a category that take or give a coding.
   *
   * @param input the coding taken, or null for any
   * @param output the coding given, or null for any
   */
  private static List<String> transforms(
      MemorySegment category, int flags, MemorySegment input, MemorySegment output) {
    List<String> names = new ArrayList<>();
    if (FAILURE != null) {
      return names;
    }
    try (Arena a = Arena.ofConfined()) {
      MemorySegment list = a.allocate(P);
      MemorySegment count = a.allocate(I);
      int hr =
          (int)
              enumTransforms.invoke(
                  category, flags, typeInfo(a, input), typeInfo(a, output), list, count);
      if (hr < 0) {
        return names;
      }
      int found = count.get(I, 0);
      MemorySegment activates = out(list).reinterpret(found * P.byteSize());
      for (int i = 0; i < found; i++) {
        MemorySegment activate = activates.getAtIndex(P, i);
        MemorySegment text = a.allocate(P);
        MemorySegment length = a.allocate(I);
        if (call(activate, GET_ALLOCATED_STRING, D_PPPP, MFT_FRIENDLY_NAME, text, length) >= 0) {
          MemorySegment chars = out(text);
          names.add(
              new String(
                  chars.reinterpret(2L * length.get(I, 0)).toArray(ValueLayout.JAVA_BYTE),
                  StandardCharsets.UTF_16LE));
          taskMemFree.invoke(chars);
        }
        release(activate);
      }
      taskMemFree.invoke(out(list));
    } catch (Throwable e) {
      // The list stays as far as it was read
    }
    return names;
  }

  /** A text for Windows: UTF-16 with its final zero. */
  static MemorySegment wide(Arena arena, String text) {
    return arena.allocateFrom(text, StandardCharsets.UTF_16LE);
  }

  /** MFT_REGISTER_TYPE_INFO of a video coding: the major type then the subtype. */
  private static MemorySegment typeInfo(Arena a, MemorySegment subtype) {
    if (subtype == null) {
      return MemorySegment.NULL;
    }
    MemorySegment info = a.allocate(2 * GUID_BYTES, 4);
    MemorySegment.copy(MEDIATYPE_VIDEO, 0, info, 0, GUID_BYTES);
    MemorySegment.copy(subtype, 0, info, GUID_BYTES, GUID_BYTES);
    return info;
  }
}
