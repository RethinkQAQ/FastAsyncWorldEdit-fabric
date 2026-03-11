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
