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

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.net.Status;
import org.weasis.dicom.param.DicomProgress;
import org.weasis.dicom.param.DicomState;
import org.weasis.dicom.param.ProgressListener;

/**
 * What a storage node answered to a send, instance by instance when it told: a node may keep some
 * objects and refuse others, and only the ones it keeps are stored.
 *
 * @param state the answer of the node, or the failure of the transport
 * @param stored the SOP Instance UIDs the node acknowledged one by one (C-STORE); null when it
 *     answered for all at once (STOW-RS), every instance being stored then unless the send failed
 *     or the instance is among {@code failed}
 * @param failed the SOP Instance UIDs the node refused
 */
public record StoreResult(DicomState state, Set<String> stored, Set<String> failed) {

  public StoreResult {
    Objects.requireNonNull(state);
    stored = stored == null ? null : Set.copyOf(stored);
    failed = failed == null ? Set.of() : Set.copyOf(failed);
  }

  /**
   * An answer for all the instances at once (STOW-RS).
   *
   * @param failed the instances of its Failed SOP Sequence, the others being stored
   */
  public static StoreResult of(DicomState state, Set<String> failed) {
    return new StoreResult(state, null, failed);
  }

  /** A send that did not reach the node: nothing is stored. */
  public static StoreResult failure(String message) {
    return new StoreResult(new DicomState(Status.UnableToProcess, message, null), Set.of(), null);
  }

  /** Every instance is stored. */
  public boolean complete() {
    return failed.isEmpty() && state.getStatus() == Status.Success;
  }

  /** At least one instance is stored. */
  public boolean anyStored() {
    return stored == null
        ? state.getStatus() == Status.Success || !failed.isEmpty()
        : !stored.isEmpty();
  }

  /** Whether the node keeps the instance. */
  public boolean isStored(String sopInstanceUid) {
    if (sopInstanceUid == null || failed.contains(sopInstanceUid)) {
      return false;
    }
    return stored == null ? anyStored() : stored.contains(sopInstanceUid);
  }

  /** The reason of a failure, as the node or the transport gives it. */
  public String message() {
    return state.getMessage() == null ? state.getErrorMessage() : state.getMessage();
  }

  /**
   * Listens to the responses of a C-STORE and keeps which instances the node stored or refused: the
   * state of the association only tells the last response.
   */
  public static final class Collector implements ProgressListener {
    private final Set<String> stored = ConcurrentHashMap.newKeySet();
    private final Set<String> failed = ConcurrentHashMap.newKeySet();

    @Override
    public void handleProgression(DicomProgress progress) {
      Attributes response = progress.getAttributes();
      String uid = response == null ? null : response.getString(Tag.AffectedSOPInstanceUID);
      if (uid == null) {
        return;
      }
      if (isKept(response.getInt(Tag.Status, -1))) {
        stored.add(uid);
        failed.remove(uid);
      } else if (!stored.contains(uid)) {
        failed.add(uid);
      }
    }

    // A warning status stores the instance, with a coercion or without some elements
    static boolean isKept(int status) {
      return status == Status.Success
          || status == Status.CoercionOfDataElements
          || status == Status.ElementsDiscarded
          || status == Status.DataSetDoesNotMatchSOPClassWarning;
    }

    /** The result once the association is over. */
    public StoreResult result(DicomState state) {
      return new StoreResult(state, stored, failed);
    }
  }
}
