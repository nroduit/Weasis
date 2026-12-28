/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.exp;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.swing.Action;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.ShortcutManager;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.ui.editor.ActionEntry;
import org.weasis.core.ui.util.DefaultAction;
import org.weasis.core.ui.util.WindowNotice;
import org.weasis.core.util.FileUtil;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.HangingProtocols;
import org.weasis.dicom.explorer.LoadLocalDicom;
import org.weasis.dicom.explorer.LoadProblem;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.TransferKind;
import org.weasis.dicom.explorer.items.ObjectItem;
import org.weasis.dicom.explorer.main.DicomExplorer;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode;
import org.weasis.dicom.explorer.pref.node.StorageNodes;
import org.weasis.dicom.param.DicomProgress;

/**
 * Sends the {@link NewObjects new objects} of a patient to a storage node without the send tool:
 * the service behind <i>Send new objects</i> and {@code dicom:send --new}.
 */
public final class NewObjectsSend {

  /**
   * @param objects the number of objects written and sent
   * @param stored how many of them the node keeps
   * @param answer what the node answered, null when there was nothing to send
   */
  public record Result(AbstractDicomNode node, int objects, int stored, StoreResult answer) {

    /** The node keeps every object sent. */
    public boolean complete() {
      return answer != null && answer.complete() && stored == objects;
    }

    /** The reason of a failure, as the node or the transport gives it. */
    public String message() {
      return answer == null ? "No new object" : answer.message(); // NON-NLS
    }
  }

  private NewObjectsSend() {}

  /** The patient of the selected viewer, as the explorer shows it; null without one. */
  public static MediaSeriesGroup currentPatient() {
    return GuiUtils.getUICore().getExplorerPlugin(DicomExplorer.NAME)
            instanceof DicomExplorer explorer
        ? explorer.getSelectedPatient()
        : null;
  }

  /** The number of new objects of the current patient. */
  public static int currentCount(DicomModel model) {
    return NewObjects.count(model, currentPatient());
  }

  /**
   * Stores files on a storage node through the send plugin.
   *
   * @return what the node answered; a failure when no plugin sends to such a node
   */
  public static StoreResult store(
      AbstractDicomNode node, List<String> files, DicomProgress progress) {
    for (DicomExportFactory factory : ExportHostTool.factories(TransferKind.NETWORK)) {
      Optional<StoreResult> result = factory.store(node, files, progress);
      if (result.isPresent()) {
        return result.get();
      }
    }
    return StoreResult.failure("No send plugin for " + node.getDescription()); // NON-NLS
  }

  /**
   * Writes the new objects of a patient and stores them on a node; the ones the node keeps are not
   * new anymore. Blocks until the node has answered: never called on the event thread.
   */
  public static Result send(
      DicomModel model, MediaSeriesGroup patient, AbstractDicomNode node, DicomProgress progress) {
    return send(model, patient, null, node, progress);
  }

  /**
   * The same for the new objects of one series only, when {@code only} is given: a key object, or
   * the graphics drawn on the images of a series.
   */
  public static Result send(
      DicomModel model,
      MediaSeriesGroup patient,
      MediaSeries<?> only,
      AbstractDicomNode node,
      DicomProgress progress) {
    Objects.requireNonNull(node);
    CheckTreeModel[] tree = new CheckTreeModel[1];
    GuiExecutor.invokeAndWait(
        () -> {
          tree[0] = new CheckTreeModel(model);
          tree[0].showNew(patient);
          if (only != null) {
            tree[0].keepOnly(only);
          }
        });
    Path folder =
        FileUtil.createTempDir(
            AppProperties.buildAccessibleTempDirectory("tmp", "send")); // NON-NLS
    Path prFolder =
        FileUtil.createTempDir(AppProperties.buildAccessibleTempDirectory("tmp", "pr")); // NON-NLS
    try {
      SendFiles files = SendFiles.write(tree[0], folder.toFile(), prFolder.toFile(), () -> false);
      if (files.count() == 0) {
        return new Result(node, 0, 0, null);
      }
      StoreResult answer =
          store(
              node, List.of(folder.toString()), progress == null ? new DicomProgress() : progress);
      Result result = new Result(node, files.count(), files.stored(answer), answer);
      if (answer.anyStored()) {
        files.markStored(answer);
        // the presentation states are objects of the study now
        DicomModel.LOADING_EXECUTOR.execute(
            new LoadLocalDicom(
                files.presentationStates(answer),
                false,
                model,
                HangingProtocols.OpeningViewer.ALL_PATIENTS));
      }
      return result;
    } finally {
      FileUtil.recursiveDelete(folder);
      prFolder.toFile().deleteOnExit();
    }
  }

