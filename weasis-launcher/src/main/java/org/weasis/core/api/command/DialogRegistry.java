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

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.AbstractButton;
import javax.swing.JOptionPane;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.event.Event;
import org.weasis.core.api.event.EventBus;
import org.weasis.core.api.event.WeasisEvents;

/**
 * The dialogs that are open, for a caller that drives the application with commands and has no eyes
 * on the screen: each dialog gets an id, a kind and its options, so a command can list them ({@code
 * ui:dialogs}) and answer or close one ({@code ui:dialog}), and so a command that waits behind a
 * dialog can say so when it times out.
 *
 * <p>Two rules answer a dialog without a person. A command run with {@code -y} takes the default
 * answer of a question and acknowledges a message that open while it runs. On an <b>unattended</b>
 * instance ({@value #UNATTENDED_PROP}, set where nobody is at the screen: a container, a CI job) a
 * question that no {@code -y} covers is declined, a message is acknowledged and an input is closed,
 * each with a notice to the command that caused it. A dialog that is a window of its own
 * (preferences, print) is never closed by a rule.
 *
 * <p>The texts of a dialog (title, message, labels) may name a patient: this class keeps them, and
 * the verbs that report them apply the mask of the caller. Kinds, levels and option ids are not
 * texts.
 */
public final class DialogRegistry {

  private static final Logger LOGGER = LoggerFactory.getLogger(DialogRegistry.class);

  /**
   * Nobody is at the screen of this instance. Like every {@code weasis.commands.*} key, a link or a
   * remote configuration cannot set it.
   */
  public static final String UNATTENDED_PROP = "weasis.commands.unattended"; // NON-NLS

  /** The option ids of the standard option sets. */
  public static final String YES = "yes"; // NON-NLS

  public static final String NO = "no"; // NON-NLS
  public static final String OK = "ok"; // NON-NLS
  public static final String CANCEL = "cancel"; // NON-NLS

  private static final int MAX_RECENT = 20;

  private static final DialogRegistry GLOBAL = new DialogRegistry();

  /** What a dialog is to a caller. */
  public enum Kind {
    /** Several answers, one of them the default. */
    QUESTION,
    /** One answer: the dialog only has to be acknowledged. */
    MESSAGE,
    /** A value to type or to choose. */
    INPUT,
    /** A window of its own (preferences, print): it can only be closed. */
    WINDOW;

    public String id() {
      return name().toLowerCase(Locale.ROOT);
    }
  }

  /** How a dialog ended. */
  public enum Outcome {
    /** The default answer, taken for a command run with {@code -y}. */
    ACCEPTED,
    /** Closed without an answer because nobody is at the screen. */
    DECLINED,
    /** A message closed by a rule. */
    ACKNOWLEDGED,
    /** Answered by {@code ui:dialog --answer}. */
    ANSWERED,
    /** Closed by {@code ui:dialog --close}. */
    CLOSED_BY_COMMAND,
    /** Closed by the person, or by the application. */
    CLOSED;

    public String id() {
      return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
  }

  /**
   * One answer of a dialog.
   *
   * @param id {@code yes}, {@code no}, {@code ok} or {@code cancel} for the standard sets, {@code
   *     option-<n>} for the others
   * @param label the text of the button
   * @param preferred whether it is the default answer
   */
  public record Option(String id, String label, boolean preferred) {}

  /**
   * A dialog as a caller sees it.
   *
   * @param level {@code error}, {@code warning}, {@code information}, {@code question} or {@code
   *     plain} for an option pane, null for a window
   * @param type the class of the dialog, the stable name of a window
   * @param command the command that was running when the dialog opened, or null
   */
  public record Entry(
      int id,
      Kind kind,
      boolean modal,
      String level,
      String type,
      String title,
      String message,
      List<Option> options,
      String command) {

    public Entry {
      options = options == null ? List.of() : List.copyOf(options);
    }

    public Optional<Option> preferred() {
      return options.stream().filter(Option::preferred).findFirst();
    }

    /** The kind, the level and the option ids: what can be said of a dialog without its texts. */
    public String summary() {
      StringBuilder text = new StringBuilder("dialog ").append(id).append(", ").append(kind.id());
      if (kind == Kind.WINDOW) {
        text.append(' ').append(type);
      } else if (level != null && !level.equals(kind.id())) {
        text.append(", ").append(level);
      }
      if (!options.isEmpty()) {
        text.append(", options ");
        for (int i = 0; i < options.size(); i++) {
          Option option = options.get(i);
          text.append(i == 0 ? "" : "/").append(option.id()).append(option.preferred() ? "*" : "");
        }
      }
      return text.toString();
    }
  }

