/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.pref;

import java.nio.file.Path;

/** Sets the origin policy of a link for the tests of the other packages. */
public final class OriginPolicyAccess {

  private OriginPolicyAccess() {}

  /** The policy of a link that trusts these origins and refuses the others without asking. */
  public static void trustOnly(Path installDir, String origins) {
    OriginPolicy.set(
        new OriginPolicy(installDir, origins, null, o -> OriginPolicy.Decision.REFUSE));
  }

  public static void reset() {
    OriginPolicy.set(null);
  }
}
