/*
 * Copyright (c) 2025 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.command;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.pf4j.PluginManager;
import org.pf4j.PluginWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.event.Event;
import org.weasis.core.api.event.EventBus;
import org.weasis.core.api.event.EventCatalog;
import org.weasis.core.api.event.EventCommands;
import org.weasis.core.api.event.EventFilter;
import org.weasis.core.api.event.EventType;
import org.weasis.core.api.event.WeasisEvents;
import org.weasis.launcher.CommandProtocol;
import org.weasis.pref.PlatformDirectories;

/**
 * Dispatches {@code namespace:verb} commands to the plugin {@link CommandExtension}s. Every
 * execution runs under a {@link CommandContext}; remote origins are checked against the {@link
 * RemotePolicy} and written to the {@link CommandAudit}.
 */
public class CommandManager {
  private static final Logger LOGGER = LoggerFactory.getLogger(CommandManager.class);

  public static final String HELP = "help"; // NON-NLS
  private static final String MARKDOWN_OPTION = "--markdown"; // NON-NLS
  private static final String JSON_OPTION = "--json"; // NON-NLS

  /** Help option printing the instructions an agent needs to drive this instance. */
  public static final String AGENT_OPTION = "--agent"; // NON-NLS

  /** Help option listing only the bare names of a level, comma-separated. */
  public static final String NAMES_OPTION = "--names"; // NON-NLS

  /**
   * Help option rendering a level as a {@link CommandHelp#index(String, List) parsable index}, used
   * by the {@code weasis-cli} help browser.
   */
  public static final String INDEX_OPTION = "--index"; // NON-NLS

  /**
   * Help option keeping only the namespaces relevant for the viewer type selected now ({@link
   * CommandExtension#isRelevantFor}), a smaller surface for an agent.
   */
  public static final String CONTEXT_OPTION = "--context"; // NON-NLS

  /**
   * Version of the command surface, independent of the application version: the minor grows with
   * additive changes (a verb, an option, a JSON key), the major with breaking ones. A verb or an
   * option is never removed within a major; a renamed one keeps its old name as a deprecated alias.
   */
  public static final String API_VERSION = "2.68"; // NON-NLS

  /** Namespace of the event verbs and of the audit lines of the event stream. */
  public static final String EVENTS = "events"; // NON-NLS

  /** The help leaf listing the terms of the command surface: {@code help glossary [term]}. */
  public static final String GLOSSARY = "glossary"; // NON-NLS

  /** The help leaf listing the value types and their producers: {@code help types [type]}. */
  public static final String TYPES = "types"; // NON-NLS

  private static volatile Supplier<String> viewerType = () -> null; // NOSONAR replaced as a whole

  private final PluginManager pluginManager;
  private final ConcurrentMap<String, CommandExtension> commands;

  /** Namespace spelling of an earlier major to the namespace it reaches today. */
  private final ConcurrentMap<String, String> namespaceAliases;

  private final CommandAudit audit;

  /** The policy of the configuration: file, properties, defaults; what a user layer builds on. */
  private final CommandPolicy basePolicy;

  /** The policy in force; the preference page may open or close what the site did not lock. */
  private volatile CommandPolicy policy; // NOSONAR immutable record, replaced as a whole

  private volatile String policySource;
  private final EventBus bus;

  private static volatile CommandManager current; // NOSONAR only the reference is published

  /** What runs once the manager of the instance exists; the core registers its policy layer. */
  private static final List<java.util.function.Consumer<CommandManager>> ON_CURRENT =
      new java.util.concurrent.CopyOnWriteArrayList<>();

  /** The terms of the platform and of the registered namespaces. */
  private volatile Glossary glossary = Glossary.core(); // NOSONAR copied on write

  /** The semantic types of the registered namespaces with their producers; built after loading. */
  private volatile TypeCatalog types = TypeCatalog.of(Map.of()); // NOSONAR built then never changed

  private final java.util.concurrent.atomic.AtomicInteger remoteStreams =
      new java.util.concurrent.atomic.AtomicInteger();

  public CommandManager(PluginManager pluginManager) {
    this(
        pluginManager,
        new CommandPolicy.Loaded(CommandPolicy.fromSystemProperties(), "properties")); // NON-NLS
  }

  /** The manager of an instance, with the policy its configuration describes. */
  public CommandManager(PluginManager pluginManager, CommandPolicy.Loaded loaded) {
    this(
        pluginManager,
        new CommandAudit(
            PlatformDirectories.get(PlatformDirectories.BaseDir.STATE).resolve("audit")), // NON-NLS
        loaded.policy(),
        EventBus.global(),
        loaded.source());
  }

  public CommandManager(PluginManager pluginManager, CommandAudit audit, RemotePolicy remote) {
    this(pluginManager, audit, withRemote(remote));
  }

  public CommandManager(PluginManager pluginManager, CommandAudit audit, CommandPolicy policy) {
    this(pluginManager, audit, policy, EventBus.global());
  }

  public CommandManager(
      PluginManager pluginManager, CommandAudit audit, CommandPolicy policy, EventBus bus) {
    this(pluginManager, audit, policy, bus, "properties"); // NON-NLS
  }

  private CommandManager(
      PluginManager pluginManager,
      CommandAudit audit,
      CommandPolicy policy,
      EventBus bus,
      String policySource) {
    this.pluginManager = pluginManager;
    this.commands = new ConcurrentHashMap<>();
    this.namespaceAliases = new ConcurrentHashMap<>();
    this.audit = audit;
    this.basePolicy = policy;
    this.policy = policy;
    this.policySource = policySource;
    this.bus = bus;
    loadCommands();
    current = this;
    ON_CURRENT.forEach(hook -> hook.accept(this));
  }

  /** The bus the events of this instance go through. */
  public EventBus eventBus() {
    return bus;
  }

  private static CommandPolicy withRemote(RemotePolicy remote) {
    CommandPolicy defaults = CommandPolicy.defaults();
    return new CommandPolicy(
        remote,
        defaults.files(),
        defaults.network(),
        defaults.assumeYesAllowed(),
        defaults.shutdownAllowed(),
        defaults.pixelAttestAllowed(),
        defaults.locked());
  }

