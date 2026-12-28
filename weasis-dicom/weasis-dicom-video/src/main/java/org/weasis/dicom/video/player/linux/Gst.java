/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.player.linux;

import java.lang.foreign.AddressLayout;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The functions of GStreamer that the player calls, bound through the Foreign Function and Memory
 * API: no native code of Weasis is involved. The libraries are the ones installed on the system;
 * when they are missing {@link #isAvailable()} is false and nothing else may be called.
 *
 * <p>GStreamer has no accessor for a few structure members, so four offsets are written here by
 * hand. They belong to the 1.x ABI, which GStreamer keeps stable.
 */
public final class Gst {
  private static final Logger LOGGER = LoggerFactory.getLogger(Gst.class);

  static final ValueLayout.OfInt I = ValueLayout.JAVA_INT;
  static final ValueLayout.OfLong J = ValueLayout.JAVA_LONG;
  static final ValueLayout.OfDouble D = ValueLayout.JAVA_DOUBLE;
  static final AddressLayout P = ValueLayout.ADDRESS;

  // GstState
  static final int STATE_NULL = 1;
  static final int STATE_READY = 2;
  static final int STATE_PAUSED = 3;
  static final int STATE_PLAYING = 4;
  // GstStateChangeReturn
  static final int STATE_CHANGE_FAILURE = 0;
  // GstFormat
  static final int FORMAT_TIME = 3;
  static final int FORMAT_BUFFERS = 4;
  // GstSeekFlags
  static final int SEEK_FLAG_FLUSH = 1;
  static final int SEEK_FLAG_ACCURATE = 2;
  // GstSeekType
  static final int SEEK_TYPE_NONE = 0;
  static final int SEEK_TYPE_SET = 1;
  // GstMessageType
  static final int MESSAGE_ERROR = 2;
  // GstMapFlags
  static final int MAP_READ = 1;

  static final long CLOCK_TIME_NONE = -1L;

  // dlopen flags of glibc
  private static final int RTLD_NOW = 0x2;
  private static final int RTLD_GLOBAL = 0x100;

  /** Offset of {@code pts} in GstBuffer: after the 64 bytes of GstMiniObject and the pool. */
  static final long BUFFER_PTS = 72;

  /** Offset of {@code duration} in GstBuffer: after pts and dts. */
  static final long BUFFER_DURATION = 88;

  /** Offsets of {@code data} and {@code size} in GstMapInfo: after the memory and the flags. */
  static final long MAP_INFO_DATA = 16;

  static final long MAP_INFO_SIZE = 24;
  static final long MAP_INFO_BYTES = 104;

  /** Offset of {@code message} in GError: after the domain and the code. */
  static final long ERROR_MESSAGE = 8;

  private static final Throwable FAILURE;
  private static String version = "";

  static MethodHandle initCheck;
  static MethodHandle versionString;
  static MethodHandle parseLaunch;
  static MethodHandle binGetByName;
  static MethodHandle setState;
  static MethodHandle getState;
  static MethodHandle queryDuration;
  static MethodHandle seek;
  static MethodHandle getBus;
  static MethodHandle busPop;
  static MethodHandle busTimedPop;
  static MethodHandle elementFactoryFind;
  static MethodHandle getStaticPad;
  static MethodHandle padAddProbe;
  static MethodHandle messageParseError;
  static MethodHandle miniObjectUnref;
  static MethodHandle objectUnref;
  static MethodHandle errorFree;
  static MethodHandle free;
  static MethodHandle pullSample;
  static MethodHandle pullPreroll;
  static MethodHandle isEos;
  static MethodHandle sampleGetBuffer;
  static MethodHandle sampleGetCaps;
  static MethodHandle sampleGetSegment;
  static MethodHandle segmentToStreamTime;
  static MethodHandle capsGetStructure;
  static MethodHandle structureGetInt;
  static MethodHandle structureGetFraction;
  static MethodHandle bufferMap;
  static MethodHandle bufferUnmap;
  static MethodHandle eventNewStep;
  static MethodHandle sendEvent;
  static MethodHandle appSrcPush;
  static MethodHandle appSrcEnd;
  static MethodHandle bufferNewAllocate;
  static MethodHandle bufferFill;
  static MethodHandle objectGetInt;
  static MethodHandle objectSetInt;
  static MethodHandle objectSetDouble;

  static {
    Throwable failure = null;
    try {
      Arena arena = Arena.global();
      Linker linker = Linker.nativeLinker();
      preferGccUnwinder(linker);
      SymbolLookup lookup =
          SymbolLookup.libraryLookup("libgstreamer-1.0.so.0", arena) // NON-NLS
              .or(SymbolLookup.libraryLookup("libgstapp-1.0.so.0", arena)) // NON-NLS
              .or(SymbolLookup.libraryLookup("libgobject-2.0.so.0", arena)) // NON-NLS
              .or(SymbolLookup.libraryLookup("libglib-2.0.so.0", arena)); // NON-NLS
      Binder b = new Binder(linker, lookup);
      initCheck = b.bind("gst_init_check", I, P, P, P); // NON-NLS
      versionString = b.bind("gst_version_string", P); // NON-NLS
      parseLaunch = b.bind("gst_parse_launch", P, P, P); // NON-NLS
      binGetByName = b.bind("gst_bin_get_by_name", P, P, P); // NON-NLS
      setState = b.bind("gst_element_set_state", I, P, I); // NON-NLS
      getState = b.bind("gst_element_get_state", I, P, P, P, J); // NON-NLS
      queryDuration = b.bind("gst_element_query_duration", I, P, I, P); // NON-NLS
      seek = b.bind("gst_element_seek", I, P, D, I, I, I, J, I, J); // NON-NLS
      getBus = b.bind("gst_element_get_bus", P, P); // NON-NLS
      busPop = b.bind("gst_bus_pop_filtered", P, P, I); // NON-NLS
      busTimedPop = b.bind("gst_bus_timed_pop_filtered", P, P, J, I); // NON-NLS
      elementFactoryFind = b.bind("gst_element_factory_find", P, P); // NON-NLS
      getStaticPad = b.bind("gst_element_get_static_pad", P, P, P); // NON-NLS
      padAddProbe = b.bind("gst_pad_add_probe", J, P, I, P, P, P); // NON-NLS
      messageParseError = b.bind("gst_message_parse_error", null, P, P, P); // NON-NLS
      miniObjectUnref = b.bind("gst_mini_object_unref", null, P); // NON-NLS
      objectUnref = b.bind("gst_object_unref", null, P); // NON-NLS
      errorFree = b.bind("g_error_free", null, P); // NON-NLS
      free = b.bind("g_free", null, P); // NON-NLS
      pullSample = b.bind("gst_app_sink_try_pull_sample", P, P, J); // NON-NLS
      pullPreroll = b.bind("gst_app_sink_try_pull_preroll", P, P, J); // NON-NLS
      isEos = b.bind("gst_app_sink_is_eos", I, P); // NON-NLS
      sampleGetBuffer = b.bind("gst_sample_get_buffer", P, P); // NON-NLS
      sampleGetCaps = b.bind("gst_sample_get_caps", P, P); // NON-NLS
      sampleGetSegment = b.bind("gst_sample_get_segment", P, P); // NON-NLS
      segmentToStreamTime = b.bind("gst_segment_to_stream_time", J, P, I, J); // NON-NLS
      capsGetStructure = b.bind("gst_caps_get_structure", P, P, I); // NON-NLS
      structureGetInt = b.bind("gst_structure_get_int", I, P, P, P); // NON-NLS
      structureGetFraction = b.bind("gst_structure_get_fraction", I, P, P, P, P); // NON-NLS
      bufferMap = b.bind("gst_buffer_map", I, P, P, I); // NON-NLS
      bufferUnmap = b.bind("gst_buffer_unmap", null, P, P); // NON-NLS
      appSrcPush = b.bind("gst_app_src_push_buffer", I, P, P); // NON-NLS
      appSrcEnd = b.bind("gst_app_src_end_of_stream", I, P); // NON-NLS
      bufferNewAllocate = b.bind("gst_buffer_new_allocate", P, P, J, P); // NON-NLS
      bufferFill = b.bind("gst_buffer_fill", J, P, J, P, J); // NON-NLS
      eventNewStep = b.bind("gst_event_new_step", P, I, J, D, I, I); // NON-NLS
      sendEvent = b.bind("gst_element_send_event", I, P, P); // NON-NLS
      // g_object_get and g_object_set take a list of names and values ended by NULL
      objectGetInt = b.bindVariadic("g_object_get", 1, P, P, P, P); // NON-NLS
      objectSetInt = b.bindVariadic("g_object_set", 1, P, P, I, P); // NON-NLS
      objectSetDouble = b.bindVariadic("g_object_set", 1, P, P, D, P); // NON-NLS

      try (Arena a = Arena.ofConfined()) {
        MemorySegment error = a.allocate(P);
        int ok = (int) initCheck.invoke(MemorySegment.NULL, MemorySegment.NULL, error);
        if (ok == 0) {
          throw new IllegalStateException("gst_init_check: " + takeError(error.get(P, 0)));
        }
      }
      version = string((MemorySegment) versionString.invoke());
    } catch (Throwable e) {
      failure = e;
    }
    FAILURE = failure;
  }

  private Gst() {}

  /**
   * Puts libgcc_s in the global scope of the process before GStreamer is loaded. On several
   * distributions GStreamer is linked with libunwind, which has functions of the same names as the
   * ones of libgcc_s that carry a C++ exception. In this process each library is loaded with a
   * scope of its own, so a C++ library that GStreamer uses could raise an exception with the
   * functions of one and go on with the functions of the other, which ends the whole program (seen
   * with OpenAL and with libproxy on Ubuntu 22.04 and 24.04). The global scope is searched first:
   * with libgcc_s there, every library takes its functions.
   */
  private static void preferGccUnwinder(Linker linker) {
    try (Arena a = Arena.ofConfined()) {
      MethodHandle dlopen =
          linker.downcallHandle(
              linker.defaultLookup().find("dlopen").orElseThrow(), // NON-NLS
              FunctionDescriptor.of(P, P, I));
      MemorySegment handle =
          (MemorySegment)
              dlopen.invoke(a.allocateFrom("libgcc_s.so.1"), RTLD_NOW | RTLD_GLOBAL); // NON-NLS
      if (MemorySegment.NULL.equals(handle)) {
        LOGGER.warn("libgcc_s could not be loaded before GStreamer");
      }
    } catch (Throwable e) {
      LOGGER.warn("libgcc_s could not be loaded before GStreamer", e);
    }
  }

  public static boolean isAvailable() {
    return FAILURE == null;
  }

  /** Why GStreamer cannot be used, for the log. */
  public static String unavailableReason() {
    return FAILURE == null ? null : FAILURE.toString();
  }

  public static String version() {
    return version;
  }

  /** Whether the framework has an element of this name: a decoder, a demuxer. */
  public static boolean hasElement(String name) {
    if (FAILURE != null) {
      return false;
    }
    try (Arena a = Arena.ofConfined()) {
      MemorySegment factory = (MemorySegment) elementFactoryFind.invoke(a.allocateFrom(name));
      if (MemorySegment.NULL.equals(factory)) {
        return false;
      }
      objectUnref.invoke(factory);
      return true;
    } catch (Throwable e) {
      return false;
    }
  }

  static String string(MemorySegment pointer) {
    return MemorySegment.NULL.equals(pointer)
        ? null
        : pointer.reinterpret(Long.MAX_VALUE).getString(0);
  }

  /** Reads the message of a GError and frees it. */
  static String takeError(MemorySegment error) throws Throwable {
    if (MemorySegment.NULL.equals(error)) {
      return null;
    }
    String message = string(error.reinterpret(16).get(P, ERROR_MESSAGE));
    errorFree.invoke(error);
    return message;
  }

  private record Binder(Linker linker, SymbolLookup lookup) {
    /** A function without result whose arguments after the first {@code fixed} are variadic. */
    MethodHandle bindVariadic(String name, int fixed, MemoryLayout... args) {
      return linker.downcallHandle(
          lookup.find(name).orElseThrow(() -> new UnsatisfiedLinkError(name)),
          FunctionDescriptor.ofVoid(args),
          Linker.Option.firstVariadicArg(fixed));
    }

    MethodHandle bind(String name, MemoryLayout result, MemoryLayout... args) {
      FunctionDescriptor descriptor =
          result == null ? FunctionDescriptor.ofVoid(args) : FunctionDescriptor.of(result, args);
      return linker.downcallHandle(
          lookup.find(name).orElseThrow(() -> new UnsatisfiedLinkError(name)), descriptor);
    }
  }
}
