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

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.img.stream.BytesWithImageDescriptor;
import org.dcm4che3.img.stream.ImageDescriptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.net.HttpStatusException;
import org.weasis.core.api.net.HttpStream;
import org.weasis.core.util.StreamUtil;
import org.weasis.dicom.explorer.wado.StreamedSeries;
import org.weasis.dicom.web.BoundaryExtractor;
import org.weasis.dicom.web.MultipartConstants;
import org.weasis.dicom.web.MultipartReader;
import org.weasis.dicom.web.MultipartStreamException;
import org.weasis.dicom.wsi.model.Slide;
import org.weasis.dicom.wsi.model.SlideBuilder;

/**
 * Whole slide instances whose frames are read from a DICOMweb server on demand (WADO-RS {@code
 * /frames}), several at once when they are of one instance.
 *
 * <p>The frames are wanted as they are stored, and no media type gets that from every server: the
 * one that means it for a server makes another one decompress the frame, or transcode it. The first
 * frame of an instance is therefore asked with each in turn until a codestream comes, and the
 * others with the one that brought it. A frame that is native in every answer is stored so. The
 * last resort is the lossy rendering of the server.
 */
public final class DicomWebFrameStore implements FrameStore {
  private static final Logger LOGGER = LoggerFactory.getLogger(DicomWebFrameStore.class);

  /** What the bytes of a frame are, next to the pixel module of the header. */
  enum Kind {
    STORED,
    /** Decompressed by the server, which brings the colors to RGB. */
    DECOMPRESSED,
    /** Rendered by the server as a JPEG image. */
    RENDERED
  }

  /** One way to ask for a frame. */
  private record Request(String accept, boolean rendered) {}

  private static Request multipart(String type, String transferSyntax) {
    return new Request(
        "%s; type=\"%s\"; transfer-syntax=%s" // NON-NLS
            .formatted(MultipartConstants.MULTIPART_RELATED, type, transferSyntax),
        false);
  }

  private static final String CONTENT_TYPE = "Content-Type"; // NON-NLS

  /** As stored for most servers, but decompressed by dcm4chee. */
  private static final Request ANY_SYNTAX = multipart("application/octet-stream", "*"); // NON-NLS

  /** As stored for dcm4chee, but transcoded by Orthanc. */
  private static final Request ANY_TYPE = new Request("*/*", false);

  private static final Request RENDERED = new Request("image/jpeg", true); // NON-NLS

  /** For the servers that refuse both, from the syntaxes the slides are the most often in. */
  private static final List<Request> NAMED_SYNTAXES =
      List.of(
          multipart("image/jpeg", UID.JPEGBaseline8Bit), // NON-NLS
          multipart("image/jp2", UID.JPEG2000), // NON-NLS
          multipart("image/jp2", UID.JPEG2000Lossless), // NON-NLS
          multipart("image/jxl", UID.JPEGXL), // NON-NLS
          multipart("application/octet-stream", UID.ExplicitVRLittleEndian), // NON-NLS
          RENDERED);

  private static final Pattern TRANSFER_SYNTAX =
      Pattern.compile("transfer-syntax\\s*=\\s*\"?([0-9.]+)", Pattern.CASE_INSENSITIVE);
  private static final Pattern PART_TYPE =
      Pattern.compile("^content-type:(.*)$", Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);

  /** How long no list is asked for after a refusal, which a busy server also answers. */
  private static final long LISTS_REFUSED_NANOS = TimeUnit.MINUTES.toNanos(1);

  /** The attributes the pixels are read with. */
  private static final int[] PIXEL_MODULE = {
    Tag.SOPClassUID,
    Tag.SOPInstanceUID,
    Tag.SamplesPerPixel,
    Tag.PhotometricInterpretation,
    Tag.PlanarConfiguration,
    Tag.NumberOfFrames,
    Tag.Rows,
    Tag.Columns,
    Tag.BitsAllocated,
    Tag.BitsStored,
    Tag.HighBit,
    Tag.PixelRepresentation
  };

  /** An instance of the series, with the way its frames are asked for once it is known. */
  private static final class Instance {
    final String uid;
    final ImageDescriptor descriptor;
    final Attributes pixelModule;
    final RequestTimes times = new RequestTimes();
    volatile Request request; // NOSONAR immutable record

    // The descriptors of the frames the server changed, seldom needed
    private ImageDescriptor decompressed;
    private ImageDescriptor rendered;

    Instance(Attributes header) {
      this.uid = header.getString(Tag.SOPInstanceUID);
      this.descriptor = new ImageDescriptor(header);
      this.pixelModule = new Attributes(header, PIXEL_MODULE);
    }

