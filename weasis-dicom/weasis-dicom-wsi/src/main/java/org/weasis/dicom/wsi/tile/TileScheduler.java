/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wsi.tile;

import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.dicom.wsi.WsiSettings;
import org.weasis.dicom.wsi.model.TileId;
import org.weasis.dicom.wsi.source.ReadTicket;
import org.weasis.dicom.wsi.source.TileSource;
import org.weasis.opencv.data.PlanarImage;

/**
 * Loads the tiles of one slide view following its viewport. Each {@link #update} replaces the queue
 * with the tiles of the new plan, so tiles that left the viewport are never read, and pins the
 * painted tiles of the plan in the cache until the next update. At most {@code concurrency} reads
 * of the view run at once, on a pool shared by all views.
 *
 * <p>A read is of one tile, or of several of the same level when they come from a server; it is
 * then given up once all its tiles left the plan, and a tile that failed is tried again later.
 */
public final class TileScheduler implements AutoCloseable {
  private static final Logger LOGGER = LoggerFactory.getLogger(TileScheduler.class);

  private static final Executor SHARED_EXECUTOR =
      Executors.newCachedThreadPool(Thread.ofPlatform().name("wsi-tile-", 0).daemon().factory());

  /** Receives each tile once it is in the cache, on a worker thread. */
  @FunctionalInterface
  public interface TileListener {
    void tileLoaded(TileId tile);
  }

  private final TileSource source;
  private final TileCache cache;
  private final Executor executor;
  private final int concurrency;
  private final TileListener listener;

  // Guarded by this
  private final Deque<TileId> pending = new ArrayDeque<>();
  private final Set<TileCache.Key> pinned = new HashSet<>();
  private TilePlan plan = TilePlan.EMPTY;
  private int workers;
  private boolean closed;

  /** Most tiles asked for in one request to a server. */
  static final int MAX_BATCH = 16;

  /** How long a tile a server did not give is left alone. */
  private static final Duration RETRY_DELAY = Duration.ofSeconds(5);

  /** Most times a tile is asked for again while the view stays where it is. */
  static final int MAX_RETRIES = 3;

  /** When reading a tile failed last, and how many times in a row. */
  private record Failure(long nanos, int count) {}

  private final Duration retryDelay;

  /** The tiles one worker reads together. */
  private record Batch(List<TileId> tiles, ReadTicket ticket) {}

  private final Map<TileId, Batch> inFlight = new ConcurrentHashMap<>();
  private final Map<TileId, Failure> failed = new ConcurrentHashMap<>();

  /**
   * With the shared cache and pool, and the concurrency of {@link WsiSettings#TILE_THREADS}, or of
   * {@link WsiSettings#STREAM_REQUESTS} for the tiles of a server.
   */
  public TileScheduler(TileSource source, TileListener listener) {
    this(
        source,
        TileCache.getInstance(),
        SHARED_EXECUTOR,
        source.isRemote() ? WsiSettings.streamRequests() : WsiSettings.tileThreads(),
        listener);
  }

  /**
   * @param executor runs the workers
   * @param concurrency the most reads of this view at once
   */
  public TileScheduler(
      TileSource source,
      TileCache cache,
      Executor executor,
      int concurrency,
      TileListener listener) {
    this(source, cache, executor, concurrency, listener, RETRY_DELAY);
  }

  TileScheduler(
      TileSource source,
      TileCache cache,
      Executor executor,
      int concurrency,
      TileListener listener,
      Duration retryDelay) {
    this.retryDelay = Objects.requireNonNull(retryDelay);
    this.source = Objects.requireNonNull(source);
    this.cache = Objects.requireNonNull(cache);
    this.executor = Objects.requireNonNull(executor);
    this.concurrency = Math.max(1, concurrency);
    this.listener = Objects.requireNonNull(listener);
  }

  public TileSource source() {
    return source;
  }

  /**
   * Plans the first focal plane and optical path for a new viewport and schedules what is missing.
   */
  public TilePlan update(Rectangle2D viewport, double downsample) {
    return update(viewport, downsample, 0, 0);
  }

  /**
   * @param viewport the visible area in base level pixels
   * @param downsample base level pixels per screen pixel
   */
  public synchronized TilePlan update(
      Rectangle2D viewport, double downsample, int focalPlane, int opticalPath) {
    return update(viewport, downsample, focalPlane, opticalPath, null);
  }

  /**
   * @param motion how the viewport moved since the last update, in base level pixels, for loading
   *     ahead of a pan; null when unknown
   */
  public synchronized TilePlan update(
      Rectangle2D viewport, double downsample, int focalPlane, int opticalPath, Point2D motion) {
    if (closed) {
      return TilePlan.EMPTY;
    }
    plan = TilePlan.of(source.slide(), viewport, downsample, focalPlane, opticalPath, motion);
    repin(plan);
    pending.clear();
    if (source.isRemote()) {
      giveUp(new HashSet<>(plan.ordered()));
    }
    for (TileId tile : plan.ordered()) {
      if (cache.get(key(tile)) == null && !inFlight.containsKey(tile) && !isLeftAlone(tile)) {
        pending.addLast(tile);
      }
    }
    startWorkers();
    return plan;
  }

  // Guarded by this
  private void startWorkers() {
    int start = Math.min(concurrency - workers, pending.size());
    for (int i = 0; i < start; i++) {
      workers++;
      executor.execute(this::work);
    }
  }

