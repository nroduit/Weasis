/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.gui.util;

import java.awt.Component;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.JOptionPane;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.Messages;
import org.weasis.core.api.command.CommandContext;

/**
 * What Weasis may hand to an application of the system ({@value #PROP}): a document such as an
 * encapsulated PDF goes to whatever the system registered for its type, an application Weasis
 * neither chooses nor controls and cannot close again. A site that keeps the documents of a patient
 * inside the viewer, or a test that must leave the desktop alone, narrows it.
 *
 * <p>The external applications a site configures itself (the launchers) are not concerned: they are
 * chosen, not found by the system.
 */
public final class ExternalOpen {
  private static final Logger LOGGER = LoggerFactory.getLogger(ExternalOpen.class);

  /** {@code all} (the default), {@code links} or {@code none}. */
  public static final String PROP = "weasis.external.open";

  public enum Mode {
    /** Documents, folders and web links. */
    ALL,
    /** Web links only (the help, the sign-in page of a server): no document, no folder. */
    LINKS,
    /** Nothing leaves Weasis. */
    NONE;

    /** The mode a value names; an unknown or missing value is {@link #ALL}. */
    public static Mode of(String value) {
      if (value != null) {
        String v = value.strip().toUpperCase(Locale.ROOT);
        for (Mode mode : values()) {
          if (mode.name().equals(v)) {
            return mode;
          }
        }
        if ("FALSE".equals(v)) { // NON-NLS
          return NONE;
        }
      }
      return ALL;
    }
  }

  /** The hand-overs made and refused since the start, for a caller that reports what happened. */
  public record Counts(long opened, long refused) {}

  private static final AtomicLong OPENED = new AtomicLong();
  private static final AtomicLong REFUSED = new AtomicLong();

  private ExternalOpen() {}

  /** The mode in force: the system property, else the configuration of the package. */
  public static Mode mode() {
    String value = System.getProperty(PROP);
    if (value == null) {
      try {
        value = GuiUtils.getUICore().getSystemPreferences().getProperty(PROP);
      } catch (RuntimeException e) {
        // no workspace yet (the first dialogs of a start, a test): the default
      }
    }
    return Mode.of(value);
  }

  public static Counts counts() {
    return new Counts(OPENED.get(), REFUSED.get());
  }

  /**
   * Whether a document or a folder may go to the application of the system; a refusal is logged and
   * told to the user, and the caller does nothing.
   */
  public static boolean allowsDocument(Component parent, Object target) {
    return allows(mode() == Mode.ALL, parent, target);
  }

  /** Whether a web link may go to the browser of the system; a refusal is logged and told. */
  public static boolean allowsLink(Component parent, Object target) {
    return allows(mode() != Mode.NONE, parent, target);
  }

  private static boolean allows(boolean allowed, Component parent, Object target) {
    if (allowed) {
      OPENED.incrementAndGet();
      return true;
    }
    REFUSED.incrementAndGet();
    LOGGER.info("Not handed to an application of the system ({}={}): {}", PROP, mode(), target);
    // a command reports the refusal in its answer; a dialog would stay on a screen nobody watches
    if (!CommandContext.isBound()) {
      GuiExecutor.execute(
          () ->
              JOptionPane.showMessageDialog(
                  WinUtil.getValidComponent(parent),
                  Messages.getString("ExternalOpen.refused"),
                  Messages.getString("ExternalOpen.title"),
                  JOptionPane.INFORMATION_MESSAGE));
    }
    return false;
  }
}