    synchronized ImageDescriptor descriptor(Kind kind) {
      return switch (kind) {
        case STORED -> descriptor;
        case DECOMPRESSED -> {
          if (decompressed == null) {
            decompressed = changed("RGB"); // NON-NLS
          }
          yield decompressed;
        }
        case RENDERED -> {
          if (rendered == null) {
            rendered = changed("YBR_FULL_422"); // NON-NLS
          }
          yield rendered;
        }
      };
    }

    private ImageDescriptor changed(String photometric) {
      Attributes dcm = new Attributes(pixelModule);
      dcm.setString(Tag.PhotometricInterpretation, VR.CS, photometric);
      dcm.setInt(Tag.PlanarConfiguration, VR.US, 0);
      return new ImageDescriptor(dcm);
    }

    long nativeLength() {
      return (long) descriptor.getRows()
          * descriptor.getColumns()
          * descriptor.getSamples()
          * Math.max(1, descriptor.getBitsAllocated() / 8);
    }

    Kind kindOf(String transferSyntax) {
      boolean ybr = descriptor.getPhotometricInterpretation().name().startsWith("YBR"); // NON-NLS
      // Subsampled or transformed colors do not exist in native pixels of three full samples
      boolean full = "YBR_FULL".equals(descriptor.getPhotometricInterpretation().name());
      return RemoteFrame.isNative(transferSyntax) && ybr && !full ? Kind.DECOMPRESSED : Kind.STORED;
    }
  }

  private record Received( // NOSONAR a carrier, never compared
      byte[] bytes, String transferSyntax) {
    boolean isCodestream() {
      return !RemoteFrame.isNative(transferSyntax);
    }
  }

  private interface PartReceiver {
    void received(int frameNumber, Received frame) throws IOException;
  }

  private final StreamedSeries series;
  private final Map<String, Instance> instances = new LinkedHashMap<>();
  private final List<Slide> slides;
  private final FrameFileCache cache;

  /** The way that worked for an instance, tried first for the others. */
  private volatile Request lastRequest = ANY_SYNTAX; // NOSONAR immutable record

  /** When the server refused, or cut, a list of frames last; null when it never did. */
  private volatile Long listsRefused;

  private volatile boolean rendered;

  /**
   * @param series where the frames are
   * @param headers the headers of the instances; the ones of another SOP class are skipped
   * @param cacheParent the folder the frames received are kept in
   * @param cacheSize the most bytes kept there, 0 to keep none
   */
  public DicomWebFrameStore(
      StreamedSeries series, Collection<Attributes> headers, Path cacheParent, long cacheSize) {
    this.series = Objects.requireNonNull(series);
    List<Attributes> slideHeaders = headers.stream().filter(SlideBuilder::isWholeSlide).toList();
    slideHeaders.forEach(h -> instances.put(h.getString(Tag.SOPInstanceUID), new Instance(h)));
    this.slides = SlideBuilder.build(slideHeaders);
    this.cache = slides.isEmpty() ? null : openCache(cacheParent, cacheSize);
  }

  private static FrameFileCache openCache(Path parent, long size) {
    if (size <= 0) {
      return null;
    }
    try {
      return new FrameFileCache(parent, size);
    } catch (IOException e) {
      LOGGER.warn("The tiles received are not kept on the disk", e);
      return null;
    }
  }

  @Override
  public List<Slide> slides() {
    return slides;
  }

  @Override
  public boolean isRemote() {
    return true;
  }

  @Override
  public boolean isRendered() {
    return rendered;
  }

  @Override
  public void close() {
    if (cache != null) {
      cache.close();
    }
  }

  @Override
  public BytesWithImageDescriptor frame(String sopInstanceUID, int frameNumber) throws IOException {
    List<BytesWithImageDescriptor> read = new ArrayList<>(1);
    frames(sopInstanceUID, List.of(frameNumber), (_, frame) -> read.add(frame), ReadTicket.none());
    if (read.isEmpty()) {
      throw new IOException("No frame " + frameNumber + " of " + sopInstanceUID);
    }
    return read.getFirst();
  }

  @Override
  public void frames(
      String sopInstanceUID, List<Integer> frameNumbers, FrameReceiver receiver, ReadTicket ticket)
      throws IOException {
    Instance instance = instances.get(sopInstanceUID);
    if (instance == null) {
      throw new IOException("Unknown instance " + sopInstanceUID);
    }
    List<Integer> left = new ArrayList<>(frameNumbers);
    left.removeIf(number -> readFromCache(instance, number, receiver));
    if (left.isEmpty() || ticket.isCancelled()) {
      return;
    }
    try {
      if (instance.request == null) {
        negotiate(instance, left, receiver, ticket);
      }
      boolean listed = false;
      while (!left.isEmpty() && !ticket.isCancelled()) {
        if (!listed && asksForList(instance, left.size())) {
          listed = true;
          readList(instance, left, receiver, ticket);
        } else {
          readSingle(instance, left, receiver, ticket);
        }
      }
    } catch (IOException e) {
      if (!ticket.isCancelled()) {
        throw e;
      }
    }
  }

