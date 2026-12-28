/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.fhir.internal;

import org.weasis.core.api.event.EventBus;
import org.weasis.dicom.fhir.FhirCast;
import org.weasis.plugin.WeasisPlugin;

public class Activator extends WeasisPlugin {

  public Activator(org.weasis.plugin.PluginContext context) {
    super(context);
  }

  @Override
  public void start() {
    EventBus.global().catalog().declare(FhirCast.eventTypes());
    FhirCast.startConfigured();
  }

  @Override
  public void stop() {
    FhirCast.stopCurrent();
    EventBus.global().catalog().forget("fhir"); // NON-NLS
  }
}