  /** A dialog that ended. */
  public record Ended(Entry entry, Outcome outcome, String option) {}

  /** What an option pane holds: read apart from any window, so it can be tested without one. */
  record Pane(Kind kind, String level, String message, List<Option> options, List<Object> values) {}

  private record Live(Dialog dialog, JOptionPane pane, Entry entry, List<Object> values) {}

  private final Map<Dialog, Live> open = new IdentityHashMap<>();
  private final Map<Dialog, Ended> ending = new IdentityHashMap<>();
  private final Deque<Ended> recent = new ArrayDeque<>();
  private final Map<CommandContext, String> running = new ConcurrentHashMap<>();
  private final Map<CommandContext, Watch> watches = new ConcurrentHashMap<>();

  /** The watch of the call that waits for the command of this thread, if a call does. */
  static final ScopedValue<Watch> WATCH = ScopedValue.newInstance();

  /**
   * What the call that waits for a command is told when the command opens a modal window of its
   * own: the call returns then, since such a window stays until somebody closes it. Only the
   * command the call started is watched, not the commands that one runs.
   */
  static final class Watch {
    private final CompletableFuture<Entry> opened = new CompletableFuture<>();
    private final AtomicBoolean claimed = new AtomicBoolean();

    CompletableFuture<Entry> opened() {
      return opened;
    }
  }

  private int nextId = 1;
  private boolean installed;

  private DialogRegistry() {}

  public static DialogRegistry global() {
    return GLOBAL;
  }

  /** Whether this instance runs where nobody is at the screen. */
  public static boolean isUnattended() {
    return Boolean.getBoolean(UNATTENDED_PROP);
  }

  /** Starts watching the dialogs; does nothing without a display. */
  public synchronized void install() {
    if (installed || GraphicsEnvironment.isHeadless()) {
      return;
    }
    installed = true;
    Toolkit.getDefaultToolkit()
        .addAWTEventListener(
            this::eventDispatched, AWTEvent.WINDOW_EVENT_MASK | AWTEvent.COMPONENT_EVENT_MASK);
    if (isUnattended()) {
      LOGGER.info(
          "Unattended instance ({}): questions are declined unless a command asks for the"
              + " default answer, messages are acknowledged",
          UNATTENDED_PROP);
    }
  }

  /** A command starts: a dialog that opens while it runs is its doing. */
  void commandStarted(CommandContext context, String command) {
    running.put(context, command);
    if (WATCH.isBound() && WATCH.get().claimed.compareAndSet(false, true)) {
      watches.put(context, WATCH.get());
    }
  }

  void commandFinished(CommandContext context) {
    running.remove(context);
    watches.remove(context);
  }

  /** The dialogs that are open, oldest first. */
  public synchronized List<Entry> entries() {
    return open.values().stream().map(Live::entry).toList();
  }

  /** The last dialogs that ended, oldest first. */
  public synchronized List<Ended> recent() {
    return List.copyOf(recent);
  }

  /** The modal dialogs that are open: what a command may be waiting behind. */
  public synchronized List<Entry> blocking() {
    return open.values().stream().map(Live::entry).filter(Entry::modal).toList();
  }

  /**
   * The error of a command that timed out: it names the modal dialog it may be waiting behind and
   * the commands that deal with it.
   */
  public CommandError timeout(String message) {
    List<Entry> blocking = blocking();
    if (blocking.isEmpty()) {
      return CommandError.of(CommandError.TIMEOUT, message);
    }
    Entry last = blocking.getLast();
    List<String> next = new ArrayList<>();
    next.add("ui:dialogs"); // NON-NLS
    if (last.kind() == Kind.QUESTION || last.kind() == Kind.MESSAGE) {
      next.add("ui:dialog --id " + last.id() + " --accept"); // NON-NLS
    }
    next.add("ui:dialog --id " + last.id() + " --close"); // NON-NLS
    return new CommandError(
        CommandError.TIMEOUT,
        message + " while a dialog is open (" + last.summary() + ")",
        null,
        null,
        null,
        null,
        next);
  }

