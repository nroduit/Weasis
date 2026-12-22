/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.model.graphic.profile;

import jakarta.json.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.Messages;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.service.UICore;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.setting.CoreSettings;
import org.weasis.core.api.setting.Scope;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.api.util.BuiltInNames;
import org.weasis.core.api.util.DocumentStore;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.api.util.LayeredEntries;
import org.weasis.core.api.util.LayeredEntries.Layer;
import org.weasis.core.api.util.LayeredEntries.Merged;
import org.weasis.core.api.util.LayeredEntries.Origin;
import org.weasis.core.api.util.SiteDocuments;
import org.weasis.core.util.StringUtil;

/**
 * The tool profiles: the bundled document, then the site document {@value #SITE_FILE} of the
 * resources package when there is one, then the user's own, merged by id by the rules of {@link
 * LayeredEntries}: later documents override, unless the site locked the id. The user document is
 * mirrored to the remote preference store when saved. Holds which profile is active: an explicit
 * choice, else the default of the preferences, or the automatic one for the modality of the
 * selected series.
 */
public final class MeasurementProfileRegistry {
  private static final Logger LOGGER = LoggerFactory.getLogger(MeasurementProfileRegistry.class);

  public static final String BUILTIN_RESOURCE = "/measurementProfiles.json"; // NON-NLS
  public static final String USER_FILE = "measurementProfiles.json"; // NON-NLS

  /** File name of the site document in the {@code config} folder of the resources package. */
  public static final String SITE_FILE = "measurementProfiles.json"; // NON-NLS

  /** Local persistence key of the explicit choice; absent or empty means the default applies. */
  public static final String SELECTION_KEY = "weasis.measure.profile"; // NON-NLS

  /** The explicit choice of the automatic mode, which no profile id made from a name can equal. */
  static final String AUTOMATIC = "@automatic"; // NON-NLS

  private static volatile MeasurementProfileRegistry instance; // NOSONAR double-checked locking

  private final List<MeasurementProfile> builtIn;
  private volatile Path siteFile; // NOSONAR replaced as a whole by reloadFrom
  private final Path userFile;
  private final WProperties selectionStore;
  private final Consumer<Path> remoteStore;
  private final Supplier<String> defaultSource;
  private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

  // site, merged and siteIds are copy-on-write: unmodifiable snapshots replaced as a whole
  private volatile List<MeasurementProfile> site = List.of(); // NOSONAR immutable snapshot
  private volatile Merged<MeasurementProfile> merged = Merged.empty(); // NOSONAR immutable snapshot
  private final Map<String, MeasurementProfile> user = new LinkedHashMap<>();
  private String choice; // a profile id, AUTOMATIC, or null when the default applies
  private String modality;
  private volatile String overrideId; // NOSONAR laid over the selection by a UI profile

  /**
   * @param siteFile the site document, or null
   * @param userFile the user document, or null to keep user profiles in memory only
   */
  public MeasurementProfileRegistry(
      List<MeasurementProfile> builtIn, Path siteFile, Path userFile) {
    this(builtIn, siteFile, userFile, null, null, () -> null);
  }

  /**
   * @param selectionStore where the explicit choice is kept, or null
   * @param remoteStore called with the user file after it is written, to mirror it remotely
   * @param defaultSource the id of the profile used without explicit choice, empty for automatic
   */
  MeasurementProfileRegistry(
      List<MeasurementProfile> builtIn,
      Path siteFile,
      Path userFile,
      WProperties selectionStore,
      Consumer<Path> remoteStore,
      Supplier<String> defaultSource) {
    this.builtIn = builtIn.stream().map(p -> p.withBuiltIn(true)).toList();
    this.siteFile = siteFile;
    this.userFile = userFile;
    this.selectionStore = selectionStore;
    this.remoteStore = remoteStore;
    this.defaultSource = defaultSource;
    if (selectionStore != null) {
      String stored = selectionStore.getProperty(SELECTION_KEY);
      choice = StringUtil.hasText(stored) ? stored : null;
    }
    reload();
  }

