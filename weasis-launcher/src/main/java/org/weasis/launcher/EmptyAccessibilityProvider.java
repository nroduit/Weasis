/*
 * Copyright (c) 2022 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.launcher;

import javax.accessibility.AccessibilityProvider;

public class EmptyAccessibilityProvider extends AccessibilityProvider {
  public String getName() {
    return "EmptyAccessibilityProvider";
  }

  public void activate() {
    // No assistive technology is started
  }
}
