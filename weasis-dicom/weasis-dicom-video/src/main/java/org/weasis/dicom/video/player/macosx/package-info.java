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
 * The video backend of macOS: AVFoundation, whose objects are sent their messages through the
 * Objective-C runtime with the Foreign Function and Memory API. An asset reader decodes the frames;
 * the stream paces them itself, and the sound follows its clock. An asset writer encodes the MP4
 * files and takes the coded frames of a clip.
 */
package org.weasis.dicom.video.player.macosx;