  private boolean asksForList(Instance instance, int frames) {
    return frames > 1
        && !instance.request.rendered()
        && !areListsRefused()
        && (instance.times.areListsFaster() || instance.times.tryList(frames));
  }

  private boolean areListsRefused() {
    Long since = listsRefused;
    return since != null && System.nanoTime() - since < LISTS_REFUSED_NANOS;
  }

  private void readList(
      Instance instance, List<Integer> left, FrameReceiver receiver, ReadTicket ticket)
      throws IOException {
    int before = left.size();
    long start = System.nanoTime();
    try {
      request(
          instance,
          instance.request,
          // Out of order, dcm4chee 5.36 answers with the pixels of other frames
          left.stream().sorted().toList(),
          (number, frame) -> {
            left.remove((Integer) number);
            deliver(instance, instance.request, number, frame, receiver);
          },
          ticket);
    } catch (HttpStatusException e) {
      if (isUnavailable(e.getStatusCode())) {
        throw e;
      }
      LOGGER.info("The server refuses a list of frames ({})", e.getStatusCode());
      listsRefused = System.nanoTime();
    } catch (IOException e) {
      // The connection broke: what is left is asked again below, once
      if (ticket.isCancelled()) {
        throw e;
      }
      LOGGER.debug("Reading {} frames of {}", before, instance.uid, e);
      return;
    }
    if (left.isEmpty()) {
      instance.times.add(before, System.nanoTime() - start);
    } else if (!areListsRefused() && !ticket.isCancelled()) {
      LOGGER.info("The server answers {} of {} frames of a list", before - left.size(), before);
      listsRefused = System.nanoTime();
    }
  }

  private void readSingle(
      Instance instance, List<Integer> left, FrameReceiver receiver, ReadTicket ticket)
      throws IOException {
    int number = left.getFirst();
    Request request = instance.request;
    PartReceiver part =
        (n, frame) -> {
          left.remove((Integer) n);
          deliver(instance, request, n, frame, receiver);
        };
    try {
      long start = System.nanoTime();
      request(instance, request, List.of(number), part, ticket);
      instance.times.add(1, System.nanoTime() - start);
    } catch (HttpStatusException e) {
      throw e;
    } catch (IOException e) {
      if (ticket.isCancelled() || !left.contains(number)) {
        throw e;
      }
      request(instance, request, List.of(number), part, ticket);
    }
    if (left.contains(number)) {
      throw new IOException("No frame " + number + " in the answer for " + instance.uid);
    }
  }

  /** Finds how to ask for the frames of the instance, with the first of the frames wanted. */
  private void negotiate(
      Instance instance, List<Integer> left, FrameReceiver receiver, ReadTicket ticket)
      throws IOException {
    // The other readers of the instance wait for the answer rather than look for it as well
    synchronized (instance) { // NOSONAR the instance is the lock of its own request
      if (instance.request != null) {
        return;
      }
      int number = left.getFirst();
      List<Request> open =
          lastRequest == ANY_TYPE ? List.of(ANY_TYPE, ANY_SYNTAX) : List.of(ANY_SYNTAX, ANY_TYPE);
      Request found = null;
      Received frame = null;
      HttpStatusException refusal = null;
      for (Request request : open) {
        try {
          Received received = requestOne(instance, request, number, ticket);
          if (frame == null || received.isCodestream()) {
            frame = received;
            found = request;
          }
          if (received.isCodestream()) {
            break;
          }
        } catch (HttpStatusException e) {
          refusal = notUnavailable(e);
        }
      }
      if (found == null) {
        for (Request request : NAMED_SYNTAXES) {
          try {
            frame = requestOne(instance, request, number, ticket);
            found = request;
            break;
          } catch (HttpStatusException e) {
            refusal = notUnavailable(e);
          }
        }
      } else {
        lastRequest = found;
      }
      if (found == null) {
        throw refusal;
      }
      LOGGER.info(
          "Frames of {} asked as {}{}: {}",
          instance.uid,
          found.accept(),
          found.rendered() ? " (rendered, lossy)" : "", // NON-NLS
          UID.nameOf(frame.transferSyntax()));
      instance.request = found;
      left.removeFirst();
      deliver(instance, found, number, frame, receiver);
    }
  }

  private Received requestOne(Instance instance, Request request, int number, ReadTicket ticket)
      throws IOException {
    Received[] received = new Received[1];
    request(instance, request, List.of(number), (_, frame) -> received[0] = frame, ticket);
    if (received[0] == null) {
      throw new IOException("No frame " + number + " in the answer for " + instance.uid);
    }
    return received[0];
  }

