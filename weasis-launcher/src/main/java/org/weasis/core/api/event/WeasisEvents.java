/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.event;

import java.util.List;

/**
 * The events of the application itself and of the command bridge, published by the launcher and the
 * bus: they exist in every profile, so the bus declares them.
 */
public final class WeasisEvents {

  private static final String SINCE = "5.0"; // NON-NLS

  /** The plugins are started and the commands answer. */
  public static final String READY = "weasis:ready"; // NON-NLS

  /** The application is stopping. */
  public static final String SHUTDOWN = "weasis:shutdown"; // NON-NLS

  /** A subscriber lost events for falling behind; to that subscriber only. */
  public static final String SUBSCRIBER_DROPPED = "weasis:subscriber.dropped"; // NON-NLS

  /** Keeps a stream alive through a proxy; carries the last sequence number. */
  public static final String HEARTBEAT = "weasis:heartbeat"; // NON-NLS

  /** A modal dialog opened or closed, so a caller whose command waits knows why. */
  public static final String UI_MODAL = "weasis:ui.modal"; // NON-NLS

  /** A dialog opened or ended, modal or not, with what a caller needs to answer or close it. */
  public static final String UI_DIALOG = "weasis:ui.dialog"; // NON-NLS

  /** The user is interacting; at most one every two seconds. */
  public static final String USER_ACTIVE = "weasis:user.active"; // NON-NLS

  /** A remote command finished; for a host that tails its own calls. */
  public static final String COMMAND_FINISHED = "command:finished"; // NON-NLS

  /** A script entered a section; for a second process that follows a guided run. */
  public static final String SCRIPT_SECTION_STARTED = "script:section.started"; // NON-NLS

  /** A guided run ended: its caller was answered when it started, so this is its result. */
  public static final String SCRIPT_RUN_FINISHED = "script:run.finished"; // NON-NLS

  private WeasisEvents() {}

  public static List<EventType> types() {
    return List.of(
        EventType.of(READY, SINCE, "The plugins are started and the commands answer.")
            .field("version", String.class, "application version")
            .field("apiVersion", String.class, "command API version")
            .field("profile", String.class, "configuration profile")
            .build(),
        EventType.of(SHUTDOWN, SINCE, "The application is stopping.").build(),
        EventType.of(
                SUBSCRIBER_DROPPED,
                SINCE,
                "This subscriber fell behind: the oldest pending events were dropped; one that "
                    + "loses "
                    + EventBus.DETACH_AFTER_DROPS
                    + " events without catching up is detached.")
            .field("subscriber", String.class, "subscription id")
            .field("dropped", int.class, "events dropped since the subscription started")
            .field("detached", boolean.class, "whether the subscription was closed")
            .build(),
        EventType.of(HEARTBEAT, SINCE, "Sent on an idle stream; seq is the last sequence number.")
            .build(),
        EventType.of(UI_MODAL, SINCE, "A modal dialog opened or closed.")
            .field("state", String.class, "opened or closed")
            .field("title", String.class, "dialog title")
            .build(),
        EventType.of(
                UI_DIALOG,
                SINCE,
                "A dialog opened or ended; 'ui:dialogs' lists the open ones with their options.")
            .field("id", int.class, "dialog id, for ui:dialog")
            .field(
                "state",
                String.class,
                "opened, or how it ended: accepted, declined, acknowledged, answered, "
                    + "closed-by-command, closed")
            .field("kind", String.class, "question, message, input or window")
            .field("modal", boolean.class, "whether it blocks the windows behind it")
            .field("level", String.class, "error, warning, information, question or plain")
            .field("command", String.class, "the command that was running when it opened")
            .field("option", String.class, "the option taken")
            .field("title", String.class, "dialog title")
            .build(),
        EventType.of(USER_ACTIVE, SINCE, "The user moved the mouse or typed.")
            .coalesced()
            .field("window", int.class, "window number, as workspace:list numbers them")
            .build(),
        EventType.of(COMMAND_FINISHED, SINCE, "A command of a remote caller finished.")
            .field("command", String.class, "namespace:verb")
            .field("status", int.class, "exit status")
            .field("durationMs", int.class, "how long it ran")
            .build(),
        EventType.of(SCRIPT_SECTION_STARTED, SINCE, "A script entered a section.")
            .field("script", String.class, "file name of the script")
            .field("section", int.class, "index of the section, from 1")
            .field("title", String.class, "title of the section")
            .build(),
        EventType.of(SCRIPT_RUN_FINISHED, SINCE, "A guided run of a script ended.")
            .field("script", String.class, "file name of the script")
            .field("status", int.class, "exit status of the run")
            .field("failed", int.class, "steps that failed")
            .field("stopped", boolean.class, "whether the person stopped it")
            .field("restarts", int.class, "sections played again")
            .field("firstTry", int.class, "checked sections passed with no failed check")
            .field("helped", int.class, "checked sections passed after a failed check")
            .field("shown", int.class, "checked sections whose demonstration was played")
            .field("missed", int.class, "checked sections the person went on without passing")
            .build());
  }
}
