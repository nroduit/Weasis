/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.hp;

import com.formdev.flatlaf.util.SystemFileChooser;
import java.awt.Window;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import javax.swing.JOptionPane;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.command.CommandManager;
import org.weasis.core.api.command.CommandOrigin;
import org.weasis.core.api.command.CommandResult;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.HangingProtocols.OpeningViewer;
import org.weasis.dicom.explorer.LoadLocalDicom;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.PluginOpeningStrategy;
import org.weasis.dicom.explorer.pref.node.DicomEcho;

/**
 * Loads the studies of a session that are not loaded, before its display is restored. The study
 * identifiers are the reference, where they came from is a hint:
 *
 * <ol>
 *   <li>the files and folders of a local study are read again when they are still there, without a
 *       question: nothing leaves the machine;
 *   <li>the studies of a DICOM node are retrieved through the verb, so the rights and the
 *       credentials of today apply: once the user agrees when he can be asked, at once for a caller
 *       that asked for the load;
 *   <li>what is still missing (a disc removed, a folder moved, an archive that refuses) is asked
 *       for when the user can be: he gives a folder or a disc, or skips.
 * </ol>
 *
 * No viewer opens while loading: the session is the only one that lays the display out. Runs off
 * the event dispatch thread.
 */
final class SessionLoader {

  private static final Logger LOGGER = LoggerFactory.getLogger(SessionLoader.class);

  /** The captions a question lists before it says how many more there are. */
  private static final int LISTED = 8;

  private SessionLoader() {}

  /** The studies the session shows that are not loaded. */
  static List<String> missing(Session session, DicomModel model) {
    return missing(session.studies(), model);
  }

  private static List<String> missing(Collection<String> studies, DicomModel model) {
    return studies.stream().filter(uid -> model.getStudyNode(uid) == null).toList();
  }

  /**
   * Loads what the session needs.
   *
   * @param ask whether the user is asked: to agree to a retrieve, to give a folder. Without it the
   *     retrieve runs, as the caller asked for the load, and nothing is asked
   * @param origin who asks, for the policy of the retrieve
   * @return the studies the session shows that are still not loaded
   */
  static List<String> load(Session session, DicomModel model, boolean ask, CommandOrigin origin) {
    loadFiles(readablePaths(session, model), model);

    Map<String, List<String>> remote = new LinkedHashMap<>();
    for (Session.Source source : session.sources()) {
      List<String> absent = missing(source.studies(), model);
      if (!source.local()
          && !absent.isEmpty()
          && DicomEcho.findNode(source.archive()).isPresent()) {
        remote.put(source.archive(), absent);
      }
    }
    if (!remote.isEmpty() && (!ask || confirmRetrieve(session, remote))) {
      remote.forEach((archive, uids) -> uids.forEach(uid -> retrieve(archive, uid, model, origin)));
    }

    List<String> missing = missing(session, model);
    boolean again = false;
    while (ask && !missing.isEmpty()) {
      List<Path> chosen = askForFiles(session, missing, again);
      if (chosen.isEmpty()) {
        break;
      }
      loadFiles(chosen, model);
      List<String> still = missing(session, model);
      again = still.size() == missing.size();
      missing = still;
    }
    return missing;
  }

  /** The files and folders of the local studies that are not loaded and can be read now. */
  static List<Path> readablePaths(Session session, DicomModel model) {
    List<Session.Source> sources = new ArrayList<>(session.sources());
    sources.addAll(session.detail().others());
    Set<Path> paths = new LinkedHashSet<>();
    for (Session.Source source : sources) {
      if (!source.local() || missing(source.studies(), model).isEmpty()) {
        continue;
      }
      for (String text : source.paths()) {
        try {
          Path path = Path.of(text);
          if (Files.isReadable(path)) {
            paths.add(path);
          }
        } catch (InvalidPathException e) {
          LOGGER.debug("A path of the session is not one of this system");
        }
      }
    }
    return List.copyOf(paths);
  }

