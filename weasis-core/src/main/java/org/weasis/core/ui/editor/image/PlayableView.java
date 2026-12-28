/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image;

/**
 * A view whose content plays by itself, a video: a layout that asks for cine starts it, as it
 * starts the cine of a stack.
 */
public interface PlayableView {

  /** Whether the view shows something that plays now. */
  boolean isPlayable();

  /** Starts or stops playing; a content still being opened starts once it is open. */
  void setPlaying(boolean playing);
}
