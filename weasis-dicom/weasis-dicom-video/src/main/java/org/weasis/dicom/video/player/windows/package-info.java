/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
/**
 * The video backend of Windows: Media Foundation, called through the Foreign Function and Memory
 * API. A source reader decodes the frames; the stream paces them itself, and the sound follows its
 * clock. A sink writer encodes the MP4 files of an export and takes the coded frames of a clip. A
 * stream without container is first put into a transport stream, which the source reader reads.
 */
package org.weasis.dicom.video.player.windows;
