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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class DownloadStrategyTest {

  @Test
  void aStrategyIsNamedAsTheCommandsAndAManifestDo() {
    assertAll(
        () ->
            assertEquals(
                Optional.of(DownloadStrategy.PROTOCOL_THEN_REST),
                DownloadStrategy.parse(" protocol-then-rest ")), // NON-NLS
        () ->
            assertEquals(
                Optional.of(DownloadStrategy.PROTOCOL),
                DownloadStrategy.parse("PROTOCOL")), // NON-NLS
        () -> assertEquals(Optional.of(DownloadStrategy.NONE), DownloadStrategy.parse("none")),
        () -> assertEquals(Optional.empty(), DownloadStrategy.parse("hung")), // NON-NLS
        () -> assertEquals(Optional.empty(), DownloadStrategy.parse(" ")),
        () -> assertEquals(Optional.empty(), DownloadStrategy.parse(null)),
        () -> {
          for (DownloadStrategy strategy : DownloadStrategy.values()) {
            assertEquals(Optional.of(strategy), DownloadStrategy.parse(strategy.id()));
          }
        });
  }

  @Test
  void onlyTheProtocolStrategiesLetTheHangingDecide() {
    assertAll(
        () -> assertTrue(DownloadStrategy.ALL.startsAtOnce()),
        () -> assertFalse(DownloadStrategy.ALL.followsProtocol()),
        () -> assertTrue(DownloadStrategy.PROTOCOL_THEN_REST.followsProtocol()),
        () -> assertTrue(DownloadStrategy.PROTOCOL.followsProtocol()),
        () -> assertTrue(DownloadStrategy.PROTOCOL.startsAtOnce(), "the probes start"),
        () -> assertFalse(DownloadStrategy.NONE.startsAtOnce()),
        () -> assertFalse(DownloadStrategy.NONE.followsProtocol()));
  }

  @Test
  void aLoadCanCarryItsOwnStrategy() {
    assertNull(DownloadStrategy.forced());

    DownloadStrategy inside =
        DownloadStrategy.with(
            DownloadStrategy.PROTOCOL,
            () -> {
              // a nested start without a strategy of its own keeps the one around it
              assertEquals(
                  DownloadStrategy.PROTOCOL,
                  DownloadStrategy.with(null, DownloadStrategy::current));
              assertEquals(
                  DownloadStrategy.NONE,
                  DownloadStrategy.with(DownloadStrategy.NONE, DownloadStrategy::current));
              return DownloadStrategy.current();
            });

    assertAll(
        () -> assertEquals(DownloadStrategy.PROTOCOL, inside),
        () -> assertNull(DownloadStrategy.forced(), "the strategy ends with the start"));
  }
}
