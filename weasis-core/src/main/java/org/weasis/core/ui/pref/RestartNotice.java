/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.pref;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import javax.swing.JLabel;
import org.weasis.core.Messages;

/**
 * The line of a preference page that asks for a restart. It shows only while a value read at
 * start-up differs from the one in force, so a page opened to look at it warns about nothing.
 */
final class RestartNotice extends JLabel {

  /** The values in force since the start of Weasis, as the first page that shows them read them. */
  private static final Map<String, Object> IN_FORCE = new ConcurrentHashMap<>();

  private final String setting;

  /**
   * @param setting names the value followed, the same for every instance of the page
   */
  RestartNotice(String setting) {
    super(Messages.getString("RestartNotice.text"));
    this.setting = Objects.requireNonNull(setting);
    setVisible(false);
  }

  /** The value chosen in the page; the first one is the value in force. */
  void follow(Object value) {
    Object chosen = String.valueOf(value);
    Object inForce = IN_FORCE.putIfAbsent(setting, chosen);
    setVisible(inForce != null && !inForce.equals(chosen));
  }
}
