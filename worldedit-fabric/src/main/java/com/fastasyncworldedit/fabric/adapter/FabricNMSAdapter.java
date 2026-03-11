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

package com.fastasyncworldedit.fabric.adapter;

import com.fastasyncworldedit.core.Fawe;
import com.fastasyncworldedit.core.math.IntPair;
import com.fastasyncworldedit.core.util.MathMan;
import com.fastasyncworldedit.core.util.ReflectionUtils;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import com.sk89q.worldedit.world.block.BlockTypesCache;
import net.minecraft.world.level.block.Block;
import org.apache.logging.log4j.Logger;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.StampedLock;
import java.util.function.IntFunction;

public class FabricNMSAdapter {

    private static final Logger LOGGER = LogManagerCompat.getLogger();

    private static final ConcurrentHashMap<String, ConcurrentHashMap<IntPair, ChunkSendLock>> WORLD_SENDING_CHUNKS =
            new ConcurrentHashMap<>();

    public static ConcurrentHashMap<IntPair, ChunkSendLock> getWorldSendingChunksMap(String worldName) {
        return WORLD_SENDING_CHUNKS.computeIfAbsent(worldName, k -> new ConcurrentHashMap<>());
    }

    public static int createPalette(
            int[] blockToPalette,
            int[] paletteToBlock,
            int[] blocksCopy,
            char[] set,
            FabricFaweAdapter adapter,   // 替代 CachedBukkitAdapter
            final boolean globalKindaDoesNotExist
    ) {
        int numPaletteEntries = 0;
        for (int i = 0; i < 4096; i++) {
            int ordinal = set[i];
            ordinal = Math.max(ordinal, BlockTypesCache.ReservedIDs.AIR);
            int palette = blockToPalette[ordinal];
            if (palette == Integer.MAX_VALUE) {
                blockToPalette[ordinal] = numPaletteEntries;
                paletteToBlock[numPaletteEntries] = ordinal;
                numPaletteEntries++;
            }
        }
        mapPalette(blockToPalette, paletteToBlock, blocksCopy, set, adapter,
                numPaletteEntries, globalKindaDoesNotExist);
        return numPaletteEntries;
    }

    public static int createPalette(
            int layer,
            int[] blockToPalette,
            int[] paletteToBlock,
            int[] blocksCopy,
            IntFunction<char[]> get,
            char[] set,
            FabricFaweAdapter adapter,   // 替代 CachedBukkitAdapter
            final boolean globalKindaDoesNotExist
    ) {
        int numPaletteEntries = 0;
        char[] getArr = null;
        for (int i = 0; i < 4096; i++) {
            char ordinal = set[i];
            if (ordinal == BlockTypesCache.ReservedIDs.__RESERVED__) {
                if (getArr == null) {
                    getArr = get.apply(layer);
                }
                ordinal = getArr[i];
                set[i] = (char) Math.max(ordinal, BlockTypesCache.ReservedIDs.AIR);
            }
            int palette = blockToPalette[ordinal];
            if (palette == Integer.MAX_VALUE) {
                blockToPalette[ordinal] = numPaletteEntries;
                paletteToBlock[numPaletteEntries] = ordinal;
                numPaletteEntries++;
            }
        }
        mapPalette(blockToPalette, paletteToBlock, blocksCopy, set, adapter,
                numPaletteEntries, globalKindaDoesNotExist);
        return numPaletteEntries;
    }