  /** Reads files and folders into the model and waits for the end; no viewer opens. */
  static void loadFiles(List<Path> paths, DicomModel model) {
    if (paths.isEmpty()) {
      return;
    }
    File[] files = paths.stream().map(Path::toFile).toArray(File[]::new);
    LoadLocalDicom task =
        new LoadLocalDicom(
            files, true, model, new PluginOpeningStrategy(OpeningViewer.NONE, false, false));
    DicomModel.LOADING_EXECUTOR.execute(task);
    try {
      task.get();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (ExecutionException | CancellationException e) {
      LOGGER.warn("The files of a session could not be read", e);
    }
  }

  /**
   * Retrieves a study from a DICOM node of this installation, through the verb so the policy of the
   * caller and the rights of the user apply.
   *
   * @return true when the study is loaded afterwards
   */
  static boolean retrieve(String archive, String studyUid, DicomModel model, CommandOrigin origin) {
    CommandManager commands = CommandManager.current();
    if (commands == null) {
      return false;
    }
    CommandResult result =
        commands.run(
            List.of(
                "dicom:retrieve", // NON-NLS
                "--node", // NON-NLS
                archive,
                "--study", // NON-NLS
                studyUid,
                "--wait", // NON-NLS
                "all"), // NON-NLS
            origin);
    boolean loaded = result.status() == CommandResult.OK && model.getStudyNode(studyUid) != null;
    if (!loaded) {
      LOGGER.info("A study of a session could not be retrieved from {}", archive);
    }
    return loaded;
  }

  /**
   * The session with the places its local studies were read from in this run, when they are known:
   * a folder the user gave after it moved is where the next restore looks first.
   */
  static Session relocated(Session session) {
    List<Session.Source> sources = new ArrayList<>();
    boolean changed = false;
    for (Session.Source source : session.sources()) {
      List<String> paths = source.local() ? LocalSources.of(source.studies()) : List.of();
      if (!paths.isEmpty() && !paths.equals(source.paths())) {
        sources.add(new Session.Source(source.archive(), source.studies(), paths));
        changed = true;
      } else {
        sources.add(source);
      }
    }
    return changed ? session.withSources(sources) : session;
  }

  // ------------------------------------------------------------------------------- questions

  private static boolean confirmRetrieve(Session session, Map<String, List<String>> remote) {
    StringBuilder text = new StringBuilder(Messages.getString("Sessions.retrieve"));
    remote.forEach(
        (archive, uids) -> {
          text.append("\n\n").append(SessionsDialog.archiveName(archive)).append(':');
          appendCaptions(text, session, uids);
        });
    Object[] options = {
      Messages.getString("Sessions.retrieve.load"), Messages.getString("Sessions.skip")
    };
    return GuiExecutor.invokeAndRethrow(
        () ->
            JOptionPane.showOptionDialog(
                    owner(),
                    text.toString(),
                    title(session),
                    JOptionPane.DEFAULT_OPTION,
                    JOptionPane.QUESTION_MESSAGE,
                    null,
                    options,
                    options[0])
                == 0);
  }

  /** Asks for the folder or the disc of the missing studies; empty when the user skips. */
  private static List<Path> askForFiles(Session session, List<String> missing, boolean again) {
    StringBuilder text =
        new StringBuilder(
            Messages.getString(again ? "Sessions.missing.again" : "Sessions.missing")); // NON-NLS
    text.append('\n');
    appendCaptions(text, session, missing);
    Object[] options = {Messages.getString("Sessions.choose"), Messages.getString("Sessions.skip")};
    return GuiExecutor.invokeAndRethrow(
        () -> {
          int choice =
              JOptionPane.showOptionDialog(
                  owner(),
                  text.toString(),
                  title(session),
                  JOptionPane.DEFAULT_OPTION,
                  JOptionPane.QUESTION_MESSAGE,
                  null,
                  options,
                  options[0]);
          if (choice != 0) {
            return List.<Path>of();
          }
          SystemFileChooser chooser = new SystemFileChooser();
          chooser.setFileSelectionMode(SystemFileChooser.DIRECTORIES_ONLY);
          chooser.setMultiSelectionEnabled(true);
          if (chooser.showOpenDialog(owner()) != SystemFileChooser.APPROVE_OPTION) {
            return List.<Path>of();
          }
          File[] selected = chooser.getSelectedFiles();
          List<Path> paths = new ArrayList<>();
          if (selected != null) {
            for (File file : selected) {
              paths.add(file.toPath());
            }
          }
          return paths;
        });
  }

  private static void appendCaptions(StringBuilder text, Session session, List<String> uids) {
    for (int i = 0; i < uids.size() && i < LISTED; i++) {
      text.append("\n  • ").append(session.caption(uids.get(i))); // NON-NLS
    }
    if (uids.size() > LISTED) {
      text.append("\n  ").append(Messages.format("Sessions.more", uids.size() - LISTED)); // NON-NLS
    }
  }

  private static String title(Session session) {
    return Messages.format("Sessions.title.one", SessionActions.label(session));
  }

  static Window owner() {
    return GuiUtils.getUICore().getActiveWindow();
  }
}