  /** What this instance allows a remote caller to do. */
  public CommandPolicy policy() {
    return policy;
  }

  /** The policy of the configuration alone, before any change made in the preferences. */
  public CommandPolicy basePolicy() {
    return basePolicy;
  }

  /** Where the policy comes from: the file, the properties, the defaults, the preferences. */
  public String policySource() {
    return policySource;
  }

  /**
   * Replaces the policy in force, for the preference page: refused when the configuration locks it.
   * Every change is logged with its source, since it decides what an agent may do.
   */
  public boolean updatePolicy(CommandPolicy updated, String source) {
    if (basePolicy.locked()) {
      LOGGER.warn("Command policy locked by the configuration: change from {} refused", source);
      return false;
    }
    this.policy = updated;
    this.policySource = source;
    JsonWriter out = new JsonWriter();
    updated.write(out);
    LOGGER.info("Command policy updated by {}: {}", source, out);
    return true;
  }

  /** The manager of this instance, null before it exists. */
  public static CommandManager current() {
    return current;
  }

  /**
   * Runs {@code hook} with the manager of the instance: now when it exists, else as soon as it is
   * created (the manager is built when the first command arrives, after the plugins started).
   */
  public static void onCurrent(java.util.function.Consumer<CommandManager> hook) {
    ON_CURRENT.add(hook);
    CommandManager manager = current;
    if (manager != null) {
      hook.accept(manager);
    }
  }

  private void loadCommands() {
    List<CommandExtension> extensions =
        new ArrayList<>(List.of(new ScriptCommands(this), new EventCommands(bus)));
    extensions.addAll(pluginManager.getExtensions(CommandExtension.class));
    LOGGER.info("Loading {} command extensions", extensions.size());

    for (CommandExtension extension : extensions) {
      String namespace = extension.getNamespace();
      String refusal = ownership(extension, namespace);
      if (refusal != null) {
        LOGGER.warn("Command namespace {} refused: {}", namespace, refusal);
        continue;
      }
      if (commands.putIfAbsent(namespace, extension) == null) {
        LOGGER.info("Registered command namespace: {}", namespace);
        extension.getNamespaceAliases().forEach(alias -> namespaceAliases.put(alias, namespace));
        bus.catalog().declare(extension.getEventTypes());
        declareTerms(namespace, extension);
      } else {
        LOGGER.warn("Command namespace already registered: {}", namespace);
      }
    }
    types = TypeCatalog.of(commands);
    List<String> holes = types.handlesWithoutProducer();
    if (!holes.isEmpty()) {
      LOGGER.warn("Handle types consumed by a verb and produced by none: {}", holes);
    }
  }

  /** Adds the terms of a namespace to the glossary; a term redefined is refused, not the verbs. */
  private synchronized void declareTerms(String namespace, CommandExtension extension) {
    List<Term> terms;
    try {
      terms = extension.getTerms();
    } catch (RuntimeException e) {
      LOGGER.warn("The glossary of {} cannot be read", namespace, e);
      return;
    }
    if (terms.isEmpty()) {
      return;
    }
    // copy on write: a reader never sees the glossary while it changes
    Glossary updated = glossary.copy();
    for (Term term : terms) {
      // term by term: one refused word does not take the following ones with it
      try {
        updated.add(List.of(term), namespace);
      } catch (IllegalArgumentException e) {
        LOGGER.warn("Glossary of {} refused: {}", namespace, e.getMessage());
      }
    }
    glossary = updated;
  }

  /** The glossary of the command surface: the terms of the platform and of every namespace. */
  public Glossary glossary() {
    return glossary;
  }

  /** The semantic types of the command surface with their producers and consumers. */
  public TypeCatalog types() {
    return types;
  }

  /**
   * The consistency checks of a plugin's namespace (M5 of the plugin manager): a plugin that is not
   * part of the package registers verbs only in the namespaces its manifest declares ({@code
   * Weasis-Namespaces}), never in a namespace of the package, and its verbs need no capability the
   * manifest does not declare ({@code Weasis-Capabilities}). Null when the namespace may be
   * registered, else the reason.
   */
  String ownership(CommandExtension extension, String namespace) {
    if (!(pluginManager instanceof org.weasis.plugin.WeasisPluginManager manager)) {
      return null;
    }
    PluginWrapper wrapper = manager.whichPlugin(extension.getClass());
    if (wrapper == null
        || manager.getGate() == null
        || manager.getGate().isPackage(wrapper.getPluginPath())) {
      return null;
    }
    java.util.Set<String> declared =
        org.weasis.plugin.manager.PluginGate.namespacesOf(wrapper.getDescriptor());
    if (!declared.contains(namespace.toLowerCase(java.util.Locale.ROOT))) {
      return "the plugin "
          + wrapper.getPluginId()
          + " does not declare the namespace "
          + namespace
          + " (Weasis-Namespaces)";
    }
    CommandExtension owner = commands.get(namespace);
    if (owner != null) {
      PluginWrapper other = manager.whichPlugin(owner.getClass());
      return "the namespace "
          + namespace
          + " belongs to "
          + (other == null ? "the application" : other.getPluginId());
    }
    java.util.List<String> declaredCapabilities =
        org.weasis.plugin.manager.PluginGate.capabilitiesOf(wrapper.getDescriptor());
    Object model = extension.getCommandModel();
    if (model != null) {
      for (picocli.CommandLine.Model.CommandSpec spec : CommandModel.verbSpecs(model)) {
        for (Capability needed : CommandModel.capabilities(spec)) {
          if (!declaredCapabilities.contains(needed.name())) {
            return "the verb "
                + spec.name()
                + " needs the capability "
                + needed.name()
                + " which the plugin does not declare (Weasis-Capabilities)";
          }
        }
      }
    }
    return null;
  }

  public void reloadCommands() {
    commands.clear();
    namespaceAliases.clear();
    loadCommands();
  }

  /** Runs one command string from the launch arguments and prints its body on the console. */
  public void executeCommand(String commandString) {
    executeCommand(commandString, CommandOrigin.LAUNCH_ARGS);
  }