  public static MeasurementProfileRegistry getInstance() {
    MeasurementProfileRegistry result = instance;
    if (result == null) {
      synchronized (MeasurementProfileRegistry.class) {
        result = instance;
        if (result == null) {
          result = createDefault();
          instance = result;
        }
      }
    }
    return result;
  }

  /** Installs the shared instance, for hosts without the UI core such as tests. */
  public static void useInstance(MeasurementProfileRegistry registry) {
    synchronized (MeasurementProfileRegistry.class) {
      instance = registry;
    }
  }

  private static MeasurementProfileRegistry createDefault() {
    try {
      UICore core = GuiUtils.getUICore();
      WProperties preferences = core.getSystemPreferences();
      String prefDir = preferences.getProperty("weasis.pref.dir"); // NON-NLS
      Path file =
          DocumentStore.locate(
              Scope.USER,
              SITE_FILE,
              StringUtil.hasText(prefDir) ? Path.of(prefDir).resolve(USER_FILE) : null);
      MeasurementProfileRegistry registry =
          new MeasurementProfileRegistry(
              loadBuiltIn(),
              SiteDocuments.find(SITE_FILE).orElse(null),
              file,
              core.getLocalPersistence(),
              path -> core.storeRemotePref(path, JsonUtil.CONTENT_TYPE),
              () -> Settings.get(CoreSettings.MEASURE_PROFILE_DEFAULT));
      Settings.addListener(CoreSettings.MEASURE_PROFILE_DEFAULT, _ -> registry.clearSelection());
      SiteDocuments.onReload(
          SITE_FILE, () -> registry.reloadFrom(SiteDocuments.find(SITE_FILE).orElse(null)));
      DocumentStore.registerIds(
          MeasurementProfileJson.DOCUMENT_ID,
          () -> Set.copyOf(getInstance().profiles().stream().map(MeasurementProfile::id).toList()));
      return registry;
    } catch (RuntimeException | LinkageError e) {
      LOGGER.debug("No UI core, profiles kept in memory", e);
      return new MeasurementProfileRegistry(loadBuiltIn(), null, null);
    }
  }

  public static List<MeasurementProfile> loadBuiltIn() {
    try (InputStream in = MeasurementProfileRegistry.class.getResourceAsStream(BUILTIN_RESOURCE)) {
      return in == null
          ? List.of()
          : MeasurementProfileJson.read(in).stream()
              .map(MeasurementProfileRegistry::translated)
              .toList();
    } catch (IOException | RuntimeException e) {
      LOGGER.error("Cannot read the built-in measurement profiles", e);
      return List.of();
    }
  }

  /** The bundled profile under its translated name; the English one stays in the document. */
  private static MeasurementProfile translated(MeasurementProfile p) {
    String name =
        BuiltInNames.translate(
            BuiltInNames.MEASUREMENT,
            p.id(),
            p.name(),
            "MeasurementProfile.name." + p.id(),
            Messages::getString);
    return name.equals(p.name()) ? p : p.withIdAndName(p.id(), name).withBuiltIn(p.builtIn());
  }

  /** Reloads with another site document, or none. */
  public void reloadFrom(Path siteFile) {
    this.siteFile = siteFile;
    reload();
  }

  /** Re-reads the site and user documents and merges them over the bundled one. */
  public void reload() {
    site = List.copyOf(readSite());
    reloadUser();
  }

  private void reloadUser() {
    synchronized (user) {
      user.clear();
      readUser().forEach(p -> user.put(p.id(), p.withBuiltIn(false)));
    }
    merge();
  }

  /** Merges the documents already read, without reading them again. */
  private void merge() {
    synchronized (this) {
      mergeDocuments();
    }
    fireChanged();
  }

