/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer;

/**
 * A DICOM file or an archive a load could not read, for the caller of a command: the explorer and
 * the log give the details, which may name a patient.
 *
 * @param source the path or the address of the file
 */
public record LoadFailure(String source, Reason reason) {

  public enum Reason {
    FILE("dicom-unreadable", "A DICOM file cannot be read"), // NON-NLS
    UNREADABLE("archive-unreadable", "The ZIP archive cannot be read"), // NON-NLS
    PASSWORD("archive-password", "The password of the ZIP archive is missing or wrong"), // NON-NLS
    DOWNLOAD("archive-download", "The ZIP archive cannot be downloaded"); // NON-NLS

    private final String code;
    private final String message;

    Reason(String code, String message) {
      this.code = code;
      this.message = message;
    }

    public String code() {
      return code;
    }

    public String message() {
      return message;
    }
  }
}