  public void executeCommand(String commandString, CommandOrigin origin) {
    CommandResult result = run(commandString, origin);
    if (!result.body().isEmpty()) {
      System.out.print(result.body()); // NOSONAR command console output
      if (!result.body().endsWith("\n")) {
        System.out.println(); // NOSONAR command console output
      }
    }
    if (!result.isOk()) {
      LOGGER.warn("Command '{}' returned {}: {}", commandString, result.status(), result.error());
    }
  }

  public void executeCommands(List<String> commands) {
    executeCommands(commands, CommandOrigin.LAUNCH_ARGS);
  }

  public void executeCommands(List<String> commands, CommandOrigin origin) {
    if (commands == null) {
      return;
    }
    for (String command : commands) {
      executeCommand(command, origin);
    }
  }

  /** Parses a quoted command string and runs it. */
  public CommandResult run(String commandString, CommandOrigin origin) {
    if (commandString == null || commandString.isBlank()) {
      return CommandResult.usage("Empty command");
    }
    return run(Arrays.asList(parseCommandString(commandString)), origin);
  }

  /**
   * Runs {@code argv}: the first token is {@code namespace:verb} or {@code namespace} followed by
   * the verb, the rest are the verb's arguments.
   */
  public CommandResult run(List<String> argv, CommandOrigin origin) {
    return run(argv, origin, false);
  }

  /** Runs {@code argv}; {@code assumeYes} answers yes to the confirmations the verb would ask. */
  public CommandResult run(List<String> argv, CommandOrigin origin, boolean assumeYes) {
    return run(argv, origin, assumeYes, null, null);
  }

  /** What a command got when it ran as a {@code weasis://} link would run it. */
  public record LinkOutcome(CommandResult result, CommandError error) {}

  /**
   * Runs one command as a {@code weasis://} link would: under the link rules, with its line in the
   * audit file, so that a script can check what a link may do without a browser. The rules of the
   * caller hold as well: a remote caller gets nothing through this that it would not get itself.
   *
   * @param caller the origin of whoever asks
   * @return the result of the command and, when it did not run, the error with its code and policy
   */
  public LinkOutcome runAsLink(String commandString, CommandOrigin caller) {
    java.util.concurrent.atomic.AtomicReference<CommandError> error =
        new java.util.concurrent.atomic.AtomicReference<>();
    if (commandString == null || commandString.isBlank()) {
      return new LinkOutcome(
          CommandResult.usage("Empty command"),
          CommandError.of(CommandError.USAGE, "Empty command"));
    }
    CommandResult result =
        run(
            Arrays.asList(parseCommandString(commandString)),
            CommandOrigin.URI,
            false,
            caller,
            error);
    return new LinkOutcome(result, error.get());
  }

  private CommandResult run(
      List<String> argv,
      CommandOrigin origin,
      boolean assumeYes,
      CommandOrigin onBehalfOf,
      java.util.concurrent.atomic.AtomicReference<CommandError> described) {
    if (argv == null || argv.isEmpty()) {
      return CommandResult.usage("Empty command");
    }
    Target target = Target.parse(argv);
    if (HELP.equals(target.namespace())) {
      // what a caller looked up before it chose a command is part of a full trace
      return traced(origin, HELP, target, help(target, origin));
    }
    String namespace = resolve(target.namespace());
    CommandExtension extension = commands.get(namespace);
    if (extension == null) {
      CommandError unknown =
          CommandError.of(
              CommandError.UNKNOWN_COMMAND,
              "Unknown command namespace '"
                  + target.namespace()
                  + "'. Available: "
                  + namespaceNames());
      describe(described, unknown);
      return traced(
          origin,
          target.namespace(),
          target,
          failed(origin, CommandResult.USAGE, unknown, target.namespace()));
    }
    if ((origin == CommandOrigin.REMOTE || onBehalfOf == CommandOrigin.REMOTE)
        && !isRemotable(namespace, extension)) {
      CommandError closed =
          new CommandError(
              CommandError.REFUSED_BY_POLICY,
              "Namespace '" + target.namespace() + "' is not available from a remote origin",
              null,
              null,
              null,
              "remote.namespaces", // NON-NLS
              List.of());
      describe(described, closed);
      return traced(
          origin,
          namespace,
          target,
          failed(origin, CommandResult.FORBIDDEN, closed, namespace + ":" + target.verb()));
    }

    if (origin == CommandOrigin.URI
        && !org.weasis.pref.LinkCommands.isAllowed(namespace, target.verb())) {
      LOGGER.warn("Refuse the command {}:{} from a link", namespace, target.verb());
      CommandError closed =
          new CommandError(
              CommandError.REFUSED_BY_POLICY,
              "Namespace '"
                  + target.namespace()
                  + "' is not available from a weasis:// link or a configuration service",
              null,
              null,
              null,
              org.weasis.pref.LinkCommands.P_SCOPES,
              List.of());
      describe(described, closed);
      CommandResult refused =
          failed(origin, CommandResult.FORBIDDEN, closed, namespace + ":" + target.verb());
      // whoever wrote the link is not at the workstation: the site reads what it tried here
      audit.record(origin, namespace, target.verb(), target.args(), refused, 0);
      return refused;
    }

    if (origin == CommandOrigin.REMOTE && !CommandContext.isNested()) {
      // the steps of a script share the script's transaction
      remoteBatchBoundary(namespace, target.verb());
    }
    // A confirmation answers a question of the viewer, never a question of the policy
    boolean yes = assumeYes && (policy.assumeYesAllowed() || origin != CommandOrigin.REMOTE);
    CommandContext context = new CommandContext(origin, yes, policy, onBehalfOf);
    long start = System.nanoTime();
    CommandResult result;
    // a dialog that opens while the command runs is its doing: see DialogRegistry
    DialogRegistry.global().commandStarted(context, namespace + ":" + target.verb());
    try {
      result =
          CommandContext.runWith(
              context, () -> extension.run(target.verb(), target.args(), origin));
    } catch (Throwable e) { // NOSONAR EDT Errors are rethrown here and must not kill the launcher
      LOGGER.error("Error executing command {}", target, e);
      result = CommandResult.error(e.getMessage() == null ? e.toString() : e.getMessage());
    } finally {
      DialogRegistry.global().commandFinished(context);
    }
    result = result.withFiles(context.files());
    result = declined(result, context);
    if (result.isOk()) {
      // a failure carries every notice in its body; a success gets those of the dialogs here
      for (String notice : context.dialogNotices()) {
        result = result.withNotice(notice);
      }
    }
    if (!result.isOk()) {
      describe(
          described,
          context.error() != null
              ? context.error()
              : CommandError.of(codeOf(result.status()), firstLine(result.error())));
    }
    if (origin == CommandOrigin.REMOTE) {
      // The caller learns the current spelling without its command breaking (decision of 5.0).
      if (!namespace.equals(target.namespace())) {
        String notice =
            "'"
                + target.namespace()
                + ":' is the earlier spelling of '"
                + namespace
                + ":' and still works; use the new one.";
        context.addNotice(notice);
        result = result.withNotice(notice);
      }
      result = asErrorBody(result, context, namespace + ":" + target.verb());
      long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
      audit.record(origin, namespace, target.verb(), target.args(), result, millis);
      bus.publish(
          Event.of(WeasisEvents.COMMAND_FINISHED)
              .origin(origin)
              .put("command", namespace + ":" + target.verb()) // NON-NLS
              .put("status", result.status()) // NON-NLS
              .put("durationMs", millis)); // NON-NLS
    } else if (origin == CommandOrigin.URI) {
      // a link is written by someone else: what it ran and what it was refused leave a line
      long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
      audit.record(origin, namespace, target.verb(), target.args(), result, millis);
    }
    return result;
  }