  /**
   * The result of a command that opened a modal window of its own and is still behind it: the call
   * returns with the dialog instead of waiting for its timeout. What the command does once the
   * window closes is not reported to this caller.
   */
  public CommandResult waiting(Entry entry) {
    String close = "ui:dialog --id " + entry.id() + " --close"; // NON-NLS
    JsonWriter json = new JsonWriter();
    json.beginObject()
        .name("waiting") // NON-NLS
        .value(true)
        .name("dialog") // NON-NLS
        .beginObject()
        .name("id") // NON-NLS
        .value(entry.id())
        .name("kind") // NON-NLS
        .value(entry.kind().id())
        .name("type") // NON-NLS
        .value(entry.type())
        .name("modal") // NON-NLS
        .value(entry.modal())
        .endObject()
        .name("close") // NON-NLS
        .value(close)
        .endObject();
    return CommandResult.ok(json.toString())
        .withNotice(
            "The command opened a window and returns while it is open ("
                + entry.summary()
                + "): close it with "
                + close);
  }

  /**
   * Answers an open question or message with one of its options. To be called on the event dispatch
   * thread.
   *
   * @param option an option id, or null for the default one
   * @return the option taken
   * @throws CommandFailure when the dialog is unknown, takes no answer or has no such option
   */
  public Option answer(int id, String option) {
    Live live = live(id);
    Entry entry = live.entry();
    if (live.pane() == null || entry.kind() == Kind.WINDOW || entry.kind() == Kind.INPUT) {
      throw new CommandFailure(
          CommandError.of(
              CommandError.NOT_APPLICABLE,
              "Dialog " + id + " is a " + entry.kind().id() + ": it can only be closed (--close)"));
    }
    int index = -1;
    for (int i = 0; i < entry.options().size(); i++) {
      Option candidate = entry.options().get(i);
      if (option == null ? candidate.preferred() : candidate.id().equalsIgnoreCase(option)) {
        index = i;
        break;
      }
    }
    if (index < 0) {
      throw new CommandFailure(
          CommandError.invalidValue(
              "Dialog "
                  + id
                  + " has no option '"
                  + option
                  + "'; its options: "
                  + entry.options().stream().map(Option::id).toList(),
              "--answer", // NON-NLS
              null));
    }
    Option taken = entry.options().get(index);
    end(live, Outcome.ANSWERED, taken.id());
    live.pane().setValue(live.values().get(index));
    return taken;
  }

  /**
   * Closes an open dialog as its close button would. To be called on the event dispatch thread.
   *
   * @return whether the dialog is gone; a dialog may refuse to close
   */
  public boolean close(int id) {
    Live live = live(id);
    end(live, Outcome.CLOSED_BY_COMMAND, null);
    closeWindow(live.dialog());
    boolean gone = !live.dialog().isShowing();
    if (!gone) {
      synchronized (this) {
        ending.remove(live.dialog());
      }
    }
    return gone;
  }

  private synchronized Live live(int id) {
    return open.values().stream()
        .filter(l -> l.entry().id() == id)
        .findFirst()
        .orElseThrow(
            () -> CommandFailure.unknownHandle("No open dialog " + id, "ui:dialogs")); // NON-NLS
  }

  private void eventDispatched(AWTEvent event) {
    if (!(event.getSource() instanceof Dialog dialog)) {
      return;
    }
    switch (event.getID()) {
      case WindowEvent.WINDOW_OPENED, ComponentEvent.COMPONENT_SHOWN -> opened(dialog);
      case WindowEvent.WINDOW_CLOSED, ComponentEvent.COMPONENT_HIDDEN -> closed(dialog);
      default -> {
        // moves and resizes
      }
    }
  }

