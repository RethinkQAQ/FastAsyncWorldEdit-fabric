package com.fastasyncworldedit.fabric.adapter;

import com.fastasyncworldedit.core.Fawe;
import com.fastasyncworldedit.core.FaweCache;
import com.fastasyncworldedit.core.math.BitArrayUnstretched;
import com.fastasyncworldedit.core.math.IntPair;
import com.fastasyncworldedit.core.util.MathMan;
import com.fastasyncworldedit.core.util.TaskManager;
import com.sk89q.worldedit.fabric.mixin.accessor.LevelChunkSectionAccessor;
import com.sk89q.worldedit.fabric.mixin.accessor.PalettedContainerAccessor;
import com.sk89q.worldedit.fabric.mixin.accessor.PalettedContainerDataAccessor;
import com.sk89q.worldedit.fabric.mixin.accessor.PersistentEntitySectionManagerAccessor;
import com.sk89q.worldedit.fabric.mixin.accessor.ServerLevelAccessor;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import com.sk89q.worldedit.world.biome.BiomeType;
import com.sk89q.worldedit.world.biome.BiomeTypes;
import com.sk89q.worldedit.world.block.BlockState;
import com.sk89q.worldedit.world.block.BlockTypesCache;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMap;
import net.minecraft.core.Registry;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.BitStorage;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.util.ZeroBitStorage;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.GlobalPalette;
import net.minecraft.world.level.chunk.HashMapPalette;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.LinearPalette;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.SingleValuePalette;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.apache.logging.log4j.Logger;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntFunction;

import static net.minecraft.core.registries.Registries.BIOME;

public class FabricPlatformAdapter extends FabricNMSAdapter {

    private static final Logger LOGGER = LogManagerCompat.getLogger();

    public static CompletableFuture<LevelChunk> ensureLoaded(
            ServerLevel serverLevel, int chunkX, int chunkZ
    ) {
        LevelChunk chunk = serverLevel.getChunkSource().getChunkNow(chunkX, chunkZ);
        if (chunk != null) {
            return CompletableFuture.completedFuture(chunk);
        }
        return serverLevel.getChunkSource()
                .getChunkFuture(chunkX, chunkZ, ChunkStatus.FULL, true)
                .thenApply(result -> {
                    ChunkAccess access = result.orElse(null);
                    if (access instanceof LevelChunk levelChunk) {
                        return levelChunk;
                    }
                    throw new RuntimeException("Failed to load chunk at " + chunkX + "," + chunkZ);
                });
    }

    public static void sendChunk(IntPair pair, ServerLevel serverLevel, int chunkX, int chunkZ) {
        serverLevel.getServer().execute(() -> {
            try {
                LevelChunk levelChunk = serverLevel.getChunkSource().getChunkNow(chunkX, chunkZ);
                if (levelChunk == null) {
                    return;
                }
                ClientboundLevelChunkWithLightPacket packet = new ClientboundLevelChunkWithLightPacket(
                        levelChunk,
                        serverLevel.getChunkSource().getLightEngine(),
                        null,
                        null
                );
                serverLevel.getChunkSource().chunkMap
                        .getPlayers(new ChunkPos(chunkX, chunkZ), false)
                        .forEach(p -> p.connection.send(packet));
            } catch (Exception e) {
                LOGGER.error("Error sending chunk {},{}", chunkX, chunkZ, e);
            }
        });
    }

    @SuppressWarnings("unchecked")
    public static List<Entity> getEntities(LevelChunk chunk) {
        ServerLevel level = (ServerLevel) chunk.getLevel();
        PersistentEntitySectionManager<Entity> entityManager =
                ((ServerLevelAccessor) level).fawe$getEntityManager();
        EntitySectionStorage<Entity> sectionStorage =
                ((PersistentEntitySectionManagerAccessor<Entity>) entityManager)
                        .fawe$getSectionStorage();
        List<Entity> result = new ArrayList<>();
        sectionStorage.getExistingSectionsInChunk(chunk.getPos().toLong())
                .forEach(section -> section.getEntities().forEach(result::add));
        return result;
    }