  /**
   * Opens the event stream of a remote caller: the policy decides whether the events are open, how
   * many may listen at once and which namespaces they see, and the audit gets one line for the
   * subscription and one when it ends.
   *
   * @throws CommandFailure with the single refusal shape when the policy refuses
   */
  public EventStreamGrant openEventStream(EventFilter filter, CommandOrigin origin) {
    Optional<CommandPolicy.Refusal> refusal = policy.checkEvents(origin, remoteStreams.get());
    if (refusal.isEmpty() && origin == CommandOrigin.REMOTE && !policy.remote().enabled()) {
      refusal =
          Optional.of(
              new CommandPolicy.Refusal(
                  "remote.enabled", "remote callers are refused on this instance")); // NON-NLS
    }
    String[] args = {"--filter=" + filter.describe()}; // NON-NLS
    if (refusal.isPresent()) {
      audit.record(
          origin,
          EVENTS,
          "subscribe", // NON-NLS
          args,
          CommandResult.of(CommandResult.FORBIDDEN, refusal.get().message()),
          0);
      throw new CommandFailure(CommandError.refused(refusal.get()));
    }
    remoteStreams.incrementAndGet();
    audit.record(origin, EVENTS, "subscribe", args, CommandResult.ok(), 0); // NON-NLS
    return new EventStreamGrant(filter, origin, args);
  }

  /** A subscription the policy allowed; closing it writes the audit line of its end. */
  public final class EventStreamGrant implements AutoCloseable {
    private final EventFilter filter;
    private final CommandOrigin origin;
    private final String[] args;
    private final long start = System.nanoTime();
    private volatile boolean closed;

    private EventStreamGrant(EventFilter filter, CommandOrigin origin, String[] args) {
      this.filter = filter;
      this.origin = origin;
      this.args = args;
    }

    public EventFilter filter() {
      return filter;
    }

    public EventBus bus() {
      return bus;
    }

    /** Whether the policy lets this subscriber see an event of that namespace. */
    public boolean allows(Event event) {
      return origin != CommandOrigin.REMOTE || policy.events().allows(event.namespace());
    }

    /** The event as this subscriber may see it. */
    public Event mask(Event event) {
      return origin == CommandOrigin.REMOTE ? bus.maskForRemote(event) : event;
    }

    @Override
    public void close() {
      if (closed) {
        return;
      }
      closed = true;
      remoteStreams.decrementAndGet();
      audit.record(
          origin,
          EVENTS,
          "unsubscribe", // NON-NLS
          args,
          CommandResult.ok(),
          TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
    }
  }

  /**
   * An answer the manager gives a remote caller without running a verb, a help page or a refusal:
   * the default audit has no line for it, a full trace has one, since a command that does not exist
   * and the help read before a call tell what the caller was trying to do.
   */
  private CommandResult traced(
      CommandOrigin origin, String namespace, Target target, CommandResult result) {
    if (origin == CommandOrigin.REMOTE && audit.isFull()) {
      audit.record(origin, namespace, target.verb(), target.args(), result, 0);
    }
    return result;
  }

  /** The audit of the remote calls: what it writes is a choice of the configuration. */
  public CommandAudit audit() {
    return audit;
  }

  private static void describe(
      java.util.concurrent.atomic.AtomicReference<CommandError> described, CommandError error) {
    if (described != null) {
      described.set(error);
    }
  }

  /** An error the manager itself produces, rendered the way the origin reads errors. */
  private static CommandResult failed(
      CommandOrigin origin, int status, CommandError error, String command) {
    return CommandResult.of(
        status,
        origin == CommandOrigin.REMOTE ? error.toJson(command, List.of()) : error.message());
  }

  /**
   * A failed command answers a remote caller with one JSON object on the error stream: the code it
   * can act on, the message, the synopsis or the producing verb when there is one, and the notices
   * the call produced. A command that succeeded keeps its notices as plain lines, and the other
   * origins keep the plain message they have always had.
   */
  private static CommandResult asErrorBody(
      CommandResult result, CommandContext context, String command) {
    if (result.isOk()) {
      return result;
    }
    CommandError described = context.error();
    // what the verb printed on the stream is the message and, for a usage error, the whole help:
    // the body carries the message and the synopsis instead, and the notices of the call
    CommandError error =
        described == null
            ? CommandError.of(codeOf(result.status()), firstLine(result.error()))
            : described;
    return new CommandResult(
        result.status(), result.body(), error.toJson(command, context.notices()), result.files());
  }

  private static String firstLine(String text) {
    return text.lines().filter(line -> !line.isBlank()).findFirst().orElse("");
  }