  private void opened(Dialog dialog) {
    Live live;
    CommandContext context;
    synchronized (this) {
      if (open.containsKey(dialog) || !dialog.isShowing()) {
        return;
      }
      context = owner();
      String command = context == null ? null : running.get(context);
      JOptionPane pane = find(dialog);
      int id = nextId++;
      Entry entry;
      List<Object> values;
      if (pane == null) {
        entry =
            new Entry(
                id,
                Kind.WINDOW,
                dialog.isModal(),
                null,
                dialog.getClass().getSimpleName(),
                dialog.getTitle(),
                null,
                List.of(),
                command);
        values = List.of();
      } else {
        Pane read = read(pane);
        entry =
            new Entry(
                id,
                read.kind(),
                dialog.isModal(),
                read.level(),
                dialog.getClass().getSimpleName(),
                dialog.getTitle(),
                read.message(),
                read.options(),
                command);
        values = read.values();
      }
      live = new Live(dialog, pane, entry, values);
      open.put(dialog, live);
    }
    publish(live.entry(), "opened", null); // NON-NLS
    LOGGER.info("Dialog opened: {}", live.entry().summary());
    rule(live, context);
    if (context != null && live.entry().kind() == Kind.WINDOW && live.entry().modal()) {
      Watch watch = watches.remove(context);
      if (watch != null) {
        // the call returns now: the command is no longer one a later dialog can belong to
        running.remove(context);
        watch.opened.complete(live.entry());
      }
    }
  }

  /** Applies the rules that answer a dialog without a person. */
  private void rule(Live live, CommandContext context) {
    Entry entry = live.entry();
    boolean yes = context != null && context.assumeYes();
    boolean unattended = isUnattended();
    switch (entry.kind()) {
      case QUESTION -> {
        if (yes) {
          Option taken = entry.preferred().orElse(entry.options().getFirst());
          int index = entry.options().indexOf(taken);
          notice(context, "Took the default answer '" + taken.id() + "' (" + entry.summary() + ")");
          end(live, Outcome.ACCEPTED, taken.id());
          EventQueue.invokeLater(() -> live.pane().setValue(live.values().get(index)));
        } else if (unattended) {
          declined(context, entry, true);
          end(live, Outcome.DECLINED, null);
          EventQueue.invokeLater(() -> closeWindow(live.dialog()));
        }
      }
      case MESSAGE -> {
        if (yes || unattended) {
          notice(context, "A message was shown and acknowledged (" + entry.summary() + ")");
          end(live, Outcome.ACKNOWLEDGED, null);
          EventQueue.invokeLater(() -> closeWindow(live.dialog()));
        }
      }
      case INPUT -> {
        if (unattended) {
          declined(context, entry, false);
          end(live, Outcome.DECLINED, null);
          EventQueue.invokeLater(() -> closeWindow(live.dialog()));
        }
      }
      case WINDOW -> {
        // a window of its own is what the caller asked to see
      }
    }
  }

  /** The command did not get its answer: it fails, whatever its code makes of a closed dialog. */
  private static void declined(CommandContext context, Entry entry, boolean question) {
    String text =
        (question ? "A question was declined" : "A dialog asking for a value was closed")
            + ", nobody being at the screen ("
            + entry.summary()
            + ")";
    if (context != null) {
      // the error of the command says it: no notice on top
      context.addDeclined(entry.summary(), question);
    }
    LOGGER.info(text);
  }

  private static void notice(CommandContext context, String text) {
    if (context != null) {
      context.addDialogNotice(text);
    }
    LOGGER.info(text);
  }

  /**
   * The command a dialog belongs to: the one bound to this thread when the dialog opens inside its
   * task, else, where nobody is at the screen, the only command that is running.
   */
  private CommandContext owner() {
    if (CommandContext.isBound()) {
      return CommandContext.current();
    }
    if (isUnattended() && running.size() == 1) {
      return running.keySet().iterator().next();
    }
    return null;
  }

  private synchronized void end(Live live, Outcome outcome, String option) {
    ending.put(live.dialog(), new Ended(live.entry(), outcome, option));
  }

  private void closed(Dialog dialog) {
    Ended ended;
    synchronized (this) {
      Live live = open.remove(dialog);
      if (live == null) {
        return;
      }
      ended = ending.remove(dialog);
      if (ended == null) {
        ended = new Ended(live.entry(), Outcome.CLOSED, null);
      }
      recent.addLast(ended);
      while (recent.size() > MAX_RECENT) {
        recent.removeFirst();
      }
    }
    publish(ended.entry(), ended.outcome().id(), ended.option());
  }

