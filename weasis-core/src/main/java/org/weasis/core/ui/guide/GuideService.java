/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.guide;

import java.awt.Component;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JRootPane;
import javax.swing.KeyStroke;
import javax.swing.RootPaneContainer;
import javax.swing.Timer;
import org.weasis.core.Messages;
import org.weasis.core.api.command.CommandManager;
import org.weasis.core.api.command.ScriptGuide;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.ShortcutManager;

/**
 * The captions on the screen and the guide bar of a guided script. A caption is shown by {@code
 * guide:show}: in the bar when it points at nothing, as a callout next to its target otherwise.
 * During a guided run the bar also holds the run: the engine asks {@link Run} when to go on, and
 * the person answers with its buttons. Outside a run a caption stands alone with a close button,
 * which is how an agent explains what it does.
 *
 * <p>Everything that touches a component runs on the event dispatch thread; the methods of {@link
 * ScriptGuide.Session} are called by the thread of the run and block it.
 */
public final class GuideService implements ScriptGuide {

  /** Shortest time a caption is given at the automatic pace. */
  static final long READING_FLOOR_MS = 2_500;

  /** Time given per character at the automatic pace: a slow reader, a projected screen. */
  static final long READING_PER_CHAR_MS = 70;

  private static final GuideService INSTANCE = new GuideService();

  /**
   * A caption as the verb resolved it.
   *
   * @param anchor the component it points at, or null for a caption of the bar
   * @param seconds how long it holds or stays, or null when the caller did not say
   */
  public record Caption(
      String text,
      String title,
      Component anchor,
      boolean dim,
      boolean pulse,
      Double seconds,
      GuideOverlay.Spot spot,
      boolean pointer,
      Runnable release) {

    /** A caption that points at a whole component, or at nothing. */
    public Caption(
        String text, String title, Component anchor, boolean dim, boolean pulse, Double seconds) {
      this(text, title, anchor, dim, pulse, seconds, null, false, null);
    }

    /** The same caption on another component: the menu that was opened to show its entry. */
    Caption on(Component opened, Runnable whenCleared) {
      return new Caption(text, title, opened, dim, pulse, seconds, spot, pointer, whenCleared);
    }

    boolean hasText() {
      return text != null && !text.isBlank();
    }

    /** A caption with a text holds a guided run, unless its author gave it no time at all. */
    public boolean holds() {
      return hasText() && (seconds == null || seconds > 0);
    }

    /** How long the caption is given to be read at the automatic pace. */
    public long readingMs() {
      if (!hasText()) {
        return 0;
      }
      if (seconds != null) {
        return Math.round(seconds * 1000);
      }
      return Math.max(READING_FLOOR_MS, 1_000 + READING_PER_CHAR_MS * text.strip().length());
    }
  }

  private volatile Run run;

  /** The caption shown outside a run, with the overlay that carries it. */
  private GuideOverlay loneOverlay;

  private GuideOverlay pointing;
  private Timer loneTimer;

  private GuideService() {}

  public static GuideService get() {
    return INSTANCE;
  }

  /** Gives the script engine its display. */
  public static void configure() {
    CommandManager.setScriptGuide(INSTANCE);
  }

  /** True while a guided run is on screen and has not ended. */
  public boolean isGuiding() {
    Run current = run;
    return current != null && !current.finished;
  }

  /**
   * What the bar shows now, for a caller that follows a guided run from outside.
   *
   * @param state none, working, hold, turn, failed or finished
   * @param choices what {@link #answer} takes now
   */
  public record BarState(
      String state,
      String script,
      int section,
      int sections,
      String title,
      String text,
      List<String> choices) {}

  /** The state of the bar; on the event dispatch thread. */
  public BarState state() {
    Run current = run;
    return current == null
        ? new BarState("none", "", 0, 0, "", "", List.of()) // NON-NLS
        : current.state();
  }

  /**
   * Presses a button of the bar for a caller: next, restart, stop or close. On the event dispatch
   * thread.
   *
   * @return false when the bar does not offer that choice now
   */
  public boolean answer(String choice) {
    Run current = run;
    return current != null && current.press(choice);
  }

