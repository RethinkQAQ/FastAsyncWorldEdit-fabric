package com.fastasyncworldedit.fabric.adapter;

import com.fastasyncworldedit.core.FAWEPlatformAdapterImpl;
import com.fastasyncworldedit.core.queue.IChunkGet;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.sk89q.worldedit.fabric.FabricAdapter;
import com.sk89q.worldedit.fabric.FabricWorldEdit;
import com.sk89q.worldedit.internal.block.BlockStateIdAccess;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import com.sk89q.worldedit.registry.state.BooleanProperty;
import com.sk89q.worldedit.registry.state.DirectionalProperty;
import com.sk89q.worldedit.registry.state.EnumProperty;
import com.sk89q.worldedit.registry.state.IntegerProperty;
import com.sk89q.worldedit.registry.state.Property;
import com.sk89q.worldedit.world.block.BlockState;
import com.sk89q.worldedit.world.block.BlockTypesCache;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import org.apache.logging.log4j.Logger;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

public class FabricFaweAdapter implements FAWEPlatformAdapterImpl {

    private static final Logger LOGGER = LogManagerCompat.getLogger();
    private static FabricFaweAdapter INSTANCE;

    protected int[] ibdToOrdinal = null;
    protected int[] ordinalToIbdID = null;
    protected boolean initialised = false;
    protected Map<String, List<Property<?>>> allBlockProperties = null;

    private FabricFaweAdapter() {
    }