  private void mergeDocuments() {
    List<MeasurementProfile> siteLayer = site.stream().map(p -> p.withBuiltIn(true)).toList();
    List<MeasurementProfile> userLayer;
    synchronized (user) {
      userLayer = List.copyOf(user.values());
    }
    Merged<MeasurementProfile> result =
        LayeredEntries.merge(
            List.of(
                Layer.of(Origin.BUILT_IN, builtIn),
                Layer.of(Origin.SITE, siteLayer),
                Layer.of(Origin.USER, userLayer)),
            "Measurement profile");
    if (result.entries().stream().noneMatch(MeasurementProfile::isDefault)) {
      List<MeasurementProfile> withDefault = new ArrayList<>(result.entries());
      withDefault.add(
          translated(
              new MeasurementProfile(
                  MeasurementProfile.DEFAULT_ID,
                  "Default (all tools)",
                  null,
                  null,
                  null,
                  null,
                  null,
                  true))); // NON-NLS
      result = result.withEntries(withDefault);
    }
    merged = result;
  }

  private List<MeasurementProfile> readSite() {
    if (siteFile == null) {
      return List.of();
    }
    try {
      return MeasurementProfileJson.read(siteFile, bases(List.of(builtIn)));
    } catch (IOException | RuntimeException e) {
      LOGGER.warn("Cannot read the site measurement profiles: {}", siteFile, e);
      return List.of();
    }
  }

  // The profiles of the lower layers, as JSON, so a document can extend one of them
  private static Function<String, Optional<JsonObject>> bases(
      List<List<MeasurementProfile>> layers) {
    return id ->
        layers.stream()
            .flatMap(List::stream)
            .filter(p -> p.id().equals(id))
            .findFirst()
            .map(MeasurementProfileJson::toJson);
  }

  private List<MeasurementProfile> readUser() {
    if (userFile == null || !Files.isRegularFile(userFile)) {
      return List.of();
    }
    try {
      return MeasurementProfileJson.read(userFile, bases(List.of(site, builtIn)));
    } catch (IOException | RuntimeException e) {
      LOGGER.error("Cannot read the user measurement profiles: {}", userFile, e);
      return List.of();
    }
  }

  /** The merged profiles in document order, hidden ones left out. */
  public List<MeasurementProfile> profiles() {
    return merged.entries().stream().filter(p -> !p.hidden()).toList();
  }

  /** The merged profile of that id, hidden or not. */
  public Optional<MeasurementProfile> profile(String id) {
    return id == null
        ? Optional.empty()
        : merged.entries().stream().filter(p -> p.id().equals(id)).findFirst();
  }

  /** Whether the site locked that id: the user document may not replace it. */
  public boolean isLocked(String id) {
    return merged.isLocked(id);
  }

  /** Which document the merged profile of that id comes from. */
  public Origin origin(String id) {
    return merged.origin(id);
  }

  /**
   * The origin a user profile of that id hides, when the site or the bundled document defines the
   * same id: deleting the user profile then resets it to that definition.
   */
  public Optional<Origin> below(String id) {
    return merged.below(id);
  }

  public List<MeasurementProfile> userProfiles() {
    synchronized (user) {
      return List.copyOf(user.values());
    }
  }

  /**
   * Adds or replaces a user profile (a built-in id can be overridden) and persists.
   *
   * @throws IllegalStateException when the site locked that id
   */
  public void saveUser(MeasurementProfile profile) {
    Objects.requireNonNull(profile);
    if (isLocked(profile.id())) {
      throw new IllegalStateException(
          "Measurement profile '%s' is locked by the site".formatted(profile.id()));
    }
    synchronized (user) {
      user.put(profile.id(), profile.withBuiltIn(false));
      persistUser();
    }
    merge();
  }

  public void deleteUser(String id) {
    boolean removed;
    synchronized (user) {
      removed = user.remove(id) != null;
      if (removed) {
        persistUser();
      }
    }
    if (removed) {
      merge();
    }
  }

  private void persistUser() {
    if (userFile == null) {
      return;
    }
    try {
      MeasurementProfileJson.write(userFile, new ArrayList<>(user.values()));
      if (remoteStore != null) {
        remoteStore.accept(userFile);
      }
    } catch (IOException e) {
      LOGGER.error("Cannot save the user measurement profiles: {}", userFile, e);
    }
  }