  /**
   * Shows a short message at the bottom of a component for a while, without taking the focus: the
   * one drawing of "a text over the interface", shared by the captions and by {@code
   * ViewNotification}. On the event dispatch thread.
   *
   * @return false when the window of the component cannot be drawn over
   */
  public static boolean notice(Component over, String message, int millis) {
    GuideOverlay overlay = over == null || !over.isShowing() ? null : GuideOverlay.of(over);
    if (overlay == null) {
      return false;
    }
    overlay.notice(over, message, millis);
    return true;
  }

  // ---- captions (event dispatch thread)

  /** Shows a caption; the one shown before is replaced. */
  public void show(Caption caption) {
    Run current = run;
    boolean guided = current != null && !current.finished;
    clearCaption(guided);
    GuideOverlay overlay =
        caption.anchor() == null ? mainOverlay() : GuideOverlay.of(caption.anchor());
    if (overlay == null) {
      return;
    }
    if (caption.anchor() != null) {
      GuidePane callout = null;
      if (caption.hasText()) {
        callout = new GuidePane();
        callout.setHeader(header(guided ? current.label : null));
        callout.setTitle(caption.title());
        callout.setText(caption.text());
        if (!guided) {
          callout.setButtons(List.of(GuidePane.button(Messages.common("close"), this::clear)));
        }
      }
      overlay.point(
          caption.anchor(),
          callout,
          caption.dim(),
          caption.pulse(),
          caption.spot(),
          caption.pointer(),
          caption.release());
      pointing = overlay;
    } else if (guided) {
      current.say(caption.title(), caption.text());
    } else {
      GuidePane lone = new GuidePane();
      lone.setHeader(header(null));
      lone.setTitle(caption.title());
      lone.setText(caption.text());
      lone.setButtons(List.of(GuidePane.button(Messages.common("close"), this::clear)));
      overlay.setBar(lone);
      loneOverlay = overlay;
    }
    if (guided) {
      current.captioned(caption);
    } else if (caption.seconds() != null && caption.seconds() > 0) {
      loneTimer = new Timer((int) Math.min(Integer.MAX_VALUE, caption.readingMs()), _ -> clear());
      loneTimer.setRepeats(false);
      loneTimer.start();
    }
  }

  /** Removes the caption and what it points at; the bar of a guided run stays. */
  public void clear() {
    Run current = run;
    clearCaption(current != null && !current.finished);
  }

  private void clearCaption(boolean guided) {
    if (loneTimer != null) {
      loneTimer.stop();
      loneTimer = null;
    }
    if (pointing != null) {
      pointing.clearPoint();
      pointing = null;
    }
    if (loneOverlay != null) {
      loneOverlay.setBar(null);
      loneOverlay = null;
    }
    if (guided) {
      run.say(null, null);
    }
  }

  private static String header(String label) {
    String name = Messages.getString("Guide.header");
    return label == null || label.isBlank() ? name : name + " — " + label; // NON-NLS
  }

  private static GuideOverlay mainOverlay() {
    Window window = GuiUtils.getUICore().getApplicationWindow();
    return window == null || !window.isShowing() ? null : GuideOverlay.of(window);
  }

  // ---- guided run

  @Override
  public Session open(String label, List<String> sections, Pace pace) {
    return GuiExecutor.invokeAndRethrow(
        () -> {
          if (isGuiding()) {
            throw new IllegalStateException(
                "Another guided script is on screen: " + run.label + "; stop it first");
          }
          GuideOverlay overlay = mainOverlay();
          if (overlay == null) {
            throw new IllegalStateException("This instance has no window to guide a script in");
          }
          if (run != null) {
            run.close();
          }
          clearCaption(false);
          Run opened = new Run(label == null ? "" : label, sections, pace, overlay);
          run = opened;
          opened.install();
          return opened;
        });
  }

  /** What the bar is doing, which decides its buttons. */
  private enum Mode {
    WORKING,
    HOLD,
    TURN,
    FAILED,
    FINISHED
  }