  /**
   * The entry of File › Export: named with the number of new objects, disabled, with the reason,
   * when there is none.
   */
  public static Action buildAction(DicomModel model) {
    int count = currentCount(model);
    DefaultAction action =
        new DefaultAction(
            Messages.format("NewObjects.send", count),
            ResourceUtil.getIcon(ActionIcon.SEND),
            _ -> run(model));
    action.setEnabled(count > 0);
    // the label carries a count: the entry is named apart, and shows the key the user gave it
    action.putValue(ActionEntry.SLUG_PROPERTY, "send-new-objects"); // NON-NLS
    action.putValue(
        Action.ACCELERATOR_KEY,
        ShortcutManager.getInstance().getKeyStroke(ShortcutManager.ID_SEND_NEW_OBJECTS));
    if (count == 0) {
      action.putValue(Action.SHORT_DESCRIPTION, Messages.getString("NewObjects.none"));
    }
    return action;
  }

  /**
   * Sends the new objects of the current patient to the default node. Without a default node
   * nothing is sent: the send tool opens on the new objects, for the user to see the destination.
   */
  public static void run(DicomModel model) {
    MediaSeriesGroup patient = currentPatient();
    if (patient == null || NewObjects.count(model, patient) == 0) {
      return;
    }
    run(model, patient, null);
  }

  /** The same for the new object of an explorer item: the others stay new. */
  public static void run(DicomModel model, ObjectItem item) {
    NewObjects.newSeriesOf(model, item)
        .ifPresent(
            series -> {
              MediaSeriesGroup patient = model.getParent(series, DicomModel.patient);
              if (patient != null) {
                run(model, patient, series);
              }
            });
  }

  /**
   * The label of the action that sends one object: it names the default node, or tells that the
   * send tool opens.
   */
  public static String objectActionLabel() {
    return StorageNodes.defaultNode()
        .map(node -> Messages.format("NewObjects.send_to", node.getDisplayName()))
        .orElseGet(() -> Messages.getString("NewObjects.send_open"));
  }

  private static void run(DicomModel model, MediaSeriesGroup patient, MediaSeries<?> only) {
    Optional<AbstractDicomNode> node = StorageNodes.defaultNode();
    if (node.isEmpty()) {
      SendTool.open(null);
      return;
    }
    ExplorerTask<Result, String> task =
        new ExplorerTask<>(Messages.getString("NewObjects.sending"), false) {
          @Override
          protected Result doInBackground() {
            model.firePropertyChange(
                new ObservableEvent(ObservableEvent.BasicAction.LOADING_START, model, null, this));
            return send(model, patient, only, node.get(), new DicomProgress());
          }

          @Override
          protected void done() {
            model.firePropertyChange(
                new ObservableEvent(ObservableEvent.BasicAction.LOADING_STOP, model, null, this));
            report(model, node.get(), this);
          }
        };
    DicomModel.LOADING_EXECUTOR.execute(task);
  }

  // A line where the user looks, never a dialog: the result at the bottom of the window, a
  // failure in the explorer, where it waits with its reason and a way to try again
  private static void report(
      DicomModel model, AbstractDicomNode node, ExplorerTask<Result, String> task) {
    String name = node.getDisplayName();
    Result result;
    try {
      result = task.get();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return;
    } catch (Exception e) {
      failed(model, name, e.getCause() == null ? e.getMessage() : e.getCause().getMessage());
      return;
    }
    if (result.complete()) {
      WindowNotice.show(
          GuiUtils.getUICore().getActiveWindow(),
          Messages.format("NewObjects.stored", result.objects(), name));
    } else if (result.stored() > 0) {
      // the objects left are still new: the line that tries again sends only them
      LoadProblem.error(
              Messages.format(
                  "NewObjects.partly_stored",
                  result.stored(),
                  name,
                  result.objects() - result.stored()),
              result.message(),
              () -> run(model))
          .report();
    } else if (result.answer() != null) {
      failed(model, name, result.message());
    }
  }

  private static void failed(DicomModel model, String name, String reason) {
    LoadProblem.error(Messages.format("NewObjects.failed", name), reason, () -> run(model))
        .report();
  }
}