  private static void publish(Entry entry, String state, String option) {
    Event.Builder event =
        Event.of(WeasisEvents.UI_DIALOG)
            .put("id", entry.id()) // NON-NLS
            .put("state", state) // NON-NLS
            .put("kind", entry.kind().id()) // NON-NLS
            .put("modal", entry.modal()); // NON-NLS
    if (entry.level() != null) {
      event.put("level", entry.level()); // NON-NLS
    }
    if (entry.command() != null) {
      event.put("command", entry.command()); // NON-NLS
    }
    if (option != null) {
      event.put("option", option); // NON-NLS
    }
    if (entry.title() != null && !entry.title().isBlank()) {
      event.identity("title", entry.title(), Event.FREE_TEXT); // NON-NLS
    }
    EventBus.global().publish(event);
  }

  private static void closeWindow(Dialog dialog) {
    if (dialog.isShowing()) {
      dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING));
    }
  }

  private static JOptionPane find(Container container) {
    for (Component child : container.getComponents()) {
      if (child instanceof JOptionPane pane) {
        return pane;
      }
      if (child instanceof Container nested) {
        JOptionPane pane = find(nested);
        if (pane != null) {
          return pane;
        }
      }
    }
    return null;
  }

  /** The kind, the level, the message and the options of an option pane. */
  static Pane read(JOptionPane pane) {
    String level =
        switch (pane.getMessageType()) {
          case JOptionPane.ERROR_MESSAGE -> "error"; // NON-NLS
          case JOptionPane.WARNING_MESSAGE -> "warning"; // NON-NLS
          case JOptionPane.INFORMATION_MESSAGE -> "information"; // NON-NLS
          case JOptionPane.QUESTION_MESSAGE -> "question"; // NON-NLS
          default -> "plain"; // NON-NLS
        };
    Map<String, Object> answers = new LinkedHashMap<>();
    Map<String, String> labels = new LinkedHashMap<>();
    Object[] custom = pane.getOptions();
    if (custom != null && custom.length > 0) {
      for (int i = 0; i < custom.length; i++) {
        String id = "option-" + (i + 1); // NON-NLS
        answers.put(id, custom[i]);
        labels.put(id, label(custom[i]));
      }
    } else {
      switch (pane.getOptionType()) {
        case JOptionPane.YES_NO_OPTION -> {
          answers.put(YES, JOptionPane.YES_OPTION);
          answers.put(NO, JOptionPane.NO_OPTION);
        }
        case JOptionPane.YES_NO_CANCEL_OPTION -> {
          answers.put(YES, JOptionPane.YES_OPTION);
          answers.put(NO, JOptionPane.NO_OPTION);
          answers.put(CANCEL, JOptionPane.CANCEL_OPTION);
        }
        case JOptionPane.OK_CANCEL_OPTION -> {
          answers.put(OK, JOptionPane.OK_OPTION);
          answers.put(CANCEL, JOptionPane.CANCEL_OPTION);
        }
        default -> answers.put(OK, JOptionPane.OK_OPTION);
      }
      answers.keySet().forEach(id -> labels.put(id, null));
    }
    // The default answer is the initial value of the pane, else the first option: the button that
    // gets the focus, which is the one the Enter key takes.
    Object initial = pane.getInitialValue();
    List<Object> values = new ArrayList<>(answers.values());
    int preferred = initial == null ? -1 : values.indexOf(initial);
    if (preferred < 0) {
      preferred = 0;
    }
    List<Option> options = new ArrayList<>();
    int index = 0;
    for (Map.Entry<String, String> label : labels.entrySet()) {
      options.add(new Option(label.getKey(), label.getValue(), index == preferred));
      index++;
    }
    Kind kind;
    if (pane.getWantsInput()) {
      kind = Kind.INPUT;
    } else {
      kind = options.size() > 1 ? Kind.QUESTION : Kind.MESSAGE;
    }
    Object message = pane.getMessage();
    return new Pane(kind, level, message instanceof String text ? text : null, options, values);
  }

  private static String label(Object option) {
    if (option instanceof AbstractButton button) {
      return button.getText();
    }
    return option instanceof Component ? null : String.valueOf(option);
  }
}