  /** One guided run: the bar, and the holds the engine waits on. */
  private final class Run implements Session {
    private final String label;
    private final List<String> sections;
    private final Pace pace;
    private final GuideOverlay overlay;
    private final GuidePane bar = new GuidePane();
    private final WindowListener closing =
        new WindowAdapter() {
          @Override
          public void windowClosing(WindowEvent e) {
            answer(Choice.STOP);
          }
        };
    // the keys of the shortcut preferences, read when the bar opens
    private final KeyStroke nextKey =
        ShortcutManager.getInstance().getKeyStroke(ShortcutManager.ID_GUIDE_NEXT);
    private final KeyStroke stopKey =
        ShortcutManager.getInstance().getKeyStroke(ShortcutManager.ID_GUIDE_STOP);

    /** What the run asked to do once the person closes the bar. */
    private volatile Runnable whenClosed;

    private Mode mode = Mode.WORKING;
    private int section;
    private String note;
    private JButton primary;

    /** What the last caption left to settle: whether it holds, and for how long. */
    private volatile boolean captionHolds;

    private volatile long captionMs;
    private volatile CompletableFuture<Choice> hold;
    private volatile Choice turnChoice;
    private volatile boolean finished;

    /** The timer that ends a hold by itself, and what is left of it while it is paused. */
    private Timer timer;

    private long deadline;
    private long remaining;

    Run(String label, List<String> sections, Pace pace, GuideOverlay overlay) {
      this.label = label;
      this.sections = List.copyOf(sections);
      this.pace = pace;
      this.overlay = overlay;
    }

    void install() {
      overlay.setBar(bar);
      Window window = GuiUtils.getUICore().getApplicationWindow();
      window.addWindowListener(closing);
      if (window instanceof RootPaneContainer container) {
        JRootPane root = container.getRootPane();
        if (nextKey != null) {
          root.registerKeyboardAction(
              _ -> {
                if (primary != null && primary.isEnabled()) {
                  primary.doClick();
                }
              },
              nextKey,
              JComponent.WHEN_IN_FOCUSED_WINDOW);
        }
        if (stopKey != null) {
          root.registerKeyboardAction(
              _ -> {
                if (mode != Mode.FINISHED) {
                  answer(Choice.STOP);
                }
              },
              stopKey,
              JComponent.WHEN_IN_FOCUSED_WINDOW);
        }
      }
      render();
    }

    void close() {
      stopTimer();
      Window window = GuiUtils.getUICore().getApplicationWindow();
      if (window != null) {
        window.removeWindowListener(closing);
        if (window instanceof RootPaneContainer container) {
          JRootPane root = container.getRootPane();
          if (nextKey != null) {
            root.unregisterKeyboardAction(nextKey);
          }
          if (stopKey != null) {
            root.unregisterKeyboardAction(stopKey);
          }
        }
      }
      Runnable task = whenClosed;
      whenClosed = null;
      if (task != null) {
        Thread.ofVirtual().name("guided-script-close").start(task); // NON-NLS
      }
      if (overlay.bar() == bar) {
        overlay.setBar(null);
      }
      if (run == this) {
        run = null;
      }
    }

    /** The text of the bar: a caption that points at nothing, or nothing. */
    void say(String title, String text) {
      bar.setTitle(title);
      bar.setText(text);
      overlay.refresh();
    }

    void captioned(Caption caption) {
      captionText = caption.text() == null ? "" : caption.text();
      captionHolds = caption.holds();
      captionMs = caption.readingMs();
    }

    // -- the engine's side: these block the thread of the run

    @Override
    public void section(int index, String title) {
      GuiExecutor.execute(
          () -> {
            section = index;
            note = null;
            clearCaption(true);
            render();
          });
    }

    @Override
    public Choice settle(boolean turnFollows) {
      // the caption was shown on the event dispatch thread before its verb answered
      boolean holds = captionHolds;
      captionHolds = false;
      if (finished || stopping) {
        return Choice.STOP;
      }
      if (!holds || turnFollows) {
        return Choice.NEXT;
      }
      return await(Mode.HOLD, pace == Pace.AUTO ? captionMs : 0, null, null);
    }

    @Override
    public Choice pause(long millis) {
      return finished || stopping ? Choice.STOP : await(Mode.HOLD, Math.max(1, millis), null, null);
    }

