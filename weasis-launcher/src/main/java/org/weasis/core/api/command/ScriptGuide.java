/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.command;

import java.util.List;

/**
 * What shows a guided script to the person at the screen: the bar with the section being played and
 * its buttons, and the holds of the run. The viewer provides it ({@link
 * CommandManager#setScriptGuide}); the script engine only asks it when to go on, so it knows
 * nothing of the display. A launcher with no window has none, and a script cannot be guided there.
 */
public interface ScriptGuide {

  /** What ends a hold. */
  enum Pace {
    /** The person presses Next. */
    MANUAL,
    /** The reading time of the caption, which the person can pause or cut short. */
    AUTO
  }

  /** What the person asked for while the run was held. */
  enum Choice {
    /** Go on with the next line. */
    NEXT,
    /** Play the section again from its first line. */
    RESTART,
    /** End the run here. */
    STOP,
    /** Play the demonstration of the section, then the section again. */
    SHOW
  }

  /**
   * An answer the person gave to a question of the script.
   *
   * @param question the text of the question
   * @param answer the index of the choice pressed, from 1
   * @param text the choice pressed
   */
  record Answer(String question, String answer, String text) {}

  /**
   * How a checked section of a run went.
   *
   * @param index the section, from 1
   * @param title its title
   * @param outcome first-try, helped, shown or not-done
   * @param failures how many checks failed in it, over all its tries
   * @param answers the answers given to its questions, in order, every try included
   */
  record SectionResult(
      int index, String title, String outcome, int failures, List<Answer> answers) {}

  /**
   * Opens the bar for a run.
   *
   * @param label the name of the script, shown with every caption
   * @param sections the titles of its sections, in order; empty for a script without sections
   * @throws IllegalStateException when another guided run is on screen, or when there is no window
   */
  Session open(String label, List<String> sections, Pace pace);

  /** One guided run. Every method that returns a {@link Choice} blocks the thread of the run. */
  interface Session {

    /** The run enters a section; {@code index} counts from 1. */
    void section(int index, String title);

    /**
     * Called after each command: when the command showed a caption that holds, waits until the
     * person goes on (or, at the automatic pace, for its reading time).
     *
     * @param turnFollows true when the next line waits for the person to act: the caption stays and
     *     the wait is the hold
     */
    Choice settle(boolean turnFollows);

    /** A pause the script asked for; the person can cut it short. */
    Choice pause(long millis);

    /** The run starts waiting for the person to act in the viewer. */
    void turn(long timeoutMillis);

    /**
     * What the person pressed while the run waits for them: {@link Choice#NEXT} to skip the wait,
     * or {@code null} while they are still at it.
     */
    Choice turnChoice();

    /** The wait ended: the person acted, skipped, or ran out of time. */
    void turnEnded();

    /**
     * A step failed. Shows why, with the hint of the script when it has one, and asks whether to
     * play the section again, to go on, or to stop.
     *
     * @param canRestart false before the first section, where there is nothing to play again
     */
    Choice failed(String message, String hint, boolean canRestart);

    /**
     * A check of a section that has a demonstration failed: as {@link #failed(String, String,
     * boolean)}, and the person may also ask to be shown ({@link Choice#SHOW}).
     *
     * @param canShow true when the demonstration is offered now
     */
    default Choice failed(String message, String hint, boolean canRestart, boolean canShow) {
      return failed(message, hint, canRestart);
    }

    /**
     * How the checked sections of the run went, told before {@link #finish}: a section with a check
     * counts once. Not called for a script with no checked section.
     *
     * @param first passed with no failed check
     * @param helped passed after at least one failed check
     * @param shown the demonstration was played
     * @param missed the person went on without passing
     */
    default void score(int first, int helped, int shown, int missed) {}

    /**
     * The checked sections of the run one by one, told with {@link #score}: what a result that
     * leaves the screen is made of.
     *
     * @param assessment true when the run was an assessment
     */
    default void results(List<SectionResult> sections, boolean assessment) {}

    /**
     * The run is an assessment, told once before the first step: a section is played once, so the
     * bar offers no way to play it again, and it says what the run is.
     */
    default void assess() {}

    /** What the display could not be put back to when a section was played again. */
    void notRestored(List<String> what);

    /**
     * What to do once the person closes the bar of a run that ended: the run takes away then what
     * it drew in the images, which the person may still be looking at. Called before {@link
     * #finish}; the task runs off the event dispatch thread.
     */
    default void onClose(Runnable task) {}

    /** The run ended; the bar says how until the person closes it. Does not block. */
    void finish(boolean ok, String message);
  }
}
