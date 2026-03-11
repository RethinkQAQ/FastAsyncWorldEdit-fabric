/*
 * WorldEdit, a Minecraft world manipulation toolkit
 * Copyright (C) sk89q <http://www.sk89q.com>
 * Copyright (C) WorldEdit team and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.fastasyncworldedit.fabric;

import com.fastasyncworldedit.core.configuration.Settings;
import com.fastasyncworldedit.core.extent.processor.lighting.NMSRelighter;
import com.fastasyncworldedit.core.extent.processor.lighting.Relighter;
import com.fastasyncworldedit.core.math.IntPair;
import com.fastasyncworldedit.core.queue.IQueueExtent;
import com.fastasyncworldedit.core.util.MathMan;
import com.fastasyncworldedit.core.util.TaskManager;
import com.fastasyncworldedit.fabric.adapter.FabricPlatformAdapter;
import com.sk89q.worldedit.fabric.FaweThreadedLevelLightEngine;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArraySet;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.ReentrantLock;

public class FabricStarlightRelighter implements Relighter {

    private static final Logger LOGGER = LogManagerCompat.getLogger();
    private static final int CHUNKS_PER_BATCH = 1024; // 32*32
    private static final int CHUNKS_PER_BATCH_SQRT_LOG2 = 5;

    private final ReentrantLock lock = new ReentrantLock();
    private final ReentrantLock areaLock = new ReentrantLock();
    private final Long2ObjectLinkedOpenHashMap<LongSet> regions = new Long2ObjectLinkedOpenHashMap<>();
    private final NMSRelighter delegate;
    private final ServerLevel serverLevel;

    public FabricStarlightRelighter(ServerLevel serverLevel, IQueueExtent<?> queue) {
        this.serverLevel = serverLevel;
        this.delegate = new NMSRelighter(queue);
    }

    @Override
    public boolean addChunk(int cx, int cz, byte[] skipReason, int bitmask) {
        areaLock.lock();
        try {
            for (int x = cx - 1; x <= cx + 1; x++) {
                for (int z = cz - 1; z <= cz + 1; z++) {
                    long key = MathMan.pairInt(x >> CHUNKS_PER_BATCH_SQRT_LOG2, z >> CHUNKS_PER_BATCH_SQRT_LOG2);
                    LongSet chunks = regions.computeIfAbsent(key, k -> new LongArraySet(CHUNKS_PER_BATCH >> 2));
                    chunks.add(ChunkPos.asLong(x, z));
                }
            }
        } finally {
            areaLock.unlock();
        }
        return true;
    }

    @Override
    public void addLightUpdate(final int x, final int y, final int z) {
        delegate.addLightUpdate(x, y, z);
    }

    @Override
    public void fixLightingSafe(final boolean sky) {
        areaLock.lock();
        try {
            if (regions.isEmpty()) {
                return;
            }
            LongSet first = regions.removeFirst();
            fixLighting(first, () -> fixLightingSafe(true));
        } finally {
            areaLock.unlock();
        }
    }

    private void fixLighting(LongSet chunks, Runnable andThen) {
        Set<ChunkPos> coords = new HashSet<>();
        LongIterator it = chunks.iterator();
        while (it.hasNext()) {
            coords.add(new ChunkPos(it.nextLong()));
        }

        TaskManager.taskManager().task(() -> {
            List<CompletableFuture<?>> loadFutures = new ArrayList<>();
            for (final ChunkPos pos : coords) {
                loadFutures.add(
                        FabricPlatformAdapter.ensureLoaded(serverLevel, pos.x, pos.z)
                                .exceptionally(e -> {
                                    LOGGER.warn("Failed to load chunk {},{} for relighting", pos.x, pos.z);
                                    return null;
                                })
                );
            }

            CompletableFuture.allOf(loadFutures.toArray(new CompletableFuture[0])).thenRun(() -> invokeRelight(coords, andThen));
        });
    }

/*    private void invokeRelight(Set<ChunkPos> coords, Runnable andThen) {
        ThreadedLevelLightEngine lightEngine =
                (ThreadedLevelLightEngine) serverLevel.getChunkSource().getLightEngine();

        List<CompletableFuture<?>> lightFutures = new ArrayList<>();
        for (ChunkPos pos : coords) {
            LevelChunk chunk = serverLevel.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk == null) continue;
            lightEngine.setLightEnabled(pos, false);
            lightEngine.updateSectionStatus(SectionPos.of(pos, serverLevel.getMinSection()), false);
        }
        for (ChunkPos pos : coords) {
            LevelChunk chunk = serverLevel.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk == null) continue;
            lightFutures.add(lightEngine.lightChunk(chunk, false));
        }

        CompletableFuture.allOf(lightFutures.toArray(new CompletableFuture[0]))
                .thenRun(() -> {
                    TaskManager.taskManager().task(() -> postProcessChunks(coords));
                    TaskManager.taskManager().async(andThen);
                });
    }*/

    private void invokeRelight(Set<ChunkPos> coords, Runnable andThen) {
        FaweThreadedLevelLightEngine lightEngine = (FaweThreadedLevelLightEngine) serverLevel.getChunkSource().getLightEngine();
        lightEngine.fawe$relightChunks(
                coords,
                pos -> {},
                relit -> {
                    TaskManager.taskManager().task(() -> postProcessChunks(coords));
                    TaskManager.taskManager().async(andThen);
                }
        );
    }

    private void postProcessChunks(Set<ChunkPos> coords) {
        boolean delay = Settings.settings().LIGHTING.DELAY_PACKET_SENDING;
        for (final ChunkPos pos : coords) {
            if (delay || true) {
                FabricPlatformAdapter.sendChunk(
                        new IntPair(pos.x, pos.z),
                        serverLevel,
                        pos.x,
                        pos.z
                );
            }
        }
    }

    @Override
    public void clear() {

    }

    @Override
    public void removeLighting() {
        delegate.removeLighting();
    }

    @Override
    public void fixBlockLighting() {
        fixLightingSafe(true);
    }

    @Override
    public void fixSkyLighting() {
        fixLightingSafe(true);
    }

    @Override
    public boolean isEmpty() {
        return true;
    }

    @Override
    public ReentrantLock getLock() {
        return lock;
    }

    @Override
    public boolean isFinished() {
        return false;
    }

    @Override
    public void close() throws Exception {
        fixLightingSafe(true);
    }

}