  // The status that says nothing of the way the frame was asked for
  private static boolean isUnavailable(int status) {
    return switch (status) {
      case 401, 403, 404, 408, 410, 429, 502, 503, 504 -> true;
      default -> false;
    };
  }

  private static HttpStatusException notUnavailable(HttpStatusException e)
      throws HttpStatusException {
    if (isUnavailable(e.getStatusCode())) {
      throw e;
    }
    return e;
  }

  private void deliver(
      Instance instance, Request request, int number, Received frame, FrameReceiver receiver) {
    Kind kind = request.rendered() ? Kind.RENDERED : instance.kindOf(frame.transferSyntax());
    if (kind == Kind.RENDERED) {
      rendered = true;
    }
    if (cache != null) {
      cache.put(instance.uid, number, frame.bytes(), frame.transferSyntax(), kind);
    }
    receiver.frameRead(
        number, new RemoteFrame(frame.bytes(), frame.transferSyntax(), instance.descriptor(kind)));
  }

  private boolean readFromCache(Instance instance, int number, FrameReceiver receiver) {
    FrameFileCache.Entry entry = cache == null ? null : cache.entry(instance.uid, number);
    if (entry == null) {
      return false;
    }
    byte[] bytes;
    try {
      bytes = Files.readAllBytes(entry.file());
    } catch (IOException e) {
      LOGGER.debug("Frame {} of {} left the disk", number, instance.uid, e);
      return false;
    }
    receiver.frameRead(
        number, new RemoteFrame(bytes, entry.transferSyntax(), instance.descriptor(entry.kind())));
    return true;
  }

  private void request(
      Instance instance,
      Request request,
      List<Integer> numbers,
      PartReceiver receiver,
      ReadTicket ticket)
      throws IOException {
    String url =
        series.instanceUrl(instance.uid)
            + "/frames/" // NON-NLS
            + numbers.stream().map(String::valueOf).collect(Collectors.joining(","))
            + (request.rendered() ? "/rendered" : ""); // NON-NLS
    HttpStream response = ticket.open(() -> series.get(url, request.accept()));
    try (InputStream in = response.getInputStream()) {
      String contentType =
          Objects.requireNonNullElse(response.getHeaderField(CONTENT_TYPE), "").trim();
      long length = instance.nativeLength();
      if (contentType.toLowerCase(Locale.ROOT).startsWith(MultipartConstants.MULTIPART_RELATED)) {
        readParts(in, contentType, numbers, length, receiver, ticket);
      } else if (numbers.size() == 1) {
        receiver.received(numbers.getFirst(), received(in, contentType, length));
      } else {
        throw new IOException("One answer for several frames: " + contentType);
      }
    } finally {
      ticket.release();
    }
  }

  private static void readParts(
      InputStream in,
      String contentType,
      List<Integer> numbers,
      long nativeLength,
      PartReceiver receiver,
      ReadTicket ticket)
      throws IOException {
    byte[] boundary =
        BoundaryExtractor.extractBoundary(contentType, MultipartConstants.MULTIPART_RELATED);
    if (boundary == null) {
      throw new IOException("No boundary in Content-Type: " + contentType);
    }
    // The parts come in the order of the list (PS3.18 10.4.1.1.6)
    int index = 0;
    try (MultipartReader reader =
        new MultipartReader(in, boundary, StreamUtil.DEFAULT_BUFFER_SIZE)) {
      if (!reader.skipFirstBoundary()) {
        return;
      }
      do {
        Matcher type = PART_TYPE.matcher(Objects.requireNonNullElse(reader.readHeaders(), ""));
        Received frame;
        try (InputStream part = reader.newPartInputStream()) {
          frame = received(part, type.find() ? type.group(1) : contentType, nativeLength);
        }
        if (ticket.isCancelled()) {
          return;
        }
        receiver.received(numbers.get(index++), frame);
      } while (index < numbers.size() && reader.readBoundary());
    } catch (MultipartStreamException e) {
      throw new IOException("Failed to parse multipart content", e);
    }
  }

  private static Received received(InputStream in, String contentType, long nativeLength)
      throws IOException {
    int largestArray = Integer.MAX_VALUE - 8;
    int limit = (int) Math.min(largestArray, 2 * nativeLength + (1 << 20));
    byte[] bytes = in.readNBytes(limit);
    if (bytes.length == 0 || bytes.length == limit) {
      throw new IOException("Not a frame: " + bytes.length + " bytes of " + contentType);
    }
    Matcher syntax = TRANSFER_SYNTAX.matcher(contentType);
    String declared = syntax.find() ? syntax.group(1) : null;
    return new Received(bytes, RemoteFrame.transferSyntaxOf(bytes, declared, nativeLength));
  }
}
