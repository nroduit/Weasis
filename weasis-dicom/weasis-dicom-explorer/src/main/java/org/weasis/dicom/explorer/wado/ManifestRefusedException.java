/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.wado;

import org.weasis.core.api.command.CommandPolicy;

/**
 * A manifest names an archive the policy of this instance does not let the caller reach. Nothing of
 * the manifest is downloaded.
 */
public class ManifestRefusedException extends RuntimeException {
  private final transient CommandPolicy.Refusal refusal;

  public ManifestRefusedException(CommandPolicy.Refusal refusal) {
    super(refusal.message());
    this.refusal = refusal;
  }

  public CommandPolicy.Refusal refusal() {
    return refusal;
  }
}
