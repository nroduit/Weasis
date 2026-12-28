/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.send;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.dcm4che3.net.Status;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.core.api.net.auth.OAuth2ServiceFactory;
import org.weasis.dicom.explorer.exp.StoreResult;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode;
import org.weasis.dicom.explorer.pref.node.AuthenticationPersistence;
import org.weasis.dicom.explorer.pref.node.DefaultDicomNode;
import org.weasis.dicom.explorer.pref.node.DicomWebNode;
import org.weasis.dicom.op.CStore;
import org.weasis.dicom.param.AdvancedParams;
import org.weasis.dicom.param.ConnectOptions;
import org.weasis.dicom.param.DicomNode;
import org.weasis.dicom.param.DicomProgress;
import org.weasis.dicom.param.DicomState;
import org.weasis.dicom.web.ContentType;

/**
 * Stores files on a storage node, without any interface: a C-STORE on a DICOM node, with its TLS
 * options, a STOW-RS on a DICOMweb node, with its authentication. A failure is in the state
 * returned, never shown.
 */
final class DicomSender {

  // "1.2.3 -> 272": an instance of the Failed SOP Sequence and its failure reason
  private static final Pattern STOW_FAILED = Pattern.compile("([0-9][0-9.]+) -> "); // NON-NLS

  private DicomSender() {}

  /**
   * @param callingAet the calling AE title of a C-STORE
   * @param files the files, or the folders that hold them
   */
  static StoreResult send(
      AbstractDicomNode node, String callingAet, List<String> files, DicomProgress progress) {
    return switch (node) {
      case DefaultDicomNode dicom -> cstore(dicom, callingAet, files, progress);
      case DicomWebNode web -> stow(web, files);
      default -> failure("Not a storage node: " + node); // NON-NLS
    };
  }

  /**
   * The instances a STOW-RS response refused, as {@link StowRS#buildErrorMessage} lists its Failed
   * SOP Sequence in the message of the state; none when the whole request failed.
   */
  static Set<String> failedInstances(DicomState state) {
    Set<String> failed = new LinkedHashSet<>();
    String message = state.getMessage();
    if (state.getStatus() == Status.OneOrMoreFailures && message != null) {
      Matcher matcher = STOW_FAILED.matcher(message);
      while (matcher.find()) {
        failed.add(matcher.group(1));
      }
    }
    return failed;
  }

  private static StoreResult failure(String message) {
    return StoreResult.failure(message);
  }

  private static StoreResult cstore(
      DefaultDicomNode node, String callingAet, List<String> files, DicomProgress progress) {
    AdvancedParams params = new AdvancedParams();
    ConnectOptions connectOptions = new ConnectOptions();
    connectOptions.setConnectTimeout(3000);
    connectOptions.setAcceptTimeout(5000);
    params.setConnectOptions(connectOptions);
    try {
      node.applyTls(params);
    } catch (IOException e) {
      return failure(e.getMessage());
    }
    DicomProgress listened = progress == null ? new DicomProgress() : progress;
    StoreResult.Collector responses = new StoreResult.Collector();
    listened.addProgressListener(responses);
    try {
      return responses.result(
          CStore.process(params, new DicomNode(callingAet), node.getDicomNode(), files, listened));
    } finally {
      listened.removeProgressListener(responses);
    }
  }

  private static StoreResult stow(DicomWebNode node, List<String> files) {
    AuthMethod auth = AuthenticationPersistence.getAuthMethod(node.getAuthMethodUid());
    if (!OAuth2ServiceFactory.NO_AUTH.equals(auth)) {
      String oldCode = auth.getCode();
      if (auth.getToken() == null) {
        return failure("No access token for " + node.getDescription()); // NON-NLS
      }
      if (!Objects.equals(oldCode, auth.getCode())) {
        AuthenticationPersistence.saveMethod();
      }
    }
    try (StowRS stowRS =
        new StowRS(
            node.getUrl().toString(),
            ContentType.APPLICATION_DICOM,
            AppProperties.WEASIS_NAME,
            node.getHeaders())) {
      DicomState state = stowRS.uploadDicom(files, true, auth);
      return StoreResult.of(state, failedInstances(state));
    } catch (Exception e) {
      return failure("STOW-RS: " + e.getMessage()); // NON-NLS
    }
  }
}
