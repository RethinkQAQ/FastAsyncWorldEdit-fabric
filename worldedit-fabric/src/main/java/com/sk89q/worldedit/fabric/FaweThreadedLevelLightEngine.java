package com.sk89q.worldedit.fabric;

import net.minecraft.world.level.ChunkPos;

import java.util.Collection;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

public interface FaweThreadedLevelLightEngine {
    void fawe$relightChunks(
            Collection<ChunkPos> chunks,
            Consumer<ChunkPos> chunkCallback,
            IntConsumer onComplete
    );
}