  /** The code of a status the verbs did not describe themselves. */
  private static String codeOf(int status) {
    return switch (status) {
      case CommandResult.USAGE -> CommandError.USAGE;
      case CommandResult.FORBIDDEN -> CommandError.REFUSED_BY_POLICY;
      case CommandResult.TIMEOUT -> CommandError.TIMEOUT;
      default -> CommandError.FAILED;
    };
  }

  /**
   * The navigable help: {@code help} lists the namespaces, {@code help <namespace>} its verbs and
   * {@code help <namespace>:<verb>} (or {@code help <namespace> <verb>}) one verb in detail.
   */
  private CommandResult help(Target target, CommandOrigin origin) {
    List<String> args = Arrays.asList(target.args());
    HelpFormat format = HelpFormat.of(args);
    Map<String, CommandExtension> scope =
        args.contains(CONTEXT_OPTION) ? relevantCommands() : commands;
    String namespace = target.verb();
    String verb = "";
    int colon = namespace.indexOf(':');
    if (colon > 0) {
      verb = namespace.substring(colon + 1);
      namespace = namespace.substring(0, colon);
    } else {
      verb = args.stream().filter(a -> !a.startsWith("-")).findFirst().orElse("");
    }
    if (namespace.isEmpty()) {
      return rootHelp(format, scope);
    }
    if (GLOSSARY.equals(namespace)) {
      return glossaryHelp(words(args), format);
    }
    if (TYPES.equals(namespace)) {
      return typesHelp(verb, format);
    }
    String resolved = resolve(namespace);
    CommandExtension extension = commands.get(resolved);
    if (extension == null) {
      return CommandResult.usage(
          "Unknown command namespace '" + namespace + "'. Available: " + namespaceNames());
    }
    namespace = resolved;
    return verb.isEmpty()
        ? namespaceHelp(namespace, extension, format)
        : verbHelp(
            namespace,
            extension,
            verb,
            format,
            origin == CommandOrigin.REMOTE ? policy.closedToRemote() : Set.of());
  }

  private CommandResult rootHelp(HelpFormat format, Map<String, CommandExtension> scope) {
    return switch (format) {
      case AGENT -> CommandResult.ok(AgentSkill.render(scope.keySet(), glossary));
      case NAMES -> CommandResult.ok(namespaceNames(scope));
      case JSON -> CommandResult.ok(jsonHelp(scope));
      case MARKDOWN -> CommandResult.ok(markdownHelp(scope));
      case INDEX -> CommandResult.ok(CommandHelp.index(rootTitle(), rootEntries(scope)));
      case TEXT -> CommandResult.ok(CommandHelp.table(rootTitle(), rootEntries(scope), false));
    };
  }

  /** The namespaces, then the two leaves of the vocabulary, browsable like a namespace. */
  private static List<CommandHelp.Entry> rootEntries(Map<String, CommandExtension> scope) {
    List<CommandHelp.Entry> entries = new ArrayList<>(namespaceEntries(scope));
    entries.add(
        new CommandHelp.Entry(GLOSSARY, "The terms of the command surface, one line each."));
    entries.add(
        new CommandHelp.Entry(
            TYPES,
            "The value types of the options and results, with the verbs that produce them."));
    return entries;
  }

  /** The words of a help request after its options, joined: {@code help glossary tab group}. */
  private static String words(List<String> args) {
    return args.stream().filter(a -> !a.startsWith("-")).collect(Collectors.joining(" "));
  }

  /** {@code help glossary}: every term, or one term in detail. */
  private CommandResult glossaryHelp(String term, HelpFormat format) {
    if (!term.isEmpty()) {
      Optional<Term> found = glossary.find(term);
      if (found.isEmpty()) {
        return CommandResult.usage("Unknown term '" + term + "'. 'help glossary' lists the terms.");
      }
      if (format == HelpFormat.JSON) {
        JsonWriter out = new JsonWriter();
        Glossary.empty().add(List.of(found.get()), GLOSSARY).write(out);
        return CommandResult.ok(out.toString());
      }
      return CommandResult.ok(glossary.text(found.get()));
    }
    return switch (format) {
      case JSON -> {
        JsonWriter out = new JsonWriter();
        glossary.write(out);
        yield CommandResult.ok(out.toString());
      }
      case MARKDOWN -> CommandResult.ok(glossary.markdown());
      case NAMES ->
          CommandResult.ok(
              glossary.terms().stream().map(Term::term).collect(Collectors.joining(", ")));
      case INDEX -> CommandResult.ok(glossary.index());
      default -> CommandResult.ok(glossary.text());
    };
  }

  /** {@code help types}: every semantic type with its producers, or one type in detail. */
  private CommandResult typesHelp(String type, HelpFormat format) {
    if (!type.isEmpty()) {
      Optional<TypeCatalog.TypeInfo> found = types.find(type);
      if (found.isEmpty()) {
        return CommandResult.usage("Unknown type '" + type + "'. 'help types' lists the types.");
      }
      return CommandResult.ok(TypeCatalog.text(found.get()));
    }
    return switch (format) {
      case JSON -> {
        JsonWriter out = new JsonWriter();
        types.write(out);
        yield CommandResult.ok(out.toString());
      }
      case MARKDOWN -> CommandResult.ok(types.markdown());
      case NAMES ->
          CommandResult.ok(
              types.types().stream()
                  .map(TypeCatalog.TypeInfo::name)
                  .collect(Collectors.joining(", ")));
      case INDEX -> CommandResult.ok(types.index());
      default -> CommandResult.ok(types.text());
    };
  }

  /** Names the viewer type selected now, for {@code help --context}; set by the UI core. */
  /**
   * The display's transaction boundary, registered by the viewer; {@link StateBoundary#NONE} until
   * then.
   */
  private static volatile StateBoundary stateBoundary = StateBoundary.NONE; // NOSONAR replaced

  /** A remote batch is one transaction while its calls are closer than this to each other. */
  static final Duration REMOTE_BATCH_GAP = Duration.ofSeconds(30);

  private volatile long lastRemoteCallNanos = Long.MIN_VALUE;

  private static volatile ScriptGuide scriptGuide; // NOSONAR replaced as a whole

  /** Registers what shows a guided script to the person at the screen, or {@code null}. */
  public static void setScriptGuide(ScriptGuide guide) {
    scriptGuide = guide;
  }