    @Override
    public void turn(long timeoutMillis) {
      turnChoice = null;
      GuiExecutor.execute(
          () -> {
            mode = Mode.TURN;
            render();
          });
    }

    @Override
    public Choice turnChoice() {
      return finished || stopping ? Choice.STOP : turnChoice;
    }

    @Override
    public void turnEnded() {
      GuiExecutor.execute(
          () -> {
            if (mode == Mode.TURN) {
              mode = Mode.WORKING;
              render();
            }
          });
    }

    @Override
    public Choice failed(String message, String hint, boolean canRestart) {
      if (finished || stopping) {
        return Choice.STOP;
      }
      boolean hinted = hint != null && !hint.isBlank();
      // the hint is written for the person; the message of the engine stays in the answer
      return await(Mode.FAILED, 0, hinted ? hint : message, null, canRestart);
    }

    @Override
    public void notRestored(List<String> what) {
      if (what == null || what.isEmpty()) {
        return;
      }
      GuiExecutor.execute(
          () -> {
            note = Messages.format("Guide.not_restored", String.join(", ", what));
            render();
          });
    }

    @Override
    public void onClose(Runnable task) {
      whenClosed = task;
    }

    @Override
    public void finish(boolean ok, String message) {
      finished = true;
      CompletableFuture<Choice> waiting = hold;
      if (waiting != null) {
        waiting.complete(Choice.STOP);
      }
      GuiExecutor.execute(
          () -> {
            stopTimer();
            clearCaption(false);
            mode = Mode.FINISHED;
            String title = null;
            if (stoppedByPerson) {
              title = Messages.getString("Guide.stopped");
            } else if (ok) {
              title = Messages.getString("Guide.finished");
            }
            bar.setTitle(title);
            bar.setText(title == null ? message : null);
            render();
          });
    }

    private volatile boolean stoppedByPerson;

    /** The person pressed Stop while a line was running. */
    private volatile boolean stopping;

    private boolean restartable = true;

    private Choice await(Mode held, long timerMs, String text, String title) {
      return await(held, timerMs, text, title, section > 0);
    }

    private Choice await(Mode held, long timerMs, String text, String title, boolean canRestart) {
      CompletableFuture<Choice> waiting = new CompletableFuture<>();
      hold = waiting;
      GuiExecutor.execute(
          () -> {
            mode = held;
            restartable = canRestart;
            if (text != null) {
              clearCaption(false);
              bar.setTitle(title);
              bar.setText(text);
            }
            startTimer(timerMs);
            render();
          });
      try {
        return waiting.get();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return Choice.STOP;
      } catch (ExecutionException e) {
        return Choice.STOP;
      } finally {
        hold = null;
        GuiExecutor.execute(
            () -> {
              stopTimer();
              if (mode == held) {
                mode = Mode.WORKING;
                if (held == Mode.FAILED) {
                  bar.setTitle(null);
                  bar.setText(null);
                }
                render();
              }
            });
      }
    }

    // -- the person's side (event dispatch thread)

    private void answer(Choice choice) {
      if (choice == Choice.STOP) {
        stoppedByPerson = true;
      }
      CompletableFuture<Choice> waiting = hold;
      if (waiting != null) {
        waiting.complete(choice);
      } else if (mode == Mode.TURN) {
        turnChoice = choice;
      } else if (choice == Choice.STOP) {
        // a line is running: the engine reads the stop at its next question
        stopping = true;
      }
    }

    private void startTimer(long millis) {
      stopTimer();
      if (millis <= 0) {
        return;
      }
      remaining = millis;
      resume();
    }

    private void resume() {
      deadline = System.currentTimeMillis() + remaining;
      timer = new Timer((int) Math.min(Integer.MAX_VALUE, remaining), _ -> answer(Choice.NEXT));
      timer.setRepeats(false);
      timer.start();
    }

    private void suspend() {
      if (timer != null) {
        timer.stop();
        timer = null;
        remaining = Math.max(1, deadline - System.currentTimeMillis());
      }
    }

