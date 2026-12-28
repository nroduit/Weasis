/*
 * Copyright (c) 2026-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.weasis.core.util.StringUtil;

/**
 * What the site says about a preference, whatever the user saved: a Java system property, else the
 * launch configuration ({@code base.json} with the Viewer Hub overrides).
 *
 * <p>The launcher transmits the saved preferences in the same map as the launch configuration. It
 * lists their keys in {@value #SAVED_KEYS} and keeps the site value each one replaces under the
 * prefix {@value #SITE_PREFIX}, so a saved value is never taken for a site value.
 */
public final class SiteValues {

  static final String SAVED_KEYS = "wp.list"; // NON-NLS
  static final String SITE_PREFIX = "def."; // NON-NLS

  private final Map<String, String> launchValues;
  private final Set<String> savedKeys;

  /**
   * @param launchValues the values the launcher transmits, null for none
   */
  public SiteValues(Map<String, String> launchValues) {
    this.launchValues = launchValues == null ? Map.of() : launchValues;
    String keys = this.launchValues.get(SAVED_KEYS);
    this.savedKeys = StringUtil.hasText(keys) ? Set.copyOf(List.of(keys.split(","))) : Set.of();
  }

  /** The site value of the key, null when the site gives none. */
  public String get(String key) {
    String value = System.getProperty(key);
    if (value != null) {
      return value;
    }
    return launchValues.get(savedKeys.contains(key) ? SITE_PREFIX + key : key);
  }
}
