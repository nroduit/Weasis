/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.player.macosx;

import java.lang.foreign.AddressLayout;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The functions of macOS that the player calls, bound through the Foreign Function and Memory API:
 * the Objective-C runtime, by which the objects of AVFoundation are sent their messages, and the C
 * functions of Core Media and Core Video. No native code of Weasis is involved. Off macOS {@link
 * #isAvailable()} is false and nothing else may be called.
 *
 * <p>No message whose result is a structure is sent: the runtime has a different entry for them on
 * each processor. Such values are read through a C function or a boxed value instead.
 */
public final class Av {
  static final ValueLayout.OfInt I = ValueLayout.JAVA_INT;
  static final ValueLayout.OfLong J = ValueLayout.JAVA_LONG;
  static final ValueLayout.OfFloat F = ValueLayout.JAVA_FLOAT;
  static final ValueLayout.OfBoolean Z = ValueLayout.JAVA_BOOLEAN;
  static final AddressLayout P = ValueLayout.ADDRESS;

  /** CMTime: a count of units, the units in a second, flags and an epoch. */
  static final StructLayout CMTIME =
      MemoryLayout.structLayout(
          J.withName("value"), I.withName("timescale"), I.withName("flags"), J.withName("epoch"));

  /** CMTimeRange: where it starts and how long it is. */
  static final StructLayout CMTIMERANGE =
      MemoryLayout.structLayout(CMTIME.withName("start"), CMTIME.withName("duration"));

  static final int CMTIME_VALID = 1;
  static final int CMTIME_POSITIVE_INFINITY = 1 << 2;

  /** The flags of an infinite or indefinite time. */
  static final int CMTIME_NOT_A_NUMBER = 1 << 2 | 1 << 3 | 1 << 4;

  /** kCVPixelFormatType_32BGRA: the letters BGRA. */
  static final int PIXEL_FORMAT_BGRA = 0x42475241;

  /** kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange: the letters 420v. */
  static final int PIXEL_FORMAT_NV12 = 0x34323076;

  /** kCVPixelBufferLock_ReadOnly. */
  static final long LOCK_READ_ONLY = 1;

  /** kCVAttachmentMode_ShouldPropagate. */
  static final int ATTACHMENT_PROPAGATES = 1;

  // AVAssetReaderStatus
  static final long READER_FAILED = 3;

  // AVAssetWriterStatus
  static final long WRITER_WRITING = 1;
  static final long WRITER_COMPLETED = 2;

  /** A block that is not copied: BLOCK_IS_GLOBAL. */
  private static final int BLOCK_GLOBAL = 1 << 28;

  static final FunctionDescriptor ID = FunctionDescriptor.of(P, P, P);
  static final FunctionDescriptor ID_P = FunctionDescriptor.of(P, P, P, P);
  static final FunctionDescriptor ID_PP = FunctionDescriptor.of(P, P, P, P, P);
  static final FunctionDescriptor ID_I = FunctionDescriptor.of(P, P, P, I);
  static final FunctionDescriptor LONG = FunctionDescriptor.of(J, P, P);
  static final FunctionDescriptor FLOAT = FunctionDescriptor.of(F, P, P);
  static final FunctionDescriptor BOOL = FunctionDescriptor.of(Z, P, P);
  static final FunctionDescriptor BOOL_P = FunctionDescriptor.of(Z, P, P, P);
  static final FunctionDescriptor VOID = FunctionDescriptor.ofVoid(P, P);
  static final FunctionDescriptor VOID_P = FunctionDescriptor.ofVoid(P, P, P);
  static final FunctionDescriptor VOID_PP = FunctionDescriptor.ofVoid(P, P, P, P);
  static final FunctionDescriptor VOID_PL = FunctionDescriptor.ofVoid(P, P, P, J);
  static final FunctionDescriptor VOID_RANGE = FunctionDescriptor.ofVoid(P, P, CMTIMERANGE);
  static final FunctionDescriptor VOID_TIME = FunctionDescriptor.ofVoid(P, P, CMTIME);
  static final FunctionDescriptor VOID_Z = FunctionDescriptor.ofVoid(P, P, Z);
  static final FunctionDescriptor VOID_I = FunctionDescriptor.ofVoid(P, P, I);
  static final FunctionDescriptor ID_PPP = FunctionDescriptor.of(P, P, P, P, P, P);
  static final FunctionDescriptor ID_J = FunctionDescriptor.of(P, P, P, J);
  static final FunctionDescriptor ID_Z = FunctionDescriptor.of(P, P, P, Z);
  static final FunctionDescriptor ID_PJ = FunctionDescriptor.of(P, P, P, P, J);
  static final FunctionDescriptor VOID_J = FunctionDescriptor.ofVoid(P, P, J);
  static final FunctionDescriptor BOOL_PP = FunctionDescriptor.of(Z, P, P, P, P);
  static final FunctionDescriptor BOOL_P_TIME = FunctionDescriptor.of(Z, P, P, P, CMTIME);

  private static final Arena ARENA = Arena.global();
  private static final Linker LINKER = Linker.nativeLinker();
  private static final Map<FunctionDescriptor, MethodHandle> SENDS = new ConcurrentHashMap<>();
  private static final Map<String, MemorySegment> SELECTORS = new ConcurrentHashMap<>();
  private static final Throwable FAILURE;

  /** What this system answers of what each feature asks of it, see {@link #answers}. */
  private static final boolean PLAYS;

  private static final boolean ENCODES;
  private static final boolean CUTS;
  private static final boolean STREAMS;

  private static SymbolLookup avFoundation;
  private static SymbolLookup coreMedia;
  private static SymbolLookup coreVideo;
  private static MemorySegment msgSend;
  private static MethodHandle getClass;
  private static MethodHandle registerName;
  static MethodHandle allocateClass;
  static MethodHandle addMethod;
  static MethodHandle registerClass;
  static MethodHandle queueCreate;
  static MethodHandle poolPush;
  static MethodHandle poolPop;
  static MethodHandle cfRelease;
  static MethodHandle sampleImageBuffer;
  static MethodHandle samplePresentationTime;
  static MethodHandle sampleDuration;
  static MethodHandle sampleFormat;
  static MethodHandle audioDescription;
  static MethodHandle sampleData;
  static MethodHandle blockLength;
  static MethodHandle blockCopy;
  static MethodHandle pixelLock;
  static MethodHandle pixelUnlock;
  static MethodHandle pixelBaseAddress;
  static MethodHandle pixelBytesPerRow;
  static MethodHandle pixelWidth;
  static MethodHandle pixelHeight;
  static MethodHandle pixelCreate;
  static MethodHandle pixelPlaneAddress;
  static MethodHandle pixelPlaneBytesPerRow;
  static MethodHandle bufferSetAttachment;
  static MethodHandle sampleDecodeTime;
  static MethodHandle sampleCount;
  static MethodHandle sampleAttachments;
  static MethodHandle sampleTimings;
  static MethodHandle sampleRetimed;

  /** A block that does nothing, for the messages that tell their end to one. */
  static MemorySegment emptyBlock;

  /** The key of the pixel format in the settings of an output: a text object of Core Video. */
  static MemorySegment pixelFormatKey;

  static {
    Throwable failure = null;
    try {
      // The frameworks are in the shared cache of the system: they are opened by their path
      // even though no file is there
      SymbolLookup objc = SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", ARENA); // NON-NLS
      SymbolLookup foundation = framework("CoreFoundation"); // NON-NLS
      framework("Foundation"); // NON-NLS
      SymbolLookup media = framework("CoreMedia"); // NON-NLS
      SymbolLookup video = framework("CoreVideo"); // NON-NLS
      avFoundation = framework("AVFoundation"); // NON-NLS
      coreMedia = media;
      coreVideo = video;

      msgSend = objc.find("objc_msgSend").orElseThrow(); // NON-NLS
      getClass = bind(objc, "objc_getClass", FunctionDescriptor.of(P, P)); // NON-NLS
      registerName = bind(objc, "sel_registerName", FunctionDescriptor.of(P, P)); // NON-NLS
      poolPush = bind(objc, "objc_autoreleasePoolPush", FunctionDescriptor.of(P)); // NON-NLS
      poolPop = bind(objc, "objc_autoreleasePoolPop", FunctionDescriptor.ofVoid(P)); // NON-NLS
      cfRelease = bind(foundation, "CFRelease", FunctionDescriptor.ofVoid(P)); // NON-NLS
      sampleImageBuffer =
          bind(media, "CMSampleBufferGetImageBuffer", FunctionDescriptor.of(P, P)); // NON-NLS
      samplePresentationTime =
          bind(
              media,
              "CMSampleBufferGetPresentationTimeStamp", // NON-NLS
              FunctionDescriptor.of(CMTIME, P));
      sampleDuration =
          bind(media, "CMSampleBufferGetDuration", FunctionDescriptor.of(CMTIME, P)); // NON-NLS
      sampleFormat =
          bind(media, "CMSampleBufferGetFormatDescription", FunctionDescriptor.of(P, P)); // NON-NLS
      audioDescription =
          bind(
              media,
              "CMAudioFormatDescriptionGetStreamBasicDescription", // NON-NLS
              FunctionDescriptor.of(P, P));
      sampleData =
          bind(media, "CMSampleBufferGetDataBuffer", FunctionDescriptor.of(P, P)); // NON-NLS
      blockLength =
          bind(media, "CMBlockBufferGetDataLength", FunctionDescriptor.of(J, P)); // NON-NLS
      blockCopy =
          bind(
              media, "CMBlockBufferCopyDataBytes", FunctionDescriptor.of(I, P, J, J, P)); // NON-NLS
      pixelLock =
          bind(video, "CVPixelBufferLockBaseAddress", FunctionDescriptor.of(I, P, J)); // NON-NLS
      pixelUnlock =
          bind(video, "CVPixelBufferUnlockBaseAddress", FunctionDescriptor.of(I, P, J)); // NON-NLS
      pixelBaseAddress =
          bind(video, "CVPixelBufferGetBaseAddress", FunctionDescriptor.of(P, P)); // NON-NLS
      pixelBytesPerRow =
          bind(video, "CVPixelBufferGetBytesPerRow", FunctionDescriptor.of(J, P)); // NON-NLS
      pixelWidth = bind(video, "CVPixelBufferGetWidth", FunctionDescriptor.of(J, P)); // NON-NLS
      pixelHeight = bind(video, "CVPixelBufferGetHeight", FunctionDescriptor.of(J, P)); // NON-NLS
      // The symbol is a variable that holds the text object
      pixelFormatKey =
          video
              .find("kCVPixelBufferPixelFormatTypeKey") // NON-NLS
              .orElseThrow()
              .reinterpret(P.byteSize())
              .get(P, 0);
      if (MemorySegment.NULL.equals(type("AVAssetReader"))) { // NON-NLS
        throw new IllegalStateException("no AVAssetReader"); // NON-NLS
      }
    } catch (Throwable e) {
      failure = e;
    }
    FAILURE = failure;
    // What came after the player is bound apart: a system that lacks a piece of it still plays
    boolean writes = false;
    boolean streams = false;
    if (failure == null) {
      try {
        SymbolLookup objc =
            SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", ARENA); // NON-NLS
        SymbolLookup media = coreMedia;
        SymbolLookup video = coreVideo;
        pixelCreate =
            bind(
                video,
                "CVPixelBufferCreate",
                FunctionDescriptor.of(I, P, J, J, I, P, P)); // NON-NLS
        pixelPlaneAddress =
            bind(
                video,
                "CVPixelBufferGetBaseAddressOfPlane", // NON-NLS
                FunctionDescriptor.of(P, P, J));
        pixelPlaneBytesPerRow =
            bind(
                video,
                "CVPixelBufferGetBytesPerRowOfPlane", // NON-NLS
                FunctionDescriptor.of(J, P, J));
        bufferSetAttachment =
            bind(video, "CVBufferSetAttachment", FunctionDescriptor.ofVoid(P, P, P, I)); // NON-NLS
        sampleDecodeTime =
            bind(
                media,
                "CMSampleBufferGetDecodeTimeStamp",
                FunctionDescriptor.of(CMTIME, P)); // NON-NLS
        sampleCount =
            bind(media, "CMSampleBufferGetNumSamples", FunctionDescriptor.of(J, P)); // NON-NLS
        sampleAttachments =
            bind(
                media,
                "CMSampleBufferGetSampleAttachmentsArray", // NON-NLS
                FunctionDescriptor.of(P, P, Z));
        sampleTimings =
            bind(
                media,
                "CMSampleBufferGetSampleTimingInfoArray", // NON-NLS
                FunctionDescriptor.of(I, P, J, P, P));
        sampleRetimed =
            bind(
                media,
                "CMSampleBufferCreateCopyWithNewTiming", // NON-NLS
                FunctionDescriptor.of(I, P, P, J, P, P));
        emptyBlock = block(objc);
        writes = true;
      } catch (Throwable e) {
        // No encoder and no clip
      }
      try {
        SymbolLookup objc =
            SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", ARENA); // NON-NLS
        allocateClass =
            bind(objc, "objc_allocateClassPair", FunctionDescriptor.of(P, P, P, J)); // NON-NLS
        addMethod = bind(objc, "class_addMethod", FunctionDescriptor.of(Z, P, P, P, P)); // NON-NLS
        registerClass =
            bind(objc, "objc_registerClassPair", FunctionDescriptor.ofVoid(P)); // NON-NLS
        queueCreate =
            LINKER.downcallHandle(
                LINKER.defaultLookup().find("dispatch_queue_create").orElseThrow(), // NON-NLS
                FunctionDescriptor.of(P, P, P));
        streams = true;
      } catch (Throwable e) {
        // A video on its server is downloaded
      }
    }
    boolean plays = failure == null && answersPlayer();
    PLAYS = plays;
    ENCODES = plays && writes && !without("encoder") && answersWriter() && answersEncoder();
    CUTS = plays && writes && !without("clips") && answersWriter() && answersClips();
    STREAMS = plays && streams && !without("addresses") && answersResources();
  }

  private Av() {}

  private static SymbolLookup framework(String name) {
    return SymbolLookup.libraryLookup(
        "/System/Library/Frameworks/" + name + ".framework/" + name, ARENA); // NON-NLS
  }

  private static MethodHandle bind(SymbolLookup lookup, String name, FunctionDescriptor type) {
    return LINKER.downcallHandle(lookup.find(name).orElseThrow(), type);
  }

  /**
   * A block of Objective-C that takes no argument and does nothing. It is a constant of the
   * program, as the ones a compiler makes for a block that captures nothing: the runtime neither
   * copies nor frees it.
   */
  private static MemorySegment block(SymbolLookup objc) throws ReflectiveOperationException {
    MemorySegment invoke =
        LINKER.upcallStub(
            MethodHandles.lookup()
                .findStatic(
                    Av.class, "nothing", MethodType.methodType(void.class, MemorySegment.class)),
            FunctionDescriptor.ofVoid(P),
            ARENA);
    // Its class, its flags, the function it calls, then what describes it: its size
    MemorySegment descriptor = ARENA.allocate(16, 8);
    descriptor.set(J, 8, 32);
    MemorySegment literal = ARENA.allocate(32, 8);
    literal.set(
        P,
        0,
        objc.find("_NSConcreteGlobalBlock") // NON-NLS
            .or(() -> LINKER.defaultLookup().find("_NSConcreteGlobalBlock")) // NON-NLS
            .orElseThrow());
    literal.set(I, 8, BLOCK_GLOBAL);
    literal.set(P, 16, invoke);
    literal.set(P, 24, descriptor);
    return literal;
  }

  @SuppressWarnings("unused") // called from native code
  private static void nothing(MemorySegment block) {
    // The end of the work is read from the state of its object
  }

  /**
   * Whether the objects of a class answer every one of these messages. A message that an object
   * does not know ends the program, and the framework drops in a later system what it deprecated in
   * an earlier one: each feature asks here, once, for all that it sends, and is left out on a
   * system that lacks a part of it.
   *
   * @param name the class; a message that begins with {@code +} is one of the class itself
   */
  private static boolean answers(String name, String... messages) {
    try {
      MemorySegment type = type(name);
      if (MemorySegment.NULL.equals(type)) {
        return false;
      }
      for (String message : messages) {
        boolean ofClass = message.startsWith("+");
        MemorySegment selector = selector(ofClass ? message.substring(1) : message);
        if (!(boolean)
            send(
                BOOL_P,
                type,
                ofClass ? "respondsToSelector:" : "instancesRespondToSelector:", // NON-NLS
                selector)) {
          return false;
        }
      }
      return true;
    } catch (Throwable e) {
      return false;
    }
  }

  /**
   * Whether a feature is left out by {@code -Dweasis.video.macos.without=}, a list of {@code
   * encoder}, {@code clips} and {@code addresses}: for a system on which one of them misbehaves,
   * which then does what a system without it does.
   */
  private static boolean without(String feature) {
    String list = System.getProperty("weasis.video.macos.without", ""); // NON-NLS
    return java.util.Arrays.stream(list.split(",")).map(String::strip).anyMatch(feature::equals);
  }

  /** Whether the constants of these names are there. */
  private static boolean has(String... names) {
    try {
      for (String name : names) {
        value(name);
      }
      return true;
    } catch (RuntimeException e) {
      return false;
    }
  }

  private static boolean answersPlayer() {
    return answers("AVURLAsset", "+URLAssetWithURL:options:", "tracksWithMediaType:", "duration")
        && answers("AVAssetTrack", "nominalFrameRate")
        && answers(
            "AVAssetReader",
            "initWithAsset:error:",
            "canAddOutput:",
            "addOutput:",
            "setTimeRange:",
            "startReading",
            "cancelReading",
            "status")
        && answers(
            "AVAssetReaderTrackOutput", "initWithTrack:outputSettings:", "copyNextSampleBuffer");
  }

  private static boolean answersWriter() {
    return answers(
            "AVAssetWriter",
            "initWithURL:fileType:error:",
            "setShouldOptimizeForNetworkUse:",
            "canApplyOutputSettings:forMediaType:",
            "canAddInput:",
            "addInput:",
            "startWriting",
            "startSessionAtSourceTime:",
            "endSessionAtSourceTime:",
            "finishWritingWithCompletionHandler:",
            "cancelWriting",
            "status",
            "error")
        && answers(
            "AVAssetWriterInput",
            "setExpectsMediaDataInRealTime:",
            "isReadyForMoreMediaData",
            "markAsFinished")
        && has("AVFileTypeMPEG4");
  }

  private static boolean answersEncoder() {
    return answers("AVAssetWriterInput", "initWithMediaType:outputSettings:", "setMediaTimeScale:")
        && answers(
            "AVAssetWriterInputPixelBufferAdaptor",
            "initWithAssetWriterInput:sourcePixelBufferAttributes:",
            "appendPixelBuffer:withPresentationTime:")
        && has(
            "AVVideoCodecTypeH264",
            "AVVideoProfileLevelH264HighAutoLevel",
            "AVVideoColorPrimaries_ITU_R_709_2",
            "AVVideoTransferFunction_ITU_R_709_2",
            "AVVideoYCbCrMatrix_ITU_R_709_2",
            "kCVImageBufferYCbCrMatrixKey",
            "kCVImageBufferYCbCrMatrix_ITU_R_709_2",
            "kCVImageBufferColorPrimariesKey",
            "kCVImageBufferColorPrimaries_ITU_R_709_2",
            "kCVImageBufferTransferFunctionKey",
            "kCVImageBufferTransferFunction_ITU_R_709_2");
  }

  private static boolean answersClips() {
    return answers(
            "AVAssetWriterInput",
            "initWithMediaType:outputSettings:sourceFormatHint:",
            "appendSampleBuffer:")
        && answers("AVAssetTrack", "formatDescriptions", "segments")
        && answers("AVAssetTrackSegment", "isEmpty", "timeMapping")
        && answers("AVAssetReaderTrackOutput", "setAlwaysCopiesSampleData:")
        && has("kCMSampleAttachmentKey_NotSync");
  }

  private static boolean answersResources() {
    return answers("AVURLAsset", "resourceLoader")
        && answers("AVAssetResourceLoader", "setDelegate:queue:")
        && answers(
            "AVAssetResourceLoadingRequest",
            "contentInformationRequest",
            "dataRequest",
            "isCancelled",
            "finishLoading",
            "finishLoadingWithError:")
        && answers(
            "AVAssetResourceLoadingContentInformationRequest",
            "setContentType:",
            "setContentLength:",
            "setByteRangeAccessSupported:")
        && answers(
            "AVAssetResourceLoadingDataRequest",
            "requestedOffset",
            "requestedLength",
            "requestsAllDataToEndOfResource",
            "respondWithData:");
  }

  public static boolean isAvailable() {
    return PLAYS;
  }

  /** Whether this system writes MP4 files with its H.264 encoder. */
  public static boolean encodes() {
    return ENCODES;
  }

  /** Whether this system cuts a clip out of an MP4 video without decoding it. */
  public static boolean cutsClips() {
    return CUTS;
  }

  /** Whether this system reads a video at an address, by pieces. */
  public static boolean readsAddresses() {
    return STREAMS;
  }

  /** Why AVFoundation cannot be used, for the log. */
  public static String unavailableReason() {
    if (FAILURE != null) {
      return FAILURE.toString();
    }
    return PLAYS ? null : "this macOS lacks a part of the asset reader"; // NON-NLS
  }

  public static String version() {
    return "AVFoundation"; // NON-NLS
  }

  /** The class of this name, or the null pointer. */
  static MemorySegment type(String name) throws Throwable {
    try (Arena a = Arena.ofConfined()) {
      return (MemorySegment) getClass.invoke(a.allocateFrom(name));
    }
  }

  private static MemorySegment selector(String name) {
    return SELECTORS.computeIfAbsent(
        name,
        text -> {
          try (Arena a = Arena.ofConfined()) {
            return (MemorySegment) registerName.invoke(a.allocateFrom(text));
          } catch (Throwable e) {
            throw new IllegalStateException(e);
          }
        });
  }

  /**
   * Sends a message to an object or a class.
   *
   * @param type the result, then the receiver and the selector, then the arguments
   * @param message the name of the message, with its colons
   */
  static Object send(
      FunctionDescriptor type, MemorySegment receiver, String message, Object... arguments)
      throws Throwable {
    Object[] all = new Object[arguments.length + 2];
    all[0] = receiver;
    all[1] = selector(message);
    System.arraycopy(arguments, 0, all, 2, arguments.length);
    return SENDS
        .computeIfAbsent(type, descriptor -> LINKER.downcallHandle(msgSend, descriptor))
        .invokeWithArguments(all);
  }

  /** A message whose result is an object. */
  static MemorySegment object(
      FunctionDescriptor type, MemorySegment receiver, String message, Object... arguments)
      throws Throwable {
    return (MemorySegment) send(type, receiver, message, arguments);
  }

  /**
   * A class of Objective-C made here, whose objects answer messages by methods of Java: what a
   * delegate of the framework is. The class lasts as long as the program.
   *
   * @param name the name of the class, which no other class has
   * @param methods for each message, its name with its colons, the types of its result and
   *     arguments as the runtime writes them, the method that answers it and its descriptor
   */
  static MemorySegment newClass(String name, Method... methods) throws Throwable {
    try (Arena a = Arena.ofConfined()) {
      MemorySegment made =
          (MemorySegment) allocateClass.invoke(type("NSObject"), a.allocateFrom(name), 0L);
      if (MemorySegment.NULL.equals(made)) {
        throw new IllegalStateException("no class " + name); // NON-NLS
      }
      for (Method method : methods) {
        MemorySegment code = LINKER.upcallStub(method.handle(), method.type(), ARENA);
        if (!(boolean)
            addMethod.invoke(
                made, selector(method.message()), code, a.allocateFrom(method.encoding()))) {
          throw new IllegalStateException("no method " + method.message()); // NON-NLS
        }
      }
      registerClass.invoke(made);
      return made;
    }
  }

  /** A method of a class made by {@link #newClass}. */
  record Method(String message, String encoding, MethodHandle handle, FunctionDescriptor type) {}

  /** A text object, released with the pool it was made in. */
  static MemorySegment text(Arena a, String value) throws Throwable {
    return object(
        ID_P, type("NSString"), "stringWithUTF8String:", a.allocateFrom(value)); // NON-NLS
  }

  /**
   * A text constant of AVFoundation, a key of the settings of an output: the variable of this name
   * holds the text object. Where the variable is not found, the text of the name itself, which is
   * the value these keys have.
   */
  static MemorySegment constant(Arena a, String name) throws Throwable {
    var symbol = avFoundation.find(name);
    if (symbol.isPresent()) {
      MemorySegment value = symbol.get().reinterpret(P.byteSize()).get(P, 0);
      if (!MemorySegment.NULL.equals(value)) {
        return value;
      }
    }
    return text(a, name);
  }

  /**
   * A constant of AVFoundation, Core Media or Core Video whose text is not its name: a value of a
   * setting, or a key of the two lower frameworks.
   *
   * @throws IllegalStateException when this system does not have it
   */
  static MemorySegment value(String name) {
    for (SymbolLookup lookup : new SymbolLookup[] {avFoundation, coreMedia, coreVideo}) {
      var symbol = lookup.find(name);
      if (symbol.isPresent()) {
        MemorySegment value = symbol.get().reinterpret(P.byteSize()).get(P, 0);
        if (!MemorySegment.NULL.equals(value)) {
          return value;
        }
      }
    }
    throw new IllegalStateException("no " + name); // NON-NLS
  }

  /** A number object, released with the pool it was made in. */
  static MemorySegment number(long value) throws Throwable {
    return object(ID_J, type("NSNumber"), "numberWithLongLong:", value); // NON-NLS
  }

  /** A truth object. */
  static MemorySegment truth(boolean value) throws Throwable {
    return object(ID_Z, type("NSNumber"), "numberWithBool:", value); // NON-NLS
  }

  /** An empty table of settings, released with the pool it was made in. */
  static MemorySegment table() throws Throwable {
    return object(ID, type("NSMutableDictionary"), "dictionary"); // NON-NLS
  }

  static void put(MemorySegment table, MemorySegment key, MemorySegment value) throws Throwable {
    send(VOID_PP, table, "setObject:forKey:", value, key); // NON-NLS
  }

  /** The address of a file, released with the pool it was made in. */
  static MemorySegment fileUrl(Arena a, java.nio.file.Path file) throws Throwable {
    return object(
        ID_P,
        type("NSURL"), // NON-NLS
        "fileURLWithPath:", // NON-NLS
        text(a, file.toAbsolutePath().toString()));
  }

  /** What an object says of itself, for the log: the text of an error. */
  static String told(MemorySegment object) {
    if (object == null || MemorySegment.NULL.equals(object)) {
      return null;
    }
    try {
      MemorySegment text = object(ID, object(ID, object, "description"), "UTF8String"); // NON-NLS
      return MemorySegment.NULL.equals(text) ? null : text.reinterpret(Long.MAX_VALUE).getString(0);
    } catch (Throwable e) {
      return null;
    }
  }

  /** A time of the framework, to give with a message; times are counted in nanoseconds. */
  static MemorySegment time(Arena a, long nanos) {
    MemorySegment time = a.allocate(CMTIME);
    setTime(time, nanos);
    return time;
  }

  /** A time range from a time in nanoseconds up to the end of the video. */
  static MemorySegment rangeFrom(Arena a, long from) {
    MemorySegment range = a.allocate(CMTIMERANGE);
    setTime(range.asSlice(0, CMTIME.byteSize()), from);
    range.set(I, CMTIME.byteSize() + 8, 1);
    range.set(I, CMTIME.byteSize() + 12, CMTIME_VALID | CMTIME_POSITIVE_INFINITY);
    return range;
  }

  static void retain(MemorySegment object) throws Throwable {
    send(ID, object, "retain"); // NON-NLS
  }

  /** Releases an object; nothing for a null one. */
  static void release(MemorySegment object) {
    if (object != null && !MemorySegment.NULL.equals(object)) {
      try {
        send(VOID, object, "release"); // NON-NLS
      } catch (Throwable e) {
        // Nothing more can be done with it
      }
    }
  }

  /** Runs what releases objects with a pool of its own: what they leave behind goes with it. */
  static void pooled(Runnable release) {
    MemorySegment pool = MemorySegment.NULL;
    try {
      pool = (MemorySegment) poolPush.invoke();
    } catch (Throwable e) {
      // Without a pool, what is left stays until the thread ends
    }
    try {
      release.run();
    } finally {
      if (!MemorySegment.NULL.equals(pool)) {
        try {
          poolPop.invoke(pool);
        } catch (Throwable e) {
          // As above
        }
      }
    }
  }

  /** Moves a valid time by a number of nanoseconds, in its own unit. */
  static void shift(MemorySegment time, long nanos) {
    int scale = time.get(I, 8);
    int flags = time.get(I, 12);
    if ((flags & CMTIME_VALID) != 0 && (flags & CMTIME_NOT_A_NUMBER) == 0 && scale > 0) {
      time.set(
          J,
          0,
          time.get(J, 0)
              + Math.floorDiv(nanos, 1_000_000_000L) * scale
              + Math.round(Math.floorMod(nanos, 1_000_000_000L) * (scale / 1e9)));
    }
  }

  /** A time in nanoseconds as a CMTime. */
  static void setTime(MemorySegment time, long nanos) {
    time.set(J, 0, nanos);
    time.set(I, 8, 1_000_000_000);
    time.set(I, 12, CMTIME_VALID);
    time.set(J, 16, 0);
  }

  /**
   * A CMTime in nanoseconds.
   *
   * @return -1 when the time is not a number: not set, or infinite
   */
  static long nanos(MemorySegment time) {
    long value = time.get(J, 0);
    int scale = time.get(I, 8);
    int flags = time.get(I, 12);
    if ((flags & CMTIME_VALID) == 0 || (flags & CMTIME_NOT_A_NUMBER) != 0 || scale <= 0) {
      return -1;
    }
    // In two parts: the product of a large count by a billion does not fit
    return Math.floorDiv(value, scale) * 1_000_000_000L
        + Math.floorMod(value, scale) * 1_000_000_000L / scale;
  }
}
