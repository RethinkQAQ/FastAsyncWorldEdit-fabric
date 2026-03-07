package com.fastasyncworldedit.fabric;

import com.fastasyncworldedit.core.math.IntPair;
import com.sk89q.worldedit.fabric.FabricWorld;
import net.minecraft.world.level.Level;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

public class FabricWorldFawe extends FabricWorld {
    private static final Map<Level, FabricWorldFawe> CACHE = Collections.synchronizedMap(new WeakHashMap<>());

    public FabricWorldFawe(Level level) {
        super(level);
    }


}