    private void stopTimer() {
      if (timer != null) {
        timer.stop();
        timer = null;
      }
      remaining = 0;
    }

    /** The text of the last caption, which a callout shows away from the bar. */
    private String captionText = "";

    static final String NEXT = "next"; // NON-NLS
    static final String RESTART = "restart"; // NON-NLS
    static final String STOP = "stop"; // NON-NLS
    static final String CLOSE = "close"; // NON-NLS

    private boolean offersRestart() {
      return mode != Mode.WORKING
          && mode != Mode.FINISHED
          && section > 0
          && (mode != Mode.FAILED || restartable);
    }

    BarState state() {
      List<String> choices = new ArrayList<>();
      if (mode == Mode.FINISHED) {
        choices.add(CLOSE);
      } else {
        if (mode != Mode.WORKING) {
          choices.add(NEXT);
        }
        if (offersRestart()) {
          choices.add(RESTART);
        }
        choices.add(STOP);
      }
      String title = section > 0 && section <= sections.size() ? sections.get(section - 1) : "";
      return new BarState(
          mode.name().toLowerCase(java.util.Locale.ROOT),
          label,
          section,
          sections.size(),
          title,
          bar.text().isEmpty() && mode != Mode.FINISHED && mode != Mode.WORKING
              ? captionText
              : bar.text(),
          choices);
    }

    boolean press(String choice) {
      if (!state().choices().contains(choice)) {
        return false;
      }
      switch (choice) {
        case NEXT -> answer(Choice.NEXT);
        case RESTART -> answer(Choice.RESTART);
        case STOP -> answer(Choice.STOP);
        default -> close();
      }
      return true;
    }

    private static String keyText(String id) {
      ShortcutManager.ShortcutEntry entry = ShortcutManager.getInstance().getEntry(id);
      String text = entry == null ? null : entry.getShortcutText();
      return text == null || text.isBlank() ? null : text;
    }

    /** The header and the buttons the bar shows in its present state. */
    private void render() {
      StringBuilder head = new StringBuilder(header(label));
      if (section > 0 && section <= sections.size()) {
        head.append("  ·  ") // NON-NLS
            .append(Messages.format("Guide.counter", section, sections.size()))
            .append("  ")
            .append(sections.get(section - 1));
      }
      if (mode == Mode.TURN) {
        head.append("  ·  ").append(Messages.getString("Guide.turn")); // NON-NLS
      }
      if (note != null) {
        head.append("  ·  ").append(note); // NON-NLS
      }
      bar.setHeader(head.toString());

      List<JComponent> row = new ArrayList<>();
      primary = null;
      if (mode == Mode.FINISHED) {
        primary = GuidePane.button(Messages.common("close"), this::close);
        row.add(primary);
      } else {
        JButton stop = GuidePane.button(Messages.common("stop"), () -> answer(Choice.STOP));
        stop.setToolTipText(keyText(ShortcutManager.ID_GUIDE_STOP));
        row.add(stop);
        boolean held = mode != Mode.WORKING;
        if (offersRestart()) {
          row.add(
              GuidePane.button(
                  mode == Mode.FAILED
                      ? Messages.getString("Guide.again")
                      : Messages.getString("Guide.restart"),
                  () -> answer(Choice.RESTART)));
        }
        if (mode == Mode.HOLD && (timer != null || remaining > 0)) {
          boolean running = timer != null;
          row.add(
              GuidePane.button(
                  running ? Messages.getString("Guide.pause") : Messages.getString("Guide.resume"),
                  () -> {
                    if (timer != null) {
                      suspend();
                    } else {
                      resume();
                    }
                    render();
                  }));
        }
        primary =
            GuidePane.button(
                switch (mode) {
                  case TURN -> Messages.getString("Guide.skip");
                  case FAILED -> Messages.getString("Guide.go_on");
                  default -> Messages.getString("Guide.next");
                },
                () -> answer(Choice.NEXT));
        primary.setEnabled(held);
        primary.setToolTipText(keyText(ShortcutManager.ID_GUIDE_NEXT));
        row.add(primary);
      }
      bar.setButtons(row);
      overlay.refresh();
    }
  }
}
