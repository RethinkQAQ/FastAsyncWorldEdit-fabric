package com.fastasyncworldedit.fabric;

import com.fastasyncworldedit.core.configuration.Settings;
import com.fastasyncworldedit.core.extent.processor.lighting.NMSRelighter;
import com.fastasyncworldedit.core.extent.processor.lighting.RelightMode;
import com.fastasyncworldedit.core.extent.processor.lighting.Relighter;
import com.fastasyncworldedit.core.extent.processor.lighting.RelighterFactory;
import com.fastasyncworldedit.core.queue.IQueueExtent;
import com.sk89q.worldedit.fabric.FabricWorld;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import com.sk89q.worldedit.world.World;
import net.minecraft.server.level.ServerLevel;
import org.apache.logging.log4j.Logger;

import javax.annotation.Nonnull;

public class FabricRelighterFactory implements RelighterFactory {

    private static final Logger LOGGER = LogManagerCompat.getLogger();

    @Override
    public @Nonnull Relighter createRelighter(RelightMode relightMode, World world, IQueueExtent<?> queue) {
        RelightMode mode = relightMode != null ? relightMode : RelightMode.valueOf(Settings.settings().LIGHTING.MODE);
        if (mode == RelightMode.NONE) {
            return new NMSRelighter(queue, mode);
        }
        // 解包 WorldWrapper
        World unwrapped = world;
        while (unwrapped instanceof com.fastasyncworldedit.core.wrappers.WorldWrapper wrapper) {
            unwrapped = wrapper.getParent();
        }
        if (unwrapped instanceof FabricWorld fabricWorld) {
            ServerLevel serverLevel = (ServerLevel) fabricWorld.getWorld();
            return new FabricStarlightRelighter(serverLevel, queue);
        }
        // 降级到 NMSRelighter
        LOGGER.warn("Could not get ServerLevel from world {}, falling back to NMSRelighter", world.getName());
        return new NMSRelighter(queue, mode);
    }

}
