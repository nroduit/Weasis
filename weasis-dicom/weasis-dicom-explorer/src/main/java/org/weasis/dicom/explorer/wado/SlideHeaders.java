/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.wado;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.BulkData;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.io.DicomOutputStream;
import org.dcm4che3.json.JSONReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.net.HttpStatusException;
import org.weasis.core.api.net.HttpStream;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.util.FileUtil;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.web.BoundaryExtractor;
import org.weasis.dicom.web.MultipartConstants;
import org.weasis.dicom.web.MultipartReader;
import org.weasis.dicom.web.MultipartStreamException;

/**
 * Reads the headers of a whole slide series from its DICOMweb server (WADO-RS {@code /metadata})
 * into DICOM files without pixel data. The headers of a series of videos are read the same way.
 *
 * <p>The headers go to files as they arrive: the positions of the frames of a sparse slide weigh
 * hundreds of megabytes of JSON, and the reader keeps a header in memory only while it is used.
 */
final class SlideHeaders {
  private static final Logger LOGGER = LoggerFactory.getLogger(SlideHeaders.class);

  private static final String DICOM_JSON = "application/dicom+json"; // NON-NLS
  private static final String BULK_DATA =
      MultipartConstants.MULTIPART_RELATED + "; type=\"application/octet-stream\""; // NON-NLS
  private static final int PAGE_SIZE = 1000;

  /** Largest ICC profile read; the ones of the scanners are far below. */
  private static final int MAX_PROFILE_LENGTH = 16 << 20;

  /**
   * One instance of the series.
   *
   * @param file its header, null for an instance that is not a whole slide image
   * @param thumbnail whether it is the thumbnail of the slide
   */
  record Header(String sopInstanceUID, Path file, boolean thumbnail) {}

  private final StreamedSeries series;
  private final Path directory;
  private final Predicate<String> wanted;
  private final Consumer<Attributes> editor;
  private final BooleanSupplier cancelled;
  private final List<Header> headers = new ArrayList<>();

  /** For a video: the transfer syntax of its stream, which the header file tells. */
  private final String videoSyntax;

  /** The levels of a pyramid repeat the profile of each optical path: it is asked for once. */
  private final Map<String, byte[]> profiles = new HashMap<>();

  /**
   * @param directory where the header files are written
   * @param wanted the instances to keep, by SOP Instance UID
   * @param editor changes a header before it is written
   */
  SlideHeaders(
      StreamedSeries series,
      Path directory,
      Predicate<String> wanted,
      Consumer<Attributes> editor,
      BooleanSupplier cancelled) {
    this(series, directory, wanted, editor, cancelled, null);
  }

  /**
   * Reads the headers of a series of videos, which are all read by their stream.
   *
   * @param videoSyntax the transfer syntax the videos are stored with
   */
  SlideHeaders(
      StreamedSeries series,
      Path directory,
      Predicate<String> wanted,
      Consumer<Attributes> editor,
      BooleanSupplier cancelled,
      String videoSyntax) {
    this.videoSyntax = videoSyntax;
    this.series = Objects.requireNonNull(series);
    this.directory = Objects.requireNonNull(directory);
    this.wanted = Objects.requireNonNull(wanted);
    this.editor = Objects.requireNonNull(editor);
    this.cancelled = Objects.requireNonNull(cancelled);
  }

  /**
   * Reads the headers of the series in one request, else those of each instance QIDO-RS lists for
   * the servers that refuse it. Nothing is left on the disk when it fails.
   */
  List<Header> read() throws IOException {
    try {
      try {
        readMetadata(series.seriesUrl());
      } catch (HttpStatusException e) {
        LOGGER.info(
            "No metadata of the whole series ({}), asking for each instance", e.getStatusCode());
        discard();
        for (String uid : instanceUIDs()) {
          readMetadata(series.instanceUrl(uid));
        }
      }
      return List.copyOf(headers);
    } catch (IOException | RuntimeException e) {
      discard();
      throw e;
    }
  }