  // The view may stay where it is: nothing else would ask for the tile again
  private synchronized void retry(TileId tile) {
    if (!closed
        && plan.ordered().contains(tile)
        && cache.get(key(tile)) == null
        && !inFlight.containsKey(tile)
        && !pending.contains(tile)) {
      pending.addLast(tile);
      startWorkers();
    }
  }

  // A read goes on when one of its tiles is still wanted
  private void giveUp(Set<TileId> wanted) {
    for (Batch batch : Set.copyOf(inFlight.values())) {
      if (batch.tiles().stream().noneMatch(wanted::contains)) {
        batch.tiles().forEach(t -> inFlight.remove(t, batch));
        batch.ticket().cancel();
      }
    }
  }

  private boolean isLeftAlone(TileId tile) {
    Failure failure = failed.get(tile);
    return failure != null
        && !(source.isRemote() && System.nanoTime() - failure.nanos() > retryDelay.toNanos());
  }

  public synchronized TilePlan plan() {
    return plan;
  }

  /**
   * The cached image of a tile. Valid until the next {@link #update} for a painted tile of the
   * current plan, which stays pinned until then.
   */
  public Optional<PlanarImage> tile(TileId tile) {
    return Optional.ofNullable(cache.get(key(tile)));
  }

  /** A cached tile of any plan, pinned until {@link #giveBack}; see {@link TileCache#borrow}. */
  public Optional<PlanarImage> borrow(TileId tile) {
    return cache.borrow(key(tile));
  }

  public void giveBack(TileId tile) {
    cache.giveBack(key(tile));
  }

  /**
   * Whether reading the tile failed. It is not tried again by this scheduler, unless it comes from
   * a server.
   */
  public boolean hasFailed(TileId tile) {
    return failed.containsKey(tile);
  }

  /** Stops loading, unpins the tiles and drops them from the cache. */
  @Override
  public synchronized void close() {
    closed = true;
    pending.clear();
    inFlight.values().forEach(batch -> batch.ticket().cancel());
    pinned.forEach(cache::unpin);
    pinned.clear();
    plan = TilePlan.EMPTY;
    cache.removeAll(source);
  }

  private TileCache.Key key(TileId tile) {
    return new TileCache.Key(source, tile);
  }

  private void repin(TilePlan newPlan) {
    Set<TileCache.Key> keys = new HashSet<>();
    newPlan.painted().forEach(t -> keys.add(key(t)));
    for (TileCache.Key key : keys) {
      if (!pinned.contains(key)) {
        cache.pin(key);
      }
    }
    for (TileCache.Key key : pinned) {
      if (!keys.contains(key)) {
        cache.unpin(key);
      }
    }
    pinned.clear();
    pinned.addAll(keys);
  }

  private void work() {
    while (true) {
      Batch batch;
      synchronized (this) {
        batch = closed ? null : nextBatch();
        if (batch == null) {
          workers--;
          return;
        }
        for (TileId tile : batch.tiles()) {
          inFlight.put(tile, batch);
        }
      }
      try {
        source.readTiles(batch.tiles(), new Receiver(batch), batch.ticket());
      } catch (RuntimeException | Error e) { // NOSONAR a worker never ends without its count
        LOGGER.error("Reading tiles", e);
        batch.tiles().stream().filter(t -> inFlight.get(t) == batch).forEach(this::fail);
      } finally {
        batch.tiles().forEach(t -> inFlight.remove(t, batch));
      }
    }
  }

  // The tiles of a server are shared out between the requests, so that all of them bring tiles at
  // once; the first ones, at the center of the view, still come first
  private Batch nextBatch() {
    TileId first = pending.pollFirst();
    if (first == null) {
      return null;
    }
    List<TileId> tiles = new ArrayList<>();
    tiles.add(first);
    if (source.isRemote()) {
      int size = Math.clamp(Math.ceilDiv(pending.size() + 1, concurrency), 1, MAX_BATCH);
      while (tiles.size() < size
          && !pending.isEmpty()
          && pending.peekFirst().level() == first.level()) {
        tiles.add(pending.pollFirst());
      }
    }
    return new Batch(List.copyOf(tiles), new ReadTicket());
  }

  private void fail(TileId tile) {
    Failure failure =
        failed.merge(
            tile,
            new Failure(System.nanoTime(), 1),
            (old, now) -> new Failure(now.nanos(), old.count() + 1));
    if (source.isRemote() && failure.count() <= MAX_RETRIES) {
      CompletableFuture.delayedExecutor(retryDelay.toMillis(), TimeUnit.MILLISECONDS)
          .execute(() -> retry(tile));
    }
  }

  private final class Receiver implements TileSource.TileReceiver {
    private final Batch batch;

    Receiver(Batch batch) {
      this.batch = batch;
    }

    @Override
    public void tileRead(TileId tile, PlanarImage image) {
      synchronized (TileScheduler.this) {
        // A tile given up may be read again by another worker
        if (closed || inFlight.get(tile) != batch) {
          image.release();
          return;
        }
        cache.put(key(tile), image);
        failed.remove(tile);
        inFlight.remove(tile, batch);
      }
      listener.tileLoaded(tile);
    }

    @Override
    public void tileFailed(TileId tile, Exception cause) {
      fail(tile);
      LOGGER.warn("Cannot read tile {}", tile, cause);
    }
  }
}
