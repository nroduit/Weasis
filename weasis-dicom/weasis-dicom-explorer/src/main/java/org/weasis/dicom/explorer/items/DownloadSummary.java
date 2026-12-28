/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.items;

import java.util.Collection;
import org.weasis.core.api.media.data.TagW;

/**
 * How far the series of a study are downloaded: the counts the study header and the study content
 * panel show as "n of N series downloaded". A series this application computes from the others,
 * such as a reformat, is not downloaded and does not count.
 */
public record DownloadSummary(int total, int complete, int pending, int downloading) {

  public static DownloadSummary of(Collection<SeriesItem> items) {
    int total = 0;
    int complete = 0;
    int pending = 0;
    int downloading = 0;
    for (SeriesItem item : items) {
      if (item.series().getTagValue(TagW.Derivation) != null) {
        continue;
      }
      total++;
      switch (item.downloadState()) {
        case COMPLETE -> complete++;
        case PENDING, INCOMPLETE -> pending++;
        case DOWNLOADING -> downloading++;
      }
    }
    return new DownloadSummary(total, complete, pending, downloading);
  }

  public static DownloadSummary of(StudyContents contents) {
    return of(contents.series());
  }

  /** True when every series is on the local device. */
  public boolean isComplete() {
    return complete == total;
  }

  /** True when a download could be started. */
  public boolean hasPending() {
    return pending > 0;
  }
}