  /** Deletes the header files. */
  void discard() {
    headers.stream().map(Header::file).filter(Objects::nonNull).forEach(FileUtil::delete);
    headers.clear();
  }

  private void readMetadata(String url) throws IOException {
    readJson(url + "/metadata", dataset -> addHeader(dataset, url)); // NON-NLS
  }

  private List<String> instanceUIDs() throws IOException {
    List<String> uids = new ArrayList<>();
    int read;
    do {
      int offset = uids.size();
      readJson(
          "%s/instances?includefield=00080018&offset=%d&limit=%d" // NON-NLS
              .formatted(series.seriesUrl(), offset, PAGE_SIZE),
          dataset -> {
            String uid = dataset.getString(Tag.SOPInstanceUID);
            // A server that ignores the offset lists the same instances again
            if (StringUtil.hasText(uid) && !uids.contains(uid)) {
              uids.add(uid);
            }
          });
      read = uids.size() - offset;
    } while (read == PAGE_SIZE);
    return uids;
  }

  private interface DatasetConsumer {
    void accept(Attributes dataset) throws IOException;
  }

  private void readJson(String url, DatasetConsumer consumer) throws IOException {
    try (HttpStream response = series.get(url, DICOM_JSON);
        InputStream in = new CancellableStream(response.getInputStream());
        InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
      if (response.getResponseCode() == 204) { // no match
        return;
      }
      new JSONReader(JsonUtil.createStreamParser(reader))
          .readDatasets(
              (_, dataset) -> {
                try {
                  consumer.accept(dataset);
                } catch (IOException e) {
                  throw new java.io.UncheckedIOException(e);
                }
              });
    } catch (java.io.UncheckedIOException e) {
      throw e.getCause();
    } catch (IOException e) {
      throw e;
    } catch (Exception e) { // a malformed answer
      throw new IOException("Cannot read " + url, e);
    }
  }

  private void addHeader(Attributes dataset, String url) throws IOException {
    String uid = dataset.getString(Tag.SOPInstanceUID);
    if (!StringUtil.hasText(uid)
        || !wanted.test(uid)
        || headers.stream().anyMatch(h -> uid.equals(h.sopInstanceUID()))) {
      return;
    }
    if (videoSyntax == null
        && !UID.VLWholeSlideMicroscopyImageStorage.equals(dataset.getString(Tag.SOPClassUID))) {
      headers.add(new Header(uid, null, false));
      return;
    }
    String[] type = dataset.getStrings(Tag.ImageType);
    boolean thumbnail = type != null && type.length > 2 && "THUMBNAIL".equals(type[2]);

    resolveBulkData(dataset, url, "");
    dataset.remove(Tag.PixelData);
    dataset.remove(Tag.ExtendedOffsetTable);
    dataset.remove(Tag.ExtendedOffsetTableLengths);
    editor.accept(dataset);

    Path file =
        Files.createTempFile(
            directory, videoSyntax == null ? "slide_" : "video_", ".dcm"); // NON-NLS
    headers.add(new Header(uid, file, thumbnail));
    try (DicomOutputStream out = new DicomOutputStream(file.toFile())) {
      // The header of a video tells the syntax of its stream; a header holds no pixel data
      out.writeDataset(
          dataset.createFileMetaInformation(
              videoSyntax == null ? UID.ExplicitVRLittleEndian : videoSyntax),
          dataset);
    }
  }

  // A value the server left out is given by an address, which a DICOM reader would open whatever
  // it is, a local file included. The profiles are fetched from the server, the others are dropped
  private void resolveBulkData(Attributes dataset, String url, String path) throws IOException {
    for (int tag : dataset.tags()) {
      Object value = dataset.getValue(tag);
      if (value instanceof Sequence sequence) {
        for (Attributes item : sequence) {
          String id = item.getString(Tag.OpticalPathIdentifier, "");
          resolveBulkData(item, url, path + '/' + Integer.toHexString(tag) + '[' + id + ']');
        }
      } else if (value instanceof BulkData bulk) {
        byte[] bytes = tag == Tag.ICCProfile ? profile(bulk, url, path) : null;
        if (bytes == null || bytes.length == 0) {
          dataset.remove(tag);
        } else {
          dataset.setBytes(tag, VR.OB, bytes);
        }
      }
    }
  }