    private static void mapPalette(
            int[] blockToPalette,
            int[] paletteToBlock,
            int[] blocksCopy,
            char[] set,
            FabricFaweAdapter adapter,
            int numPaletteEntries,
            boolean globalKindaDoesNotExist
    ) {
        int bitsPerEntry = MathMan.log2nlz(numPaletteEntries - 1);
        if (!globalKindaDoesNotExist && bitsPerEntry > 8 && adapter != null) {
            System.arraycopy(adapter.getIbdToOrdinal(), 0, paletteToBlock,
                    0, adapter.getIbdToOrdinal().length);
            System.arraycopy(adapter.getOrdinalToIbdID(), 0, blockToPalette,
                    0, adapter.getOrdinalToIbdID().length);
        }
        int oldVal = blockToPalette[BlockTypesCache.ReservedIDs.__RESERVED__];
        blockToPalette[BlockTypesCache.ReservedIDs.__RESERVED__] =
                blockToPalette[BlockTypesCache.ReservedIDs.AIR];
        for (int i = 0; i < 4096; i++) {
            int ordinal = set[i];
            int palette = blockToPalette[ordinal];
            blocksCopy[i] = palette;
        }
        blockToPalette[BlockTypesCache.ReservedIDs.__RESERVED__] = oldVal;
    }

    protected static <LevelChunkSection> boolean setSectionAtomic(
            String worldName,
            IntPair pair,
            LevelChunkSection[] sections,
            LevelChunkSection expected,
            LevelChunkSection value,
            int layer
    ) {
        if (layer < 0 || layer >= sections.length) return false;
        if (Fawe.isMainThread()) {
            return ReflectionUtils.compareAndSet(sections, expected, value, layer);
        }
        StampLockHolder holder = new StampLockHolder();
        ConcurrentHashMap<IntPair, ChunkSendLock> chunks = getWorldSendingChunksMap(worldName);
        chunks.compute(pair, (k, lock) -> {
            if (lock == null) lock = new ChunkSendLock();
            else if (lock.writeWaiting) {
                throw new IllegalStateException(
                        "Attempting to write chunk section when write is already ongoing");
            }
            holder.stamp = lock.lock.tryWriteLock();
            holder.chunkLock = lock;
            lock.writeWaiting = true;
            return lock;
        });
        try {
            if (holder.stamp == 0) {
                holder.stamp = holder.chunkLock.lock.writeLock();
            }
            return ReflectionUtils.compareAndSet(sections, expected, value, layer);
        } finally {
            chunks = getWorldSendingChunksMap(worldName);
            chunks.computeIfPresent(pair, (k, lock) -> {
                if (lock != holder.chunkLock) {
                    throw new IllegalStateException(
                            "SENDING_CHUNKS stored lock does not equal lock attempted to be unlocked");
                }
                lock.lock.unlockWrite(holder.stamp);
                lock.writeWaiting = false;
                return lock;
            });
        }
    }

    protected static void beginChunkPacketSend(
            String worldName, IntPair pair, StampLockHolder stampedLock
    ) {
        ConcurrentHashMap<IntPair, ChunkSendLock> chunks = getWorldSendingChunksMap(worldName);
        chunks.compute(pair, (k, lock) -> {
            if (lock == null) lock = new ChunkSendLock();
            if (lock.writeWaiting || lock.lock.getReadLockCount() >= 1
                    || lock.lock.isWriteLocked()) {
                return lock;
            }
            stampedLock.stamp = lock.lock.readLock();
            stampedLock.chunkLock = lock;
            return lock;
        });
    }

    protected static void endChunkPacketSend(
            String worldName, IntPair pair, StampLockHolder lockHolder
    ) {
        ConcurrentHashMap<IntPair, ChunkSendLock> chunks = getWorldSendingChunksMap(worldName);
        chunks.computeIfPresent(pair, (k, lock) -> {
            if (lock.lock != lockHolder.chunkLock.lock) {
                throw new IllegalStateException(
                        "SENDING_CHUNKS stored lock does not equal lock attempted to be unlocked");
            }
            lock.lock.unlockRead(lockHolder.stamp);
            return null;
        });
    }

    public static final class StampLockHolder {
        public long stamp;
        public ChunkSendLock chunkLock = null;
    }

    public static final class ChunkSendLock {
        public final StampedLock lock = new StampedLock();
        public boolean writeWaiting = false;
    }

}