  /** What shows a guided script, or {@code null} on a launcher with no window. */
  public static ScriptGuide scriptGuide() {
    return scriptGuide;
  }

  /** Registers the boundary the viewer provides, or {@code null} for none. */
  public static void setStateBoundary(StateBoundary boundary) {
    stateBoundary = boundary == null ? StateBoundary.NONE : boundary;
  }

  /** The boundary of the display: a checkpoint before a batch, the rollback when it fails. */
  public static StateBoundary stateBoundary() {
    return stateBoundary;
  }

  /**
   * Opens a transaction for a remote caller when its previous call is older than {@link
   * #REMOTE_BATCH_GAP}: the checkpoint lets the user, or the agent, undo the batch in one step.
   * Verbs that only read or that manage the checkpoints themselves never open one.
   */
  private void remoteBatchBoundary(String namespace, String verb) {
    if (!policy.remoteCheckpoint() || !opensTransaction(namespace, verb)) {
      return;
    }
    long now = System.nanoTime();
    long last = lastRemoteCallNanos;
    lastRemoteCallNanos = now;
    if (last != Long.MIN_VALUE && now - last < REMOTE_BATCH_GAP.toNanos()) {
      return;
    }
    try {
      stateBoundary.checkpoint(
          "before remote batch " + Instant.now().truncatedTo(ChronoUnit.SECONDS),
          CommandOrigin.REMOTE);
    } catch (RuntimeException e) {
      LOGGER.debug("No checkpoint before the remote batch", e);
    }
  }

  /** The namespaces whose verbs never change the display. */
  private static final Set<String> READ_ONLY_NAMESPACES =
      Set.of("help", "events", "config", "script", "state", "weasis"); // NON-NLS

  static boolean opensTransaction(String namespace, String verb) {
    if (READ_ONLY_NAMESPACES.contains(namespace)) {
      return false;
    }
    return verb == null
        || !(verb.equals("list") // NON-NLS
            || verb.equals("info") // NON-NLS
            || verb.equals("state") // NON-NLS
            || verb.equals("capture") // NON-NLS
            || verb.equals("stats") // NON-NLS
            || verb.equals("explain") // NON-NLS
            || verb.equals("tag") // NON-NLS
            || verb.equals("objects") // NON-NLS
            || verb.equals("match") // NON-NLS
            || verb.equals("validate") // NON-NLS
            || verb.equals("features") // NON-NLS
            || verb.equals("destinations")); // NON-NLS
  }

  public static void setViewerTypeSupplier(Supplier<String> supplier) {
    viewerType = supplier == null ? () -> null : supplier;
  }

  /** The namespaces relevant for the viewer type selected now. */
  private Map<String, CommandExtension> relevantCommands() {
    String type;
    try {
      type = viewerType.get();
    } catch (RuntimeException e) {
      type = null;
    }
    Map<String, CommandExtension> relevant = new TreeMap<>();
    for (Map.Entry<String, CommandExtension> entry : commands.entrySet()) {
      if (entry.getValue().isRelevantFor(type)) {
        relevant.put(entry.getKey(), entry.getValue());
      }
    }
    return relevant;
  }

  private CommandResult namespaceHelp(
      String namespace, CommandExtension extension, HelpFormat format) {
    if (format == HelpFormat.AGENT) {
      return CommandResult.ok(AgentSkill.render(commands.keySet(), glossary));
    }
    if (format == HelpFormat.JSON) {
      JsonWriter out = new JsonWriter();
      json(out, namespace, extension);
      return CommandResult.ok(out.toString());
    }
    if (format == HelpFormat.MARKDOWN) {
      return CommandResult.ok(markdown(namespace, extension));
    }
    Object model = extension.getCommandModel();
    if (model == null) {
      return CommandResult.ok(extension.getHelp() + eventsText(namespace));
    }
    List<CommandHelp.Entry> verbs = CommandModel.verbs(model);
    if (verbs.isEmpty()) { // the namespace is a single verb
      return CommandResult.ok(CommandModel.usage(model) + eventsText(namespace));
    }
    String description = CommandModel.rootDescription(model);
    String title = description.isEmpty() ? namespace : namespace + ": " + description;
    return switch (format) {
      case NAMES ->
          CommandResult.ok(
              verbs.stream().map(CommandHelp.Entry::name).collect(Collectors.joining(", ")));
      case INDEX -> CommandResult.ok(CommandHelp.index(title, verbs));
      default -> CommandResult.ok(CommandHelp.table(title, verbs, false) + eventsText(namespace));
    };
  }

  /** The events of a namespace, appended to its text help; empty when it declares none. */
  private String eventsText(String namespace) {
    List<EventType> events = bus.catalog().types(namespace);
    if (events.isEmpty()) {
      return "";
    }
    return System.lineSeparator()
        + "Events ('weasis-cli events --filter "
        + namespace
        + ":*' streams them):"
        + System.lineSeparator()
        + EventCatalog.text(events);
  }

  private static CommandResult verbHelp(
      String namespace,
      CommandExtension extension,
      String verb,
      HelpFormat format,
      Set<Capability> closed) {
    Object model = extension.getCommandModel();
    if (model == null) {
      return CommandResult.ok(extension.getHelp());
    }
    Optional<String> text =
        switch (format) {
          case JSON -> {
            JsonWriter out = new JsonWriter();
            yield CommandModel.json(out, model, verb, closed)
                ? Optional.of(out.toString())
                : Optional.empty();
          }
          case MARKDOWN -> CommandModel.markdown(namespace, model, verb);
          default -> CommandModel.usage(model, verb, closed);
        };
    return text.map(CommandResult::ok)
        .orElseGet(
            () ->
                CommandResult.usage(
                    "Unknown verb '"
                        + verb
                        + "' in namespace '"
                        + namespace
                        + "'. Available: "
                        + CommandModel.verbs(model).stream()
                            .map(CommandHelp.Entry::name)
                            .collect(Collectors.joining(", "))));
  }

  private static String rootTitle() {
    return "Weasis commands (API " + API_VERSION + ", application " + applicationVersion() + ")";
  }

  private String namespaceNames() {
    return namespaceNames(commands);
  }