  private byte[] profile(BulkData bulk, String url, String path) {
    byte[] known = profiles.get(path);
    if (known != null) {
      return known;
    }
    String address = bulkDataUrl(series.seriesUrl(), url, bulk.getURI());
    if (address == null) {
      LOGGER.warn("ICC profile outside of the DICOMweb server, not read");
      return null;
    }
    try (HttpStream response = series.get(address, BULK_DATA);
        InputStream in = response.getInputStream()) {
      byte[] bytes = readBulkData(response, in);
      profiles.put(path, bytes);
      return bytes;
    } catch (Exception e) {
      LOGGER.warn("Cannot read the ICC profile of the slide, its colors are not corrected", e);
      return null;
    }
  }

  private static byte[] readBulkData(HttpStream response, InputStream in) throws IOException {
    String contentType = response.getHeaderField("Content-Type"); // NON-NLS
    if (contentType == null
        || !contentType.toLowerCase().startsWith(MultipartConstants.MULTIPART_RELATED)) {
      return limited(in.readNBytes(MAX_PROFILE_LENGTH + 1));
    }
    byte[] boundary =
        BoundaryExtractor.extractBoundary(contentType, MultipartConstants.MULTIPART_RELATED);
    if (boundary == null) {
      throw new IOException("No boundary in Content-Type: " + contentType);
    }
    try (MultipartReader reader = new MultipartReader(in, boundary)) {
      reader.skipFirstBoundary();
      reader.readHeaders();
      try (InputStream part = reader.newPartInputStream()) {
        return limited(part.readNBytes(MAX_PROFILE_LENGTH + 1));
      }
    } catch (MultipartStreamException e) {
      throw new IOException("Failed to parse multipart content", e);
    }
  }

  private static byte[] limited(byte[] bytes) throws IOException {
    if (bytes.length > MAX_PROFILE_LENGTH) {
      throw new IOException("ICC profile too large");
    }
    return bytes;
  }

  /**
   * The address of a bulk data value on the server the series comes from. The server may name
   * itself otherwise than Weasis reaches it (reverse proxy), so the part under the series is kept;
   * the credentials of the series are never sent elsewhere.
   *
   * @param seriesUrl the address of the series
   * @param instanceUrl what a relative address refers to
   * @return null when the address is not one of this server
   */
  static String bulkDataUrl(String seriesUrl, String instanceUrl, String bulkDataURI) {
    if (!StringUtil.hasText(bulkDataURI)) {
      return null;
    }
    try {
      URI base = URI.create(seriesUrl);
      URI uri = URI.create(instanceUrl + '/').resolve(bulkDataURI).normalize();
      if (!"http".equalsIgnoreCase(uri.getScheme()) // NON-NLS
          && !"https".equalsIgnoreCase(uri.getScheme())) { // NON-NLS
        return null;
      }
      String path = seriesUrl.substring(seriesUrl.indexOf("/studies/")); // NON-NLS
      int index = uri.toString().indexOf(path + '/');
      if (index > 0) {
        return seriesUrl + uri.toString().substring(index + path.length());
      }
      boolean same =
          base.getScheme().equalsIgnoreCase(uri.getScheme())
              && Objects.equals(base.getAuthority(), uri.getAuthority());
      return same ? uri.toString() : null;
    } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
      LOGGER.debug("Not a bulk data address: {}", bulkDataURI, e);
      return null;
    }
  }

  /** Ends the reading when the download is stopped. */
  private final class CancellableStream extends FilterInputStream {
    CancellableStream(InputStream in) {
      super(in);
    }

    @Override
    public int read() throws IOException {
      check();
      return super.read();
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      check();
      return super.read(b, off, len);
    }

    private void check() throws IOException {
      if (cancelled.getAsBoolean()) {
        throw new java.io.InterruptedIOException("Stopped");
      }
    }
  }
}
