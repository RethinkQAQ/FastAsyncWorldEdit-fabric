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

package com.sk89q.worldedit.fabric.mixin;

import com.sk89q.worldedit.fabric.FaweThreadedLevelLightEngine;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

@Mixin(ThreadedLevelLightEngine.class)
public abstract class ThreadedLevelLightEngineFaweMixin implements FaweThreadedLevelLightEngine {

    private static final TicketType<ChunkPos> FAWE_RELIGHT_TICKET = TicketType.create("fawe_relight",
            Comparator.comparingLong(ChunkPos::toLong));
    private static final int RELIGHT_TICKET_LEVEL = 1;

    @Shadow
    @Final
    public ChunkMap chunkMap;

    @Shadow
    public abstract CompletableFuture<ChunkAccess> lightChunk(final ChunkAccess chunk, final boolean isLighted);

    @Shadow
    public abstract CompletableFuture<ChunkAccess> initializeLight(final ChunkAccess chunk, final boolean lightEnabled);

    @Override
    public void fawe$relightChunks(
            final Collection<ChunkPos> chunks,
            final Consumer<ChunkPos> chunkCallback,
            final IntConsumer onComplete
    ) {
        ServerLevel level = chunkMap.level;

        for (ChunkPos pos : chunks) {
            level.getChunkSource().addRegionTicket(FAWE_RELIGHT_TICKET, pos, RELIGHT_TICKET_LEVEL, pos);
        }

        List<CompletableFuture<?>> lightFutures = new ArrayList<>();

        for (ChunkPos pos : chunks) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk == null) continue;

            chunk.initializeLightSources();

            CompletableFuture<?> future = initializeLight(chunk, false)
                    .thenCompose(c -> lightChunk(c, false))
                    .thenRun(() -> {
                        if (chunkCallback != null) chunkCallback.accept(pos);
                    });
            lightFutures.add(future);
        }

        CompletableFuture.allOf(lightFutures.toArray(new CompletableFuture[0]))
                .thenRun(() -> {
                    for (final ChunkPos pos : chunks) {
                        level.getChunkSource().removeRegionTicket(
                                FAWE_RELIGHT_TICKET,
                                pos,
                                RELIGHT_TICKET_LEVEL,
                                pos
                        );
                    }
                    if (onComplete != null) onComplete.accept(chunks.size());
                });
    }

}