  private static String namespaceNames(Map<String, CommandExtension> scope) {
    return String.join(", ", new TreeMap<>(scope).keySet());
  }

  /** Every namespace with the first sentence of its description. */
  private static List<CommandHelp.Entry> namespaceEntries(Map<String, CommandExtension> scope) {
    return new TreeMap<>(scope)
        .entrySet().stream()
            .map(e -> new CommandHelp.Entry(e.getKey(), summary(e.getValue())))
            .toList();
  }

  private static String summary(CommandExtension extension) {
    Object model = extension.getCommandModel();
    String text = model == null ? extension.getHelp() : CommandModel.rootDescription(model);
    return CommandHelp.firstSentence(text.lines().findFirst().orElse(""));
  }

  private enum HelpFormat {
    TEXT,
    INDEX,
    NAMES,
    MARKDOWN,
    JSON,
    AGENT;

    static HelpFormat of(List<String> args) {
      if (args.contains(AGENT_OPTION)) {
        return AGENT;
      }
      if (args.contains(JSON_OPTION)) {
        return JSON;
      }
      if (args.contains(MARKDOWN_OPTION)) {
        return MARKDOWN;
      }
      if (args.contains(NAMES_OPTION)) {
        return NAMES;
      }
      return args.contains(INDEX_OPTION) ? INDEX : TEXT;
    }
  }

  /** Whether {@code namespace:verb} names a verb this instance offers. */
  public boolean knows(String command) {
    int colon = command == null ? -1 : command.indexOf(':');
    if (colon <= 0) {
      return false;
    }
    CommandExtension extension = commands.get(resolve(command.substring(0, colon)));
    if (extension == null) {
      return false;
    }
    String verb = command.substring(colon + 1);
    Object model = extension.getCommandModel();
    if (model == null) {
      return true; // a namespace that parses its verbs itself answers for them
    }
    List<CommandHelp.Entry> verbs = CommandModel.verbs(model);
    return verbs.isEmpty() || verbs.stream().anyMatch(entry -> entry.name().equals(verb));
  }

  /**
   * What the grammar of a known command refuses in {@code argv}, without running it; see {@link
   * CommandModel#problem}. Empty for a command this instance does not know and for a namespace that
   * parses its verbs itself.
   */
  public java.util.Optional<String> problem(List<String> argv) {
    if (argv == null || argv.isEmpty()) {
      return java.util.Optional.empty();
    }
    String command = argv.getFirst();
    int colon = command.indexOf(':');
    if (colon <= 0) {
      return java.util.Optional.empty();
    }
    CommandExtension extension = commands.get(resolve(command.substring(0, colon)));
    Object model = extension == null ? null : extension.getCommandModel();
    if (model == null) {
      return java.util.Optional.empty();
    }
    return CommandModel.problem(
        model, command.substring(colon + 1), argv.subList(1, argv.size()).toArray(String[]::new));
  }

  public boolean isRemotable(String namespace) {
    String resolved = resolve(namespace);
    CommandExtension extension = commands.get(resolved);
    return extension != null && isRemotable(resolved, extension);
  }

  /** The namespace a spelling reaches: itself, or what a legacy spelling was renamed to. */
  private String resolve(String namespace) {
    return namespaceAliases.getOrDefault(namespace, namespace);
  }

  private boolean isRemotable(String namespace, CommandExtension extension) {
    return extension.isRemotable() && policy.allows(namespace);
  }

  /**
   * A command whose question or input was closed because nobody is at the screen did not get what
   * it asked for: it fails with the code {@code declined}, whatever its own code made of the closed
   * dialog. A command that failed already keeps its error.
   */
  static CommandResult declined(CommandResult result, CommandContext context) {
    CommandError error = context.declinedError();
    if (error == null || !result.isOk()) {
      return result;
    }
    context.setError(error);
    return CommandResult.error(error.message()).withFiles(result.files());
  }

  /** Runs {@code task} on a virtual thread and gives up after {@code timeout}. */
  public static CommandResult runWithTimeout(Callable<CommandResult> task, Duration timeout) {
    return runWithTimeout(task, timeout, false);
  }

  /**
   * As {@link #runWithTimeout(Callable, Duration)}; a timeout names the modal dialog the command
   * may be waiting behind, and with {@code structured} it is one JSON object, as every failure a
   * remote caller reads. A null {@code timeout} waits for the task. In both cases the call returns
   * as soon as the command it started opens a modal window of its own ({@link
   * DialogRegistry#waiting}), the command going on behind it.
   */
  public static CommandResult runWithTimeout(
      Callable<CommandResult> task, Duration timeout, boolean structured) {
    DialogRegistry.Watch watch = new DialogRegistry.Watch();
    CompletableFuture<Void> done = new CompletableFuture<>();
    FutureTask<CommandResult> future =
        new FutureTask<>(
            () -> {
              try {
                return ScopedValue.where(DialogRegistry.WATCH, watch).call(task::call);
              } finally {
                done.complete(null);
              }
            });
    Thread.ofVirtual().name("command-run").start(future); // NON-NLS
    try {
      CompletableFuture<Object> first = CompletableFuture.anyOf(done, watch.opened());
      if (timeout == null) {
        first.get();
      } else {
        first.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
      }
      if (watch.opened().isDone() && !done.isDone()) {
        // a modal window of its own stays until somebody closes it: the command goes on behind
        // it and the call returns with the dialog instead of waiting for the timeout
        return DialogRegistry.global().waiting(watch.opened().join());
      }
      return future.get();
    } catch (TimeoutException e) {
      future.cancel(true);
      CommandError error =
          DialogRegistry.global().timeout("Command timed out after " + timeout.toSeconds() + " s");
      return CommandResult.of(
          CommandResult.TIMEOUT, structured ? error.toJson(null, List.of()) : error.message());
    } catch (ExecutionException e) {
      Throwable cause = e.getCause() == null ? e : e.getCause();
      LOGGER.error("Command failed", cause);
      return CommandResult.error(
          cause.getMessage() == null ? cause.toString() : cause.getMessage());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      future.cancel(true);
      return CommandResult.error("Interrupted");
    }
  }