    private static final ThreadLocal<DelegateSemaphore> SEMAPHORE_THREAD_LOCAL =
            ThreadLocal.withInitial(() -> new DelegateSemaphore(1, null));

    public static DelegateSemaphore applyLock(LevelChunkSection section) {
        return SEMAPHORE_THREAD_LOCAL.get();
    }

    public static void clearCounts(LevelChunkSection section) {
        LevelChunkSectionAccessor accessor = (LevelChunkSectionAccessor) (Object) section;
        accessor.fawe$setTickingFluidCount((short) 0);
        accessor.fawe$setTickingBlockCount((short) 0);
    }

    public static void setBiomesToChunkSection(LevelChunkSection section, PalettedContainer<Holder<Biome>> biomes) {
        ((LevelChunkSectionAccessor) (Object) section).fawe$setBiomes(biomes);
    }

    public static BiomeType adapt(Holder<Biome> biome, ServerLevel level) {
        Registry<Biome> biomeRegistry = level.registryAccess().registryOrThrow(BIOME);
        int id = biomeRegistry.getId(biome.value());
        if (id < 0) return BiomeTypes.OCEAN;
        return BiomeTypes.getLegacy(id);
    }

    public static PalettedContainer<Holder<Biome>> getBiomePalettedContainer(
            BiomeType[] biomes,
            IdMap<Holder<Biome>> biomeRegistry
    ) {
        if (biomes == null) return null;

        FabricFaweAdapter adapter = FabricFaweAdapter.getInstance();
        Map<BiomeType, Holder<Biome>> palette = new HashMap<>();
        for (BiomeType biomeType : new LinkedList<>(Arrays.asList(biomes))) {
            Holder<Biome> biome = biomeType == null
                    ? biomeRegistry.byId(adapter.getInternalBiomeId(BiomeTypes.PLAINS))
                    : biomeRegistry.byId(adapter.getInternalBiomeId(biomeType));
            palette.put(biomeType, biome);
        }

        int biomeCount = palette.size();
        int bitsPerEntry = MathMan.log2nlz(biomeCount - 1);
        if (bitsPerEntry > 3) {
            bitsPerEntry = MathMan.log2nlz(biomeRegistry.size() - 1);
        }

        PalettedContainer<Holder<Biome>> biomePalettedContainer = new PalettedContainer<>(
                biomeRegistry,
                biomeRegistry.byIdOrThrow(adapter.getInternalBiomeId(BiomeTypes.PLAINS)),
                PalettedContainer.Strategy.SECTION_BIOMES
        );

        List<Holder<Biome>> paletteValues = new ArrayList<>(palette.values());
        IdMap<Holder<Biome>> idList =
                ((PalettedContainerAccessor<Holder<Biome>>) (Object) biomePalettedContainer).fawe$getRegistry();
        final Palette<Holder<Biome>> biomePalette;
        if (bitsPerEntry == 0) {
            biomePalette = SingleValuePalette.create(
                    bitsPerEntry,
                    idList,
                    biomePalettedContainer,
                    paletteValues
            );
        } else if (bitsPerEntry <= 3) {
            biomePalette = LinearPalette.create(
                    bitsPerEntry, idList,
                    biomePalettedContainer, paletteValues
            );
        } else if (bitsPerEntry < 9) {
            biomePalette = HashMapPalette.create(
                    bitsPerEntry, idList,
                    biomePalettedContainer, paletteValues
            );
        } else {
            biomePalette = GlobalPalette.create(
                    bitsPerEntry, idList,
                    biomePalettedContainer, null
            );
        }

        int bitsPerEntryNonZero = Math.max(bitsPerEntry, 1);
        int arrayLength = MathMan.longArrayLength(bitsPerEntryNonZero, 64);
        BitStorage bitStorage = bitsPerEntry == 0
                ? new ZeroBitStorage(64)
                : new SimpleBitStorage(bitsPerEntry, 64, new long[arrayLength]);

        PalettedContainer.Configuration<Holder<Biome>> configuration =
                PalettedContainer.Strategy.SECTION_BIOMES.getConfiguration(biomeRegistry, bitsPerEntry);

        PalettedContainer.Data<Holder<Biome>> data =
                PalettedContainerDataAccessor.fawe$create(configuration, bitStorage, biomePalette);
        ((PalettedContainerAccessor<Holder<Biome>>) (Object) biomePalettedContainer)
                .fawe$setData(data);

        int index = 0;
        for (int y = 0; y < 4; y++) {
            for (int z = 0; z < 4; z++) {
                for (int x = 0; x < 4; x++, index++) {
                    BiomeType biomeType = biomes[index];
                    if (biomeType == null) continue;
                    Holder<Biome> biome = biomeRegistry.byId(
                            adapter.getInternalBiomeId(biomeType)
                    );
                    if (biome == null) continue;
                    biomePalettedContainer.set(x, y, z, biome);
                }
            }
        }
        return biomePalettedContainer;
    }

