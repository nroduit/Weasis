/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.tag;

import java.util.ArrayList;
import java.util.List;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.ElementDictionary;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.VR;
import org.dcm4che3.img.DicomMetaData;
import org.dcm4che3.util.TagUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaReader;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.utils.DicomMediaUtils;

/** The attributes of a DICOM object as the rows of a table: tag, VR, name and value. */
final class AttributeRows {

  private static final Logger LOGGER = LoggerFactory.getLogger(AttributeRows.class);

  static final int TAG = 0;
  static final int VALUE_REPRESENTATION = 1;
  static final int NAME = 2;
  static final int VALUE = 3;

  private AttributeRows() {}

  /** Every attribute of an object, nested ones included; may read the header from the file. */
  static List<String[]> of(MediaElement media) {
    List<String[]> rows = new ArrayList<>();
    if (media != null) {
      MediaReader loader = media.getMediaReader();
      if (loader instanceof DicomMediaIO dicomMediaIO) {
        DicomMetaData metaData = dicomMediaIO.getDicomMetaData();
        if (metaData != null) {
          printAttribute(rows, metaData.getFileMetaInformation());
          printAttribute(rows, metaData.getDicomObject());
        }
      } else if (loader instanceof DcmMediaReader reader) {
        printAttribute(rows, reader.getDicomObject());
      }
    }
    return rows;
  }

  /** The name with the nesting mark of its tag, for a table that leaves the tags out. */
  static String nameWithLevel(String tag, String name) {
    int number = tag.indexOf('(');
    return number < 0 ? tag.strip() : tag.substring(0, number) + name;
  }

  /** The whole row in one line, for a tooltip. */
  static String describe(String tag, String vr, String name, String value) {
    int number = tag.indexOf('(');
    return number < 0 ? tag.strip() : tag.substring(number) + " " + vr + " " + name + ": " + value;
  }

  static void printAttribute(List<String[]> rows, Attributes dcmObj) {
    if (dcmObj != null) {
      int[] tags = dcmObj.tags();
      for (int tag : tags) {
        try {
          printElement(rows, dcmObj, tag);
        } catch (Exception e) {
          LOGGER.error("Cannot print tag {}", TagUtils.toString(tag), e);
          String[] values = new String[4];
          values[0] = TagUtils.toString(tag);
          values[3] = "CANNOT READ TAG"; // NON-NLS
          rows.add(values);
        }
      }
    }
  }

  private static void printElement(List<String[]> rows, Attributes dcmObj, int tag) {
    String privateCreator = dcmObj.privateCreatorOf(tag);
    int level = dcmObj.getLevel();
    VR.Holder holder = new VR.Holder();
    dcmObj.getValue(tag, holder); // read for the VR it puts in the holder

    String[] values = new String[4];
    values[0] = getPrefixTag(level) + TagUtils.toString(tag);
    values[1] = holder.vr == null ? "" : holder.vr.name();

    String word = ElementDictionary.keywordOf(tag, privateCreator);
    if (!StringUtil.hasText(word)) {
      word = "PrivateTag";
    }
    values[2] = word;

    Sequence seq = dcmObj.getSequence(tag);
    if (seq != null) {
      if (!seq.isEmpty()) {
        printSequence(seq, rows, values);
      } else {
        values[3] = "";
        rows.add(values);
      }
    } else {
      if (holder.vr.isInlineBinary()) {
        values[3] = "binary data"; // NON-NLS
      } else {
        values[3] =
            maskValue(tag, privateCreator, printItem(dcmObj.getStrings(privateCreator, tag)));
      }
      rows.add(values);
    }
  }

  private static String getPrefixTag(int level) {
    StringBuilder buf = new StringBuilder();
    if (level > 0) {
      buf.insert(0, "-->");
    }
    for (int i = 1; i < level; i++) {
      buf.insert(0, "--");
    }
    return buf.toString();
  }

  private static String printItem(String[] values) {
    StringBuilder buf = new StringBuilder();
    if (values != null && values.length > 0) {
      buf.append(values[0]);
      for (int i = 1; i < values.length; i++) {
        buf.append("\\");
        buf.append(values[i]);
      }
      if (buf.length() > 256) {
        buf.setLength(253);
        buf.append("...");
      }
    }
    return buf.toString();
  }

  /**
   * The dump shows the header as it is stored, so it is the one place where an active mask has to
   * be applied to raw attributes rather than to a display model.
   */
  private static String maskValue(int tagId, String privateCreator, String value) {
    TagW tag = DicomMediaUtils.maskingTag(tagId, privateCreator);
    return tag == null ? value : IdentityMask.maskText(tag, value);
  }

  private static void printSequence(Sequence seq, List<String[]> rows, String[] values) {
    String items = seq.size() <= 1 ? " item" : " items"; // NON-NLS
    values[3] = printItem(new String[] {seq.size() + items});
    rows.add(values);

    for (int i = 0; i < seq.size(); i++) {
      Attributes attributes = seq.get(i);
      int level = attributes.getLevel();
      String[] v = new String[4];
      v[0] = getPrefixTag(level) + " ITEM #" + (i + 1); // NON-NLS
      v[1] = "";
      v[2] = "";
      v[3] = "";
      rows.add(v);

      int[] tags = attributes.tags();
      for (int tag : tags) {
        printElement(rows, attributes, tag);
      }
    }
  }
}