  static String[] parseCommandString(String commandString) {
    List<String> tokens = new ArrayList<>();
    StringBuilder token = new StringBuilder();
    char quote = 0;
    boolean started = false;

    for (int i = 0; i < commandString.length(); i++) {
      char c = commandString.charAt(i);
      if (quote != 0) {
        if (c == quote) {
          quote = 0;
        } else {
          token.append(c);
        }
      } else if (c == '"' || c == '\'') {
        quote = c;
        started = true;
      } else if (Character.isWhitespace(c)) {
        if (started) {
          tokens.add(token.toString());
          token.setLength(0);
          started = false;
        }
      } else {
        token.append(c);
        started = true;
      }
    }
    if (started) {
      tokens.add(token.toString());
    }
    return tokens.toArray(new String[0]);
  }

  public List<String> getRegisteredNamespaces() {
    return List.copyOf(commands.keySet());
  }

  public String getHelp(String namespace) {
    CommandExtension extension = commands.get(namespace);
    return extension != null ? extension.getHelp() : null;
  }

  /** Markdown reference of every namespace, meant for the agent skill. */
  public String getMarkdownHelp() {
    return markdownHelp(commands);
  }

  private String markdownHelp(Map<String, CommandExtension> scope) {
    StringBuilder sb =
        new StringBuilder("# Weasis commands\n\nCommand API ")
            .append(API_VERSION)
            .append(", protocol ")
            .append(CommandProtocol.VERSION)
            .append(", application ")
            .append(applicationVersion())
            .append(".\n\n");
    for (Map.Entry<String, CommandExtension> entry : new TreeMap<>(scope).entrySet()) {
      sb.append(markdown(entry.getKey(), entry.getValue())).append('\n');
    }
    List<EventType> events = bus.catalog().types();
    if (!events.isEmpty()) {
      sb.append("## Events\n\n")
          .append(
              "What the instance publishes on its event bus; `weasis-cli events` streams them, "
                  + "`events:recent` polls them.\n\n");
      for (String namespace : bus.catalog().namespaces()) {
        sb.append("### ")
            .append(namespace)
            .append(":\n\n")
            .append(EventCatalog.markdownTable(bus.catalog().types(namespace)))
            .append('\n');
      }
    }
    sb.append((scope == commands ? types : TypeCatalog.of(scope)).markdown());
    sb.append(glossary.markdown());
    return sb.toString();
  }

  /** JSON descriptor of every namespace: the machine-readable form of the reference. */
  public String getJsonHelp() {
    return jsonHelp(commands);
  }

  private String jsonHelp(Map<String, CommandExtension> scope) {
    JsonWriter out = new JsonWriter();
    out.beginObject()
        .name("apiVersion") // NON-NLS
        .value(API_VERSION)
        .name("protocolVersion") // NON-NLS
        .value(CommandProtocol.VERSION)
        .name("applicationVersion") // NON-NLS
        .value(applicationVersion());
    out.name("exitCodes").beginObject(); // NON-NLS
    out.name("0").value("ok"); // NON-NLS
    out.name("1").value("command error"); // NON-NLS
    out.name("2").value("usage error"); // NON-NLS
    out.name("3").value("no running instance"); // NON-NLS
    out.name("4").value("timeout"); // NON-NLS
    out.name("5").value("connection error"); // NON-NLS
    out.name("6").value("not permitted remotely"); // NON-NLS
    out.endObject();
    out.name("namespaces").beginArray(); // NON-NLS
    for (Map.Entry<String, CommandExtension> entry : new TreeMap<>(scope).entrySet()) {
      json(out, entry.getKey(), entry.getValue());
    }
    out.endArray();
    out.name("events").beginObject(); // NON-NLS
    for (String namespace : bus.catalog().namespaces()) {
      out.name(namespace);
      bus.catalog().write(out, bus.catalog().types(namespace));
    }
    out.endObject();
    out.name("types"); // NON-NLS
    (scope == commands ? types : TypeCatalog.of(scope)).write(out);
    out.name("glossary"); // NON-NLS
    glossary.write(out);
    out.endObject();
    return out.toString();
  }

  private void json(JsonWriter out, String namespace, CommandExtension extension) {
    Object model = extension.getCommandModel();
    List<EventType> events = bus.catalog().types(namespace);
    if (model != null) {
      CommandModel.json(out, namespace, model, events);
    } else {
      out.beginObject()
          .name("name") // NON-NLS
          .value(namespace)
          .name("help") // NON-NLS
          .value(extension.getHelp().strip());
      if (!events.isEmpty()) {
        out.name("events"); // NON-NLS
        bus.catalog().write(out, events);
      }
      out.endObject();
    }
  }

  /** The packaged application version, or {@code development}. */
  public static String applicationVersion() {
    return System.getProperty("jpackage.app-version", "development"); // NON-NLS
  }

  private String markdown(String namespace, CommandExtension extension) {
    Object model = extension.getCommandModel();
    String text =
        model != null
            ? CommandModel.markdown(namespace, model)
            : "## " + namespace + "\n\n```\n" + extension.getHelp().strip() + "\n```\n";
    List<EventType> events = bus.catalog().types(namespace);
    if (events.isEmpty()) {
      return text;
    }
    return text
        + "### Events of "
        + namespace
        + ":\n\n"
        + EventCatalog.markdownTable(events)
        + '\n';
  }

  /** A parsed command target: namespace, verb (may be empty) and the remaining arguments. */
  record Target(String namespace, String verb, String[] args) { // NOSONAR never compared

    static Target parse(List<String> argv) {
      String first = argv.getFirst();
      int colon = first.indexOf(':');
      if (colon > 0) {
        return new Target(first.substring(0, colon), first.substring(colon + 1), rest(argv, 1));
      }
      if (argv.size() > 1 && !argv.get(1).startsWith("-")) {
        return new Target(first, argv.get(1), rest(argv, 2));
      }
      return new Target(first, "", rest(argv, 1));
    }

    private static String[] rest(List<String> argv, int from) {
      return argv.subList(Math.min(from, argv.size()), argv.size()).toArray(new String[0]);
    }

    @Override
    public String toString() {
      return namespace + ":" + verb + " " + String.join(" ", args);
    }
  }
}
