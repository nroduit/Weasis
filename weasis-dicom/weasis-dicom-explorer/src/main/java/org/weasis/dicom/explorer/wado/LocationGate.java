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

import java.util.Optional;
import org.weasis.core.api.command.CommandPolicy;

/**
 * What refuses a location a load finds on its way, such as the archive a manifest names. A load
 * started by a command carries the check of its caller to the task that downloads; a load started
 * by a person carries {@link #OPEN}.
 */
@FunctionalInterface
public interface LocationGate {
  LocationGate OPEN = location -> Optional.empty();

  Optional<CommandPolicy.Refusal> check(String location);
}