    public static FabricFaweAdapter getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new FabricFaweAdapter();
        }
        return INSTANCE;
    }

    public void ensureInit() {
        if (!this.initialised) {
            init();
        }
    }

    private synchronized boolean init() {
        if (initialised) {
            return false;
        }

        ibdToOrdinal = new int[BlockTypesCache.states.length];
        ordinalToIbdID = new int[ibdToOrdinal.length];

        for (int i = 0; i < ibdToOrdinal.length; i++) {
            BlockState blockState = BlockTypesCache.states[i];
            int id = Block.BLOCK_STATE_REGISTRY.getId(FabricAdapter.adapt(blockState));
            char ordinal = blockState.getOrdinalChar();
            ibdToOrdinal[id] = ordinal;
            ordinalToIbdID[ordinal] = id;
        }

        Map<String, List<Property<?>>> properties = new HashMap<>();
        try {
            for (Field field : net.minecraft.world.level.block.state.properties.BlockStateProperties.class.getDeclaredFields()) {
                Object obj;
                try {
                    obj = field.get(null);
                } catch (Exception e) {
                    continue;
                }
                if (!(obj instanceof net.minecraft.world.level.block.state.properties.Property<?> state)) {
                    continue;
                }
                Property<?> property;
                if (state instanceof net.minecraft.world.level.block.state.properties.BooleanProperty bp) {
                    property = new BooleanProperty(
                            bp.getName(),
                            ImmutableList.copyOf(bp.getPossibleValues())
                    );
                } else if (state instanceof DirectionProperty dp) {
                    property = new DirectionalProperty(
                            dp.getName(),
                            dp.getPossibleValues().stream()
                                    .map(e -> com.sk89q.worldedit.util.Direction
                                            .valueOf(((StringRepresentable) e)
                                                    .getSerializedName().toUpperCase()))
                                    .collect(Collectors.toList())
                    );
                } else if (state instanceof net.minecraft.world.level.block.state.properties.EnumProperty<?> ep) {
                    property = new EnumProperty(
                            ep.getName(),
                            ep.getPossibleValues().stream()
                                    .map(e -> ((StringRepresentable) e).getSerializedName())
                                    .collect(Collectors.toList())
                    );
                } else if (state instanceof net.minecraft.world.level.block.state.properties.IntegerProperty ip) {
                    property = new IntegerProperty(
                            ip.getName(),
                            ImmutableList.copyOf(ip.getPossibleValues())
                    );
                } else {
                    throw new IllegalArgumentException(
                            "FAWE Fabric needs update for property: "
                                    + state.getClass().getSimpleName()
                    );
                }
                properties.compute(
                        property.getName().toLowerCase(Locale.ROOT), (k, v) -> {
                            if (v == null) {
                                v = new ArrayList<>(Collections.singletonList(property));
                            } else {
                                v.add(property);
                            }
                            return v;
                        }
                );
            }
            net.minecraft.world.level.block.state.BlockState nmsStoneState =
                    net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
            LOGGER.info("NMS stone BLOCK_STATE_REGISTRY.getId={}", Block.BLOCK_STATE_REGISTRY.getId(nmsStoneState));
            LOGGER.info("NMS stone Block.getId={}", Block.getId(nmsStoneState));
            LOGGER.info("NMS stone stateById(1)={}",
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(
                            Block.BLOCK_STATE_REGISTRY.byId(1).getBlock()));

            BlockState weStone = com.sk89q.worldedit.world.block.BlockTypes.STONE.getDefaultState();
            net.minecraft.world.level.block.state.BlockState adapted = FabricAdapter.adapt(weStone);
            LOGGER.info("WE stone adapted={}",
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(adapted.getBlock()));
            LOGGER.info("WE stone adapted REGISTRY.getId={}", Block.BLOCK_STATE_REGISTRY.getId(adapted));

        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            allBlockProperties = ImmutableMap.copyOf(properties);
        }

        initialised = true;
        return true;
    }

    public void mapFromGlobalPalette(char[] data) {
        assert data.length == 4096;
        ensureInit();
        for (int i = 0; i < 4096; i++) {
            data[i] = (char) this.ibdToOrdinal[data[i]];
        }
    }

    public void mapWithPalette(char[] data, char[] paletteToOrdinal) {
        for (int i = 0; i < 4096; i++) {
            char paletteVal = data[i];
            data[i] = paletteToOrdinal[paletteVal];
        }
    }

    public char adaptToChar(net.minecraft.world.level.block.state.BlockState blockState) {
        int id = Block.BLOCK_STATE_REGISTRY.getId(blockState);
        if (initialised) {
            return (char) ibdToOrdinal[id];
        }
        synchronized (this) {
            if (!initialised) {
                init();
            }
            try {
                return (char) ibdToOrdinal[id];
            } catch (ArrayIndexOutOfBoundsException e) {
                LOGGER.error(
                        "Failed to adapt blockstate {} id={}, defaulting to air",
                        blockState, id, e
                );
                return BlockTypesCache.ReservedIDs.AIR;
            }
        }
    }

    public int[] getIbdToOrdinal() {
        if (!initialised) {
            synchronized (this) {
                if (!initialised) {
                    init();
                }
            }
        }
        return ibdToOrdinal;
    }

    public int[] getOrdinalToIbdID() {
        if (!initialised) {
            synchronized (this) {
                if (!initialised) {
                    init();
                }
            }
        }
        return ordinalToIbdID;
    }

    public Map<String, List<Property<?>>> getAllProperties() {
        if (!initialised) {
            synchronized (this) {
                if (!initialised) {
                    init();
                }
            }
        }
        return allBlockProperties;
    }

    @Override
    public void sendChunk(final IChunkGet chunk, final int mask, final boolean lighting) {
        if (!(chunk instanceof AbstractFabricGetBlocks)) {
            throw new IllegalArgumentException(
                    "IChunkGet chunk is not of type AbstractFabricGetBlocks"
            );
        }
        ((AbstractFabricGetBlocks<?, ?>) chunk).send();
    }

    public int getInternalBiomeId(com.sk89q.worldedit.world.biome.BiomeType biomeType) {
        net.minecraft.core.Registry<net.minecraft.world.level.biome.Biome> registry =
                FabricWorldEdit.registryAccess().registryOrThrow(Registries.BIOME);
        net.minecraft.resources.ResourceLocation id = net.minecraft.resources.ResourceLocation.tryParse(biomeType.id());
        net.minecraft.world.level.biome.Biome biome = registry.get(id);
        return registry.getId(biome);
    }

}