  /** Adds the profiles of a document to the user's, replacing same ids. */
  public List<MeasurementProfile> importFrom(Path path) throws IOException {
    List<MeasurementProfile> profiles = MeasurementProfileJson.read(path);
    synchronized (user) {
      profiles.forEach(p -> user.put(p.id(), p.withBuiltIn(false)));
      persistUser();
    }
    merge();
    return profiles;
  }

  public void exportTo(Path path, List<MeasurementProfile> profiles) throws IOException {
    MeasurementProfileJson.write(path, profiles);
  }

  // ── active profile ──

  /** Explicit choice, or {@code null} for automatic; it wins over the default. */
  public void select(String id) {
    choose(id == null || profile(id).isEmpty() ? AUTOMATIC : id);
  }

  /** Forgets the explicit choice, so that the default applies, and notifies in any case. */
  void clearSelection() {
    storeChoice(null);
    fireChanged();
  }

  private void choose(String value) {
    if (!Objects.equals(choice, value)) {
      storeChoice(value);
      fireChanged();
    }
  }

  private void storeChoice(String value) {
    choice = value;
    if (selectionStore != null) {
      selectionStore.setProperty(SELECTION_KEY, value == null ? "" : value);
    }
  }

  /** The explicit choice, else the default; {@code null} when automatic. */
  public String selectedId() {
    String current = choice;
    if (current == null) {
      return defaultId();
    }
    return AUTOMATIC.equals(current) ? null : current;
  }

  /** The profile used without explicit choice; {@code null} when automatic or unknown. */
  public String defaultId() {
    String id = defaultSource.get();
    return StringUtil.hasText(id) && profile(id).isPresent() ? id : null;
  }

  public boolean isAutomatic() {
    return selectedId() == null;
  }

  /** Modality of the selected series, used by the automatic choice. */
  public void setModality(String modality) {
    String value = StringUtil.hasText(modality) ? modality.trim() : null;
    if (!Objects.equals(this.modality, value)) {
      this.modality = value;
      if (isAutomatic()) {
        fireChanged();
      }
    }
  }

  public String getModality() {
    return modality;
  }

  /**
   * Lays a profile over the user's selection, as a UI profile does, until called with null; the
   * selection itself is untouched and comes back then.
   */
  public void override(String id) {
    String value = id == null || profile(id).isEmpty() ? null : id;
    if (!Objects.equals(overrideId, value)) {
      overrideId = value;
      fireChanged();
    }
  }

  /** The id a UI profile lays over the selection, null when none. */
  public String overrideId() {
    return overrideId;
  }

  /**
   * The profile laid over the selection, else the selected one, else the first matching the
   * modality, else the one of all tools.
   */
  public MeasurementProfile active() {
    String over = overrideId;
    if (over != null) {
      Optional<MeasurementProfile> p = profile(over);
      if (p.isPresent()) {
        return p.get();
      }
    }
    String selected = selectedId();
    if (selected != null) {
      Optional<MeasurementProfile> p = profile(selected);
      if (p.isPresent()) {
        return p.get();
      }
    }
    return matching(modality).orElseGet(() -> profile(MeasurementProfile.DEFAULT_ID).orElse(null));
  }

  /**
   * The profile of the automatic mode for a modality, by {@link LayeredEntries#pick}: when several
   * profiles name it, the user's own come first, then the site's, then the bundled ones — a profile
   * made for a modality is meant to replace the one shipped for it. Within one document the first
   * wins; the others are reported.
   */
  public Optional<MeasurementProfile> matching(String modality) {
    Merged<MeasurementProfile> current = merged;
    List<MeasurementProfile> candidates =
        current.entries().stream().filter(p -> !p.hidden() && p.matches(modality)).toList();
    return LayeredEntries.pick(
        candidates,
        p -> current.layerOf(p.id()),
        MeasurementProfile::id,
        "Measurement profile",
        modality);
  }

  public void addListener(Runnable listener) {
    listeners.add(Objects.requireNonNull(listener));
  }

  public void removeListener(Runnable listener) {
    listeners.remove(listener);
  }

  private void fireChanged() {
    listeners.forEach(Runnable::run);
  }
}