    public static LevelChunkSection newChunkSection(
            final int layer,
            final char[] blocks,
            FabricFaweAdapter adapter,
            Registry<Biome> biomeRegistry,
            @Nullable PalettedContainer<Holder<Biome>> biomes
    ) {
        return newChunkSection(layer, null, blocks, adapter, biomeRegistry, biomes);
    }


    @SuppressWarnings("unchecked")
    public static LevelChunkSection newChunkSection(
            final int layer,
            final IntFunction<char[]> get,
            char[] set,
            FabricFaweAdapter adapter,
            Registry<Biome> biomeRegistry,
            @Nullable PalettedContainer<Holder<Biome>> biomes
    ) {
        if (set == null) {
            return newEmptyChunkSection(biomeRegistry, biomes);
        }

        final int[] blockToPalette = FaweCache.INSTANCE.BLOCK_TO_PALETTE.get();
        final int[] paletteToBlock = FaweCache.INSTANCE.PALETTE_TO_BLOCK.get();
        final long[] blockStates = FaweCache.INSTANCE.BLOCK_STATES.get();
        final int[] blocksCopy = FaweCache.INSTANCE.SECTION_BLOCKS.get();

        try {
            int num_palette = get == null
                    ? createPalette(blockToPalette, paletteToBlock, blocksCopy,
                    set, adapter, false)
                    : createPalette(layer, blockToPalette, paletteToBlock, blocksCopy,
                            get, set, adapter, false);

            int bitsPerEntry = MathMan.log2nlz(num_palette - 1);
            if (bitsPerEntry > 0 && bitsPerEntry < 5) {
                bitsPerEntry = 4;
            } else if (bitsPerEntry > 8) {
                bitsPerEntry = MathMan.log2nlz(
                        Block.BLOCK_STATE_REGISTRY.size() - 1
                );
            }

            int bitsPerEntryNonZero = Math.max(bitsPerEntry, 1);
            final int blockBitArrayEnd = MathMan.longArrayLength(bitsPerEntryNonZero, 4096);

            if (num_palette == 1) {
                Arrays.fill(blockStates, 0, blockBitArrayEnd, 0L);
            } else {
                new BitArrayUnstretched(bitsPerEntryNonZero, 4096, blockStates)
                        .fromRaw(blocksCopy);
            }

            final long[] bits = Arrays.copyOfRange(blockStates, 0, blockBitArrayEnd);
            final BitStorage nmsBits = bitsPerEntry == 0
                    ? new ZeroBitStorage(4096)
                    : new SimpleBitStorage(bitsPerEntry, 4096, bits);

            // palette 列表
            List<net.minecraft.world.level.block.state.BlockState> paletteList;
            if (bitsPerEntry < 9) {
                paletteList = new ArrayList<>();
                for (int i = 0; i < num_palette; i++) {
                    int ordinal = paletteToBlock[i];
                    blockToPalette[ordinal] = Integer.MAX_VALUE;
                    BlockState state = BlockTypesCache.states[ordinal];
                    paletteList.add(com.sk89q.worldedit.fabric.FabricAdapter.adapt(state));
                }
            } else {
                paletteList = List.of();
            }

            PalettedContainer<net.minecraft.world.level.block.state.BlockState>
                    blockStatePalettedContainer = new PalettedContainer<>(
                    Block.BLOCK_STATE_REGISTRY,
                    Blocks.AIR.defaultBlockState(),
                    PalettedContainer.Strategy.SECTION_STATES
            );

            IdMap<net.minecraft.world.level.block.state.BlockState> idList =
                    ((PalettedContainerAccessor<net.minecraft.world.level.block.state.BlockState>) (Object) blockStatePalettedContainer).fawe$getRegistry();
            final Palette<net.minecraft.world.level.block.state.BlockState> nativePalette;
            if (bitsPerEntry == 0) {
                nativePalette = SingleValuePalette.create(
                        bitsPerEntry,
                        idList,
                        blockStatePalettedContainer,
                        new ArrayList<>(paletteList)
                );
            } else if (bitsPerEntry < 5) {
                nativePalette = LinearPalette.create(
                        bitsPerEntry,
                        idList,
                        blockStatePalettedContainer,
                        new ArrayList<>(paletteList)
                );
            } else if (bitsPerEntry < 9) {
                nativePalette = HashMapPalette.create(
                        bitsPerEntry,
                        idList,
                        blockStatePalettedContainer,
                        new ArrayList<>(paletteList)
                );
            } else {
                nativePalette = GlobalPalette.create(
                        bitsPerEntry,
                        idList,
                        blockStatePalettedContainer,
                        null
                );
            }

            PalettedContainer.Configuration<net.minecraft.world.level.block.state.BlockState> configuration =
                    PalettedContainer.Strategy.SECTION_STATES.getConfiguration(Block.BLOCK_STATE_REGISTRY, bitsPerEntry);

            PalettedContainer.Data<net.minecraft.world.level.block.state.BlockState> blockData =
                    PalettedContainerDataAccessor.fawe$create(
                            configuration, nmsBits, nativePalette
                    );
            ((PalettedContainerAccessor<net.minecraft.world.level.block.state.BlockState>)
                    (Object) blockStatePalettedContainer).fawe$setData(blockData);

            // 生物群系默认值
            if (biomes == null) {
                IdMap<Holder<Biome>> biomeHolderIdMap = biomeRegistry.asHolderIdMap();
                biomes = new PalettedContainer<>(
                        biomeHolderIdMap,
                        biomeHolderIdMap.byIdOrThrow(
                                FabricFaweAdapter.getInstance()
                                        .getInternalBiomeId(BiomeTypes.PLAINS)
                        ),
                        PalettedContainer.Strategy.SECTION_BIOMES
                );
            }

            return new LevelChunkSection(blockStatePalettedContainer, biomes);

        } finally {
            Arrays.fill(blockToPalette, Integer.MAX_VALUE);
            Arrays.fill(paletteToBlock, Integer.MAX_VALUE);
            Arrays.fill(blockStates, 0);
            Arrays.fill(blocksCopy, 0);
        }
    }

    private static LevelChunkSection newEmptyChunkSection(
            Registry<Biome> biomeRegistry,
            @Nullable PalettedContainer<Holder<Biome>> biomes
    ) {
        PalettedContainer<net.minecraft.world.level.block.state.BlockState> block =
                new PalettedContainer<>(
                        Block.BLOCK_STATE_REGISTRY,
                        Blocks.AIR.defaultBlockState(),
                        PalettedContainer.Strategy.SECTION_STATES
                );
        if (biomes == null) {
            return new LevelChunkSection(biomeRegistry);
        }
        return new LevelChunkSection(block, biomes);
    }
}
