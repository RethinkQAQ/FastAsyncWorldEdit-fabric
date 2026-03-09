package com.fastasyncworldedit.fabric.adapter;

import com.fastasyncworldedit.core.FaweCache;
import com.fastasyncworldedit.core.configuration.Settings;
import com.fastasyncworldedit.core.extent.processor.heightmap.HeightMapType;
import com.fastasyncworldedit.core.internal.exception.FaweException;
import com.fastasyncworldedit.core.math.BitArrayUnstretched;
import com.fastasyncworldedit.core.math.IntPair;
import com.fastasyncworldedit.core.nbt.FaweCompoundTag;
import com.fastasyncworldedit.core.queue.IChunkSet;
import com.fastasyncworldedit.core.util.MathMan;
import com.fastasyncworldedit.core.util.NbtUtils;
import com.fastasyncworldedit.core.util.collection.AdaptedMap;
import com.sk89q.worldedit.fabric.internal.FabricEntity;
import com.sk89q.worldedit.fabric.internal.NBTConverter;
import com.sk89q.worldedit.fabric.mixin.accessor.PalettedContainerAccessor;
import com.sk89q.worldedit.fabric.mixin.accessor.PalettedContainerDataAccessor;
import com.sk89q.worldedit.internal.Constants;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.util.SideEffect;
import com.sk89q.worldedit.util.formatting.text.TextComponent;
import com.sk89q.worldedit.world.biome.BiomeType;
import com.sk89q.worldedit.world.biome.BiomeTypes;
import com.sk89q.worldedit.world.block.BlockTypesCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMap;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.util.BitStorage;
import net.minecraft.util.ZeroBitStorage;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.HashMapPalette;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.LinearPalette;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.apache.logging.log4j.Logger;
import org.enginehub.linbus.tree.LinCompoundTag;
import org.enginehub.linbus.tree.LinDoubleTag;
import org.enginehub.linbus.tree.LinFloatTag;
import org.enginehub.linbus.tree.LinListTag;
import org.enginehub.linbus.tree.LinStringTag;
import org.enginehub.linbus.tree.LinTagType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Function;

import static net.minecraft.core.registries.Registries.BIOME;

public class FabricGetBlocks extends AbstractFabricGetBlocks<ServerLevel, LevelChunk> {

    private static final Logger LOGGER = LogManagerCompat.getLogger();

    private static final Function<BlockPos, BlockVector3> posNms2We = v -> BlockVector3.at(v.getX(), v.getY(), v.getZ());

    private final FabricFaweAdapter adapter = FabricFaweAdapter.getInstance();

    private final Function<BlockEntity, FaweCompoundTag> NMS_TO_TILE = blockEntity -> FaweCompoundTag.of(() ->
            NBTConverter.fromNative(
                    blockEntity.saveWithFullMetadata(serverLevel.registryAccess())
            )
    );

    private final ReadWriteLock sectionLock = new ReentrantReadWriteLock();
    private final Registry<Biome> biomeRegistry;
    private final IdMap<Holder<Biome>> biomeHolderIdMap;
    private final Object sendLock = new Object();

    private LevelChunk levelChunk;
    private LevelChunkSection[] sections;
    private DataLayer[] blockLight;
    private DataLayer[] skyLight;
    private boolean lightUpdate = false;

    public FabricGetBlocks(ServerLevel serverLevel, int chunkX, int chunkZ) {
        super(serverLevel, chunkX, chunkZ, serverLevel.getMinBuildHeight(), serverLevel.getMaxBuildHeight() - 1);
        this.skyLight = new DataLayer[getSectionCount()];
        this.blockLight = new DataLayer[getSectionCount()];
        this.biomeRegistry = serverLevel.registryAccess().registryOrThrow(BIOME);
        this.biomeHolderIdMap = biomeRegistry.asHolderIdMap();
    }

    @Override
    protected void send() {
        synchronized (sendLock) {
            FabricPlatformAdapter.sendChunk(
                    new IntPair(chunkX, chunkZ), serverLevel, chunkX, chunkZ
            );
        }
    }

    @Override
    protected CompletableFuture<LevelChunk> ensureLoaded(final ServerLevel nmsWorld) {
        return FabricPlatformAdapter.ensureLoaded(nmsWorld, chunkX, chunkZ);
    }

    @Override
    protected <T extends Future<T>> T internalCall(
            final IChunkSet set,
            final Runnable finalizer,
            final int copyKey,
            final LevelChunk nmsChunk,
            final ServerLevel nmsWorld
    ) throws Exception {
        FabricGetBlocks_COPY copy = createCopy ? new FabricGetBlocks_COPY(nmsChunk) : null;
        if (createCopy) {
            if (copies.containsKey(copyKey)) {
                throw new IllegalStateException("Copy key already used.");
            }
            copies.put(copyKey, copy);
        }

        // 移除现有 TileEntities
        Map<BlockPos, BlockEntity> chunkTiles = new HashMap<>(nmsChunk.getBlockEntities());
        if (!chunkTiles.isEmpty()) {
            for (Map.Entry<BlockPos, BlockEntity> entry : chunkTiles.entrySet()) {
                final BlockPos pos = entry.getKey();
                final int lx = pos.getX() & 15;
                final int ly = pos.getY();
                final int lz = pos.getZ() & 15;
                final int layer = ly >> 4;
                if (!set.hasSection(layer)) {
                    continue;
                }

                int ordinal = set.getBlock(lx, ly, lz).getOrdinal();
                if (ordinal != BlockTypesCache.ReservedIDs.__RESERVED__) {
                    BlockEntity tile = entry.getValue();
                    nmsChunk.removeBlockEntity(tile.getBlockPos());
                    if (createCopy) {
                        copy.storeTile(tile);
                    }
                }
            }
        }

        final BiomeType[][] biomes = set.getBiomes();
        int bitMask = 0;

        synchronized (nmsChunk) {
            LevelChunkSection[] levelChunkSections = nmsChunk.getSections();

            for (int layerNo = getMinSectionPosition(); layerNo <= getMaxSectionPosition(); layerNo++) {
                int getSectionIndex = layerNo - getMinSectionPosition();
                int setSectionIndex = layerNo - set.getMinSectionPosition();

                /*if (set.hasSection(layerNo)) {
                    char[] arr = set.load(layerNo);
                    if (arr != null) {
                        for (int idx = 0; idx < arr.length; idx++) {
                            if (arr[idx] != BlockTypesCache.ReservedIDs.__RESERVED__) {
                                LOGGER.info("  first non-reserved: idx={} ordinal={} state={}",
                                        idx, (int)arr[idx],
                                        arr[idx] < BlockTypesCache.states.length ? BlockTypesCache.states[arr[idx]] : "oor");
                                break;
                            }
                        }
                    }
                }*/

                if (!set.hasSection(layerNo)) {
                    // 没有方块变化，但可能有生物群系
                    if (biomes == null) {
                        continue;
                    }
                    if (layerNo < set.getMinSectionPosition() || layerNo > set.getMaxSectionPosition()) {
                        continue;
                    }
                    if (biomes[setSectionIndex] != null) {
                        synchronized (super.sectionLocks[getSectionIndex]) {
                            LevelChunkSection existingSection = levelChunkSections[getSectionIndex];
                            if (createCopy && existingSection != null) {
                                copy.storeBiomes(getSectionIndex, existingSection.getBiomes());
                            }

                            if (existingSection == null) {
                                PalettedContainer<Holder<Biome>> biomeData =
                                        FabricPlatformAdapter.getBiomePalettedContainer(
                                                biomes[setSectionIndex], biomeHolderIdMap
                                        );
                                LevelChunkSection newSection = FabricPlatformAdapter.newChunkSection(
                                        layerNo, new char[4096], adapter, biomeRegistry, biomeData
                                );
                                if (FabricPlatformAdapter.setSectionAtomic(
                                        nmsWorld.dimension().location().toString(),
                                        chunkPos, levelChunkSections, null, newSection, getSectionIndex
                                )) {
                                    updateGet(nmsChunk, levelChunkSections, newSection, new char[4096], getSectionIndex);
                                    continue;
                                } else {
                                    existingSection = levelChunkSections[getSectionIndex];
                                    if (existingSection == null) {
                                        LOGGER.error(
                                                "Skipping invalid null section {},{} layer {}",
                                                chunkX, chunkZ, getSectionIndex
                                        );
                                        continue;
                                    }
                                }
                            } else {
                                PalettedContainer<Holder<Biome>> paletteBiomes =
                                        setBiomesToPalettedContainer(
                                                biomes, setSectionIndex,
                                                existingSection.getBiomes()
                                        );
                                if (paletteBiomes != null) {
                                    FabricPlatformAdapter.setBiomesToChunkSection(existingSection, paletteBiomes);
                                }
                            }
                        }
                    }
                    continue;
                }

                bitMask |= 1 << getSectionIndex;

                char[] tmp = set.load(layerNo);
                char[] setArr = new char[tmp.length];
                System.arraycopy(tmp, 0, setArr, 0, tmp.length);

                synchronized (super.sectionLocks[getSectionIndex]) {
                    LevelChunkSection newSection;
                    LevelChunkSection existingSection = levelChunkSections[getSectionIndex];

                    if (existingSection != null) {
                        // 防止服务器在编辑期间 tick 该 section
                        FabricPlatformAdapter.clearCounts(existingSection);
                    }

                    if (createCopy) {
                        char[] tmpLoad = load(layerNo);
                        char[] copyArr = new char[4096];
                        System.arraycopy(tmpLoad, 0, copyArr, 0, 4096);
                        copy.storeSection(getSectionIndex, copyArr);
                        if (biomes != null && existingSection != null) {
                            copy.storeBiomes(getSectionIndex, existingSection.getBiomes());
                        }
                    }

                    if (existingSection == null) {
                        PalettedContainer<Holder<Biome>> biomeData = biomes == null
                                ? new PalettedContainer<>(
                                biomeHolderIdMap,
                                biomeHolderIdMap.byIdOrThrow(adapter.getInternalBiomeId(BiomeTypes.PLAINS)),
                                PalettedContainer.Strategy.SECTION_BIOMES
                        )
                                : FabricPlatformAdapter.getBiomePalettedContainer(
                                        biomes[setSectionIndex], biomeHolderIdMap);

                        newSection = FabricPlatformAdapter.newChunkSection(
                                layerNo, setArr, adapter, biomeRegistry, biomeData
                        );
                        if (FabricPlatformAdapter.setSectionAtomic(
                                nmsWorld.dimension().location().toString(),
                                chunkPos, levelChunkSections, null, newSection, getSectionIndex
                        )) {
                            updateGet(nmsChunk, levelChunkSections, newSection, setArr, getSectionIndex);
                            continue;
                        } else {
                            existingSection = levelChunkSections[getSectionIndex];
                            if (existingSection == null) {
                                LOGGER.error(
                                        "Skipping invalid null section {},{} layer {}",
                                        chunkX, chunkZ, getSectionIndex
                                );
                                continue;
                            }
                        }
                    }

                    FabricPlatformAdapter.clearCounts(existingSection);
                    DelegateSemaphore lock = FabricPlatformAdapter.applyLock(existingSection);

                    synchronized (lock) {
                        lock.acquire();
                        lock.release();
                        try {
                            sectionLock.writeLock().lock();
                            if (this.getChunk() != nmsChunk) {
                                this.levelChunk = nmsChunk;
                                this.sections = null;
                                this.reset();
                            } else if (existingSection != getSections(false)[getSectionIndex]) {
                                this.sections[getSectionIndex] = existingSection;
                                this.reset();
                            } else if (!Arrays.equals(update(getSectionIndex, new char[4096], true), load(layerNo))) {
                                this.reset(layerNo);
                            }
                        } finally {
                            sectionLock.writeLock().unlock();
                        }

                        PalettedContainer<Holder<Biome>> biomeData = setBiomesToPalettedContainer(
                                biomes, setSectionIndex, existingSection.getBiomes()
                        );
                        newSection = FabricPlatformAdapter.newChunkSection(
                                layerNo, this::load, setArr, adapter, biomeRegistry,
                                biomeData != null ? biomeData
                                        : (PalettedContainer<Holder<Biome>>) existingSection.getBiomes()
                        );
                        if (!FabricPlatformAdapter.setSectionAtomic(
                                nmsWorld.dimension().location().toString(),
                                chunkPos, levelChunkSections, existingSection, newSection, getSectionIndex
                        )) {
                            LOGGER.error("setSectionAtomic failed {},{} layer {}", chunkX, chunkZ, getSectionIndex);
                        } else {
                            updateGet(nmsChunk, levelChunkSections, newSection, setArr, getSectionIndex);
                        }
                    }
                }

            }

            // 高度图和光照
            for (Map.Entry<HeightMapType, int[]> entry : set.getHeightMaps().entrySet()) {
                setHeightmapToGet(entry.getKey(), entry.getValue());
            }
            LOGGER.info("chunk {},{} skyLight={} blockLight={}",
                    chunkX, chunkZ,
                    set.getSkyLight() == null ? "null" : "len=" + set.getSkyLight().length,
                    set.getLight() == null ? "null" : "len=" + set.getLight().length);
            setLightingToGet(set.getLight(), set.getMinSectionPosition(), set.getMaxSectionPosition());
            setSkyLightingToGet(set.getSkyLight(), set.getMinSectionPosition(), set.getMaxSectionPosition());

            // 同步任务列表
            List<Runnable> syncTasks = new ArrayList<>();

            final int bx = chunkX << 4;
            final int bz = chunkZ << 4;

            // 实体删除
            Set<UUID> entityRemoves = set.getEntityRemoves();
            if (entityRemoves != null && !entityRemoves.isEmpty()) {
                syncTasks.add(() -> {
                    Set<UUID> entitiesRemoved = new HashSet<>();
                    final List<Entity> entities = FabricPlatformAdapter.getEntities(nmsChunk);
                    for (Entity entity : entities) {
                        UUID uuid = entity.getUUID();
                        if (entityRemoves.contains(uuid)) {
                            if (createCopy) {
                                copy.storeEntity(entity);
                            }
                            removeEntity(entity);
                            entitiesRemoved.add(uuid);
                            entityRemoves.remove(uuid);
                        }
                    }
                    if (Settings.settings().EXPERIMENTAL.REMOVE_ENTITY_FROM_WORLD_ON_CHUNK_FAIL) {
                        for (UUID uuid : entityRemoves) {
                            Entity entity = nmsWorld.getEntities().get(uuid);
                            if (entity != null) {
                                removeEntity(entity);
                            }
                        }
                    }
                    set.getEntityRemoves().clear();
                    set.getEntityRemoves().addAll(entitiesRemoved);
                });
            }

            // 实体生成
            Collection<FaweCompoundTag> entities = set.entities();
            if (entities != null && !entities.isEmpty()) {
                syncTasks.add(() -> {
                    Iterator<FaweCompoundTag> iterator = entities.iterator();
                    while (iterator.hasNext()) {
                        final FaweCompoundTag nativeTag = iterator.next();
                        final LinCompoundTag linTag = nativeTag.linTag();
                        final LinStringTag idTag = linTag.findTag("Id", LinTagType.stringTag());
                        final LinListTag<LinDoubleTag> posTag = linTag.findListTag("Pos", LinTagType.doubleTag());
                        final LinListTag<LinFloatTag> rotTag = linTag.findListTag("Rotation", LinTagType.floatTag());
                        if (idTag == null || posTag == null || rotTag == null) {
                            LOGGER.error("Unknown entity tag: {}", nativeTag);
                            continue;
                        }
                        final double x = posTag.get(0).valueAsDouble();
                        final double y = posTag.get(1).valueAsDouble();
                        final double z = posTag.get(2).valueAsDouble();
                        final float yaw = rotTag.get(0).valueAsFloat();
                        final float pitch = rotTag.get(1).valueAsFloat();
                        final String id = idTag.value();

                        EntityType<?> type = EntityType.byString(id).orElse(null);
                        if (type != null) {
                            Entity entity = type.create(nmsWorld);
                            if (entity != null) {
                                final CompoundTag tag = NBTConverter.toNative(linTag);
                                for (final String name : Constants.NO_COPY_ENTITY_NBT_FIELDS) {
                                    tag.remove(name);
                                }
                                entity.load(tag);
                                entity.absMoveTo(x, y, z, yaw, pitch);
                                entity.setUUID(NbtUtils.uuid(nativeTag));
                                Runnable onError = () -> LOGGER.warn(
                                        "Error creating entity `{}` at {},{},{}", id, x, y, z);
                                if (!set.getSideEffectSet().shouldApply(SideEffect.ENTITY_EVENTS)) {
                                    if (!nmsWorld.addFreshEntity(entity)) {
                                        onError.run();
                                    }
                                    continue;
                                }
                                if (!nmsWorld.addFreshEntity(entity)) {
                                    onError.run();
                                    iterator.remove();
                                }
                            }
                        }
                    }
                });
            }

            // TileEntity 写入
            Map<BlockVector3, FaweCompoundTag> tiles = set.tiles();
            if (tiles != null && !tiles.isEmpty()) {
                syncTasks.add(() -> {
                    for (Map.Entry<BlockVector3, FaweCompoundTag> entry : tiles.entrySet()) {
                        final FaweCompoundTag nativeTag = entry.getValue();
                        final BlockVector3 blockHash = entry.getKey();
                        final int x = blockHash.x() + bx;
                        final int y = blockHash.y();
                        final int z = blockHash.z() + bz;
                        final BlockPos pos = new BlockPos(x, y, z);
                        synchronized (nmsWorld) {
                            BlockEntity tileEntity = nmsWorld.getBlockEntity(pos);
                            if (tileEntity == null || tileEntity.isRemoved()) {
                                nmsWorld.removeBlockEntity(pos);
                                tileEntity = nmsWorld.getBlockEntity(pos);
                            }
                            if (tileEntity != null) {
                                final CompoundTag tag = NBTConverter.toNative(nativeTag.linTag());
                                tag.put("x", IntTag.valueOf(x));
                                tag.put("y", IntTag.valueOf(y));
                                tag.put("z", IntTag.valueOf(z));
                                tileEntity.loadWithComponents(tag, nmsWorld.registryAccess());
                            }
                        }
                    }
                });
            }

            // 回调
            Runnable callback = null;
            if (bitMask != 0 || biomes != null || lightUpdate) {
                int finalMask = bitMask != 0 ? bitMask : lightUpdate ? set.getBitMask() : 0;
                callback = () -> {
                    nmsChunk.setLightCorrect(true);
                    nmsChunk.setUnsaved(true);
                    if (!set.getSideEffectSet().shouldApply(SideEffect.LIGHTING)
                            /*|| !Settings.settings().LIGHTING.DELAY_PACKET_SENDING*/
                            || finalMask == 0 && biomes != null) {
                        this.send();
                    }
                    if (finalizer != null) {
                        finalizer.run();
                    }
                };
            }

            return handleCallFinalizer(syncTasks, callback, finalizer);
        }
    }

    @SuppressWarnings("unchecked")
    @Override
    public char[] update(final int layer, char[] data, final boolean aggressive) {
        LevelChunkSection section = getSections(aggressive)[layer];
        if (section == null) {
            data = new char[4096];
            Arrays.fill(data, (char) BlockTypesCache.ReservedIDs.AIR);
            return data;
        }
        if (data == null || data == FaweCache.INSTANCE.EMPTY_CHAR_4096 || data.length != 4096) {
            data = new char[4096];
        }

        DelegateSemaphore lock = FabricPlatformAdapter.applyLock(section);
        synchronized (lock) {
            try {
                lock.acquire();
                final PalettedContainer<BlockState> blocks = section.getStates();

                PalettedContainerAccessor<BlockState> containerAccessor = (PalettedContainerAccessor<BlockState>) (Object) blocks;
                PalettedContainerDataAccessor<BlockState> dataAccessor =
                        (PalettedContainerDataAccessor<BlockState>) (Object) containerAccessor.fawe$getData();
                final BitStorage bits = dataAccessor.fawe$getStorage();

                if (bits instanceof ZeroBitStorage) {
                    Arrays.fill(data, adapter.adaptToChar(blocks.get(0, 0, 0)));
                    return data;
                }

                final Palette<BlockState> palette = dataAccessor.fawe$getPalette();
                final int bitsPerEntry = bits.getBits();
                final long[] blockStates = bits.getRaw();

                new BitArrayUnstretched(bitsPerEntry, 4096, blockStates).toRaw(data);

                int num_palette;
                if (palette instanceof LinearPalette || palette instanceof HashMapPalette) {
                    num_palette = palette.getSize();
                } else {
                    adapter.mapFromGlobalPalette(data);
                    return data;
                }

                char[] paletteToOrdinal = FaweCache.INSTANCE.PALETTE_TO_BLOCK_CHAR.get();
                try {
                    if (num_palette == 1) {
                        char ordinal = adaptToChar(palette.valueFor(0));
                        Arrays.fill(data, ordinal);
                    } else {
                        for (int i = 0; i < num_palette; i++) {
                            paletteToOrdinal[i] = adaptToChar(palette.valueFor(i));
                        }
                        adapter.mapWithPalette(data, paletteToOrdinal);
                    }
                } finally {
                    Arrays.fill(paletteToOrdinal, 0, num_palette, Character.MAX_VALUE);
                }
                return data;
            } catch (InterruptedException e) {
                LOGGER.error("Could not read block data from palette", e);
                throw new RuntimeException(e);
            } finally {
                lock.release();
            }
        }
    }

    private char adaptToChar(BlockState state) {
        if (state == null) {
            return BlockTypesCache.ReservedIDs.AIR;
        }
        return adapter.adaptToChar(state);
    }

    @Override
    public int getSkyLight(final int x, final int y, final int z) {
        int layer = y >> 4;
        int alayer = layer - getMinSectionPosition();
        if (skyLight[alayer] == null) {
            SectionPos sectionPos = SectionPos.of(getChunk().getPos(), layer);
            DataLayer dataLayer =
                    serverLevel.getChunkSource().getLightEngine().getLayerListener(LightLayer.SKY).getDataLayerData(sectionPos);
            if (dataLayer != null) {
                byte[] bytes = new byte[2048];
                Arrays.fill(bytes, (byte) 15);
                ((LevelLightEngine) serverLevel.getChunkSource().getLightEngine())
                        .queueSectionData(LightLayer.BLOCK, sectionPos, dataLayer);
            }
            skyLight[alayer] = dataLayer;
        }
        return skyLight[alayer].get(x & 15, y & 15, z & 15);
    }

    @Override
    public int getEmittedLight(final int x, final int y, final int z) {
        int layer = y >> 4;
        int alayer = layer - getMinSectionPosition();
        if (blockLight[alayer] == null) {
            SectionPos sectionPos = SectionPos.of(getChunk().getPos(), layer);
            DataLayer dataLayer = serverLevel.getChunkSource().getLightEngine()
                    .getLayerListener(LightLayer.BLOCK).getDataLayerData(sectionPos);
            if (dataLayer == null) {
                byte[] bytes = new byte[2048];
                Arrays.fill(bytes, (byte) 15);
                dataLayer = new DataLayer(bytes);
                ((LevelLightEngine) serverLevel.getChunkSource().getLightEngine())
                        .queueSectionData(LightLayer.BLOCK, sectionPos, dataLayer);
            }
            blockLight[alayer] = dataLayer;
        }
        return blockLight[alayer].get(x & 15, y & 15, z & 15);
    }

    @Override
    public int[] getHeightMap(final HeightMapType type) {
        long[] longArray = getChunk().heightmaps.get(
                Heightmap.Types.valueOf(type.name())
        ).getRawData();
        BitArrayUnstretched bitArray = new BitArrayUnstretched(9, 256, longArray);
        return bitArray.toRaw(new int[256]);
    }

    @Override
    public @Nullable FaweCompoundTag entity(final UUID uuid) {
        List<Entity> entities = FabricPlatformAdapter.getEntities(getChunk());
        for (final Entity entity : entities) {
            if (entity.getUUID().equals(uuid)) {
                CompoundTag tag = new CompoundTag();
                entity.save(tag);
                return FaweCompoundTag.of(NBTConverter.fromNative(tag));
            }
        }
        for (final FaweCompoundTag tag : entities()) {
            if (uuid.equals(NbtUtils.uuid(tag))) {
                return tag;
            }
        }
        return null;
    }

    @Override
    public Set<com.sk89q.worldedit.entity.Entity> getFullEntities() {
        List<Entity> entities = FabricPlatformAdapter.getEntities(getChunk());
        if (entities.isEmpty()) {
            return Collections.emptySet();
        }
        return new NativeEntityFunctionSet<>(entities, Entity::getUUID, FabricEntity::new
        );
    }

    private void removeEntity(Entity entity) {
        entity.discard();
    }

    @Override
    public void setLightingToGet(final char[][] lighting, final int startSectionIndex, final int endSectionIndex) {
        if (lighting != null) {
            lightUpdate = true;
            try {
                if (levelChunk == null) {
                    return;
                }
                fillLightNibble(lighting, LightLayer.BLOCK, minSectionPosition, maxSectionPosition);
            } catch (Throwable e) {
                LOGGER.error("Error setting block lighting", e);
            }
        }
    }

    @Override
    public void setSkyLightingToGet(final char[][] lighting, final int startSectionIndex, final int endSectionIndex) {
        if (lighting != null) {
            lightUpdate = true;
            try {
                if (levelChunk == null) {
                    return;
                }
                fillLightNibble(lighting, LightLayer.SKY, minSectionPosition, maxSectionPosition);
            } catch (Throwable e) {
                LOGGER.error("Error setting sky lighting", e);
            }
        }
    }

    @Override
    public void setHeightmapToGet(final HeightMapType type, final int[] data) {
        BitArrayUnstretched bitArray = new BitArrayUnstretched(
                MathMan.log2nlz(getChunk().getHeight() + 1), 256
        );
        bitArray.fromRaw(data);
        Heightmap.Types nativeType = Heightmap.Types.valueOf(type.name());
        Heightmap heightmap = getChunk().heightmaps.get(nativeType);
        heightmap.setRawData(getChunk(), nativeType, bitArray.getData());
    }

    @Override
    public Map<BlockVector3, FaweCompoundTag> tiles() {
        Map<BlockPos, BlockEntity> nmsTiles = getChunk().getBlockEntities();
        if (nmsTiles.isEmpty()) {
            return Collections.emptyMap();
        }
        return AdaptedMap.immutable(nmsTiles, posNms2We, NMS_TO_TILE);
    }

    @Override
    public @Nullable FaweCompoundTag tile(final int x, final int y, final int z) {
        BlockEntity blockEntity = getChunk().getBlockEntity(
                new BlockPos((x & 15) + (chunkX << 4), y, (z & 15) + (chunkZ << 4))
        );
        if (blockEntity == null) {
            return null;
        }
        return NMS_TO_TILE.apply(blockEntity);
    }

    @Override
    public Collection<FaweCompoundTag> entities() {
        List<Entity> entities = FabricPlatformAdapter.getEntities(getChunk());
        if (entities.isEmpty()) {
            return Collections.emptyList();
        }
        return new NativeEntityFunctionSet<>(
                entities, Entity::getUUID, e -> {
            CompoundTag tag = new CompoundTag();
            e.save(tag);
            return FaweCompoundTag.of(() -> NBTConverter.fromNative(tag));
        }
        );
    }

    @Override
    public BiomeType getBiomeType(final int x, final int y, final int z) {
        LevelChunkSection section = getSections(false)[(y >> 4) - getMinSectionPosition()];
        Holder<Biome> biome = section.getNoiseBiome(x >> 2, (y & 15) >> 2, z >> 2);
        return FabricPlatformAdapter.adapt(biome, serverLevel);
    }

    @Override
    public void removeSectionLighting(final int layer, final boolean sky) {
        SectionPos sectionPos = SectionPos.of(getChunk().getPos(), layer);
        DataLayer dataLayer = serverLevel.getChunkSource()
                .getLightEngine().getLayerListener(LightLayer.BLOCK)
                .getDataLayerData(sectionPos);
        if (dataLayer != null) {
            lightUpdate = true;
            synchronized (dataLayer) {
                Arrays.fill(dataLayer.getData(), (byte) 0);
            }
        }
        if (sky) {
            DataLayer skyLayer = serverLevel.getChunkSource()
                    .getLightEngine().getLayerListener(LightLayer.SKY)
                    .getDataLayerData(SectionPos.of(getChunk().getPos(), layer));
            if (skyLayer != null) {
                lightUpdate = true;
                synchronized (skyLayer) {
                    Arrays.fill(skyLayer.getData(), (byte) 0);
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    @Override
    public boolean trim(final boolean aggressive) {
        synchronized (this) {
            if (sections == null && (!aggressive || levelChunk == null)) {
                skyLight = new DataLayer[getSectionCount()];
                blockLight = new DataLayer[getSectionCount()];
                return !aggressive || super.trim(true);
            }
        }
        if (aggressive) {
            sectionLock.writeLock().lock();
            try {
                synchronized (this) {
                    skyLight = new DataLayer[getSectionCount()];
                    blockLight = new DataLayer[getSectionCount()];
                    sections = null;
                    levelChunk = null;
                    return super.trim(true);
                }
            } finally {
                sectionLock.writeLock().unlock();
            }
        }
        synchronized (this) {
            for (int i = getMinSectionPosition(); i <= getMaxSectionPosition(); i++) {
                int layer = i - getMinSectionPosition();
                if (!hasSection(i) || super.blocks[layer] == null) {
                    continue;
                }
                LevelChunkSection existing = getSections(true)[layer];
                try {
                    PalettedContainerAccessor<BlockState> containerAccessor =
                            (PalettedContainerAccessor<BlockState>) (Object) existing.getStates();
                    PalettedContainerDataAccessor<BlockState> dataAccessor =
                            (PalettedContainerDataAccessor<BlockState>) (Object) containerAccessor.fawe$getData();
                    Palette<BlockState> palette = dataAccessor.fawe$getPalette();

                    if (palette instanceof LinearPalette || palette instanceof HashMapPalette) {
                        if (palette.getSize() == 1) {
                            continue;
                        }
                    } else {
                        super.trim(false, i);
                        continue;
                    }
                    super.trim(false, i);
                } catch (Exception ignored) {
                    super.trim(false, i);
                }
            }
            return true;
        }
    }

    private PalettedContainer<Holder<Biome>> setBiomesToPalettedContainer(
            final BiomeType[][] biomes,
            final int sectionIndex,
            final PalettedContainerRO<Holder<Biome>> data
    ) {
        BiomeType[] sectionBiomes;
        if (biomes == null || (sectionBiomes = biomes[sectionIndex]) == null) {
            return null;
        }

        PalettedContainer<Holder<Biome>> biomeData = data.recreate();
        for (int y = 0, index = 0; y < 4; y++) {
            for (int z = 0; z < 4; z++) {
                for (int x = 0; x < 4; x++, index++) {
                    BiomeType biomeType = sectionBiomes[index];
                    if (biomeType == null) {
                        biomeData.set(x, y, z, data.get(x, y, z));
                    } else {
                        biomeData.set(
                                x, y, z,
                                biomeHolderIdMap.byIdOrThrow(adapter.getInternalBiomeId(biomeType))
                        );
                    }
                }
            }
        }
        return biomeData;
    }

    private void fillLightNibble(char[][] light, LightLayer lightLayer, int minSectionPosition, int maxSectionPosition) {
        for (int Y = 0; Y <= maxSectionPosition - minSectionPosition; Y++) {
            if (Y >= light.length || light[Y] == null) {
                continue;
            }
            SectionPos sectionPos = SectionPos.of(levelChunk.getPos(), Y + minSectionPosition);
            DataLayer dataLayer = serverLevel.getChunkSource().getLightEngine()
                    .getLayerListener(lightLayer).getDataLayerData(sectionPos);
            if (dataLayer == null) {
                byte[] bytes = new byte[2048];
                Arrays.fill(bytes, lightLayer == LightLayer.SKY ? (byte) 15 : (byte) 0);
                dataLayer = new DataLayer(bytes);
                ((LevelLightEngine) serverLevel.getChunkSource().getLightEngine())
                        .queueSectionData(lightLayer, sectionPos, dataLayer);
            }
            synchronized (dataLayer) {
                for (int x = 0; x < 16; x++) {
                    for (int y = 0; y < 16; y++) {
                        for (int z = 0; z < 16; z++) {
                            int i = y << 8 | z << 4 | x;
                            if (light[Y][i] < 16) {
                                dataLayer.set(x, y, z, light[Y][i]);
                            }
                        }
                    }
                }
            }
        }
    }

    public LevelChunkSection[] getSections(boolean force) {
        force &= forceLoadSections;
        LevelChunkSection[] tmp = sections;
        if (tmp == null || force) {
            try {
                sectionLock.writeLock().lock();
                tmp = sections;
                if (tmp == null || force) {
                    LevelChunkSection[] chunkSections = getChunk().getSections();
                    tmp = new LevelChunkSection[chunkSections.length];
                    System.arraycopy(chunkSections, 0, tmp, 0, chunkSections.length);
                    sections = tmp;
                }
            } finally {
                sectionLock.writeLock().unlock();
            }
        }
        return tmp;
    }

    public LevelChunk getChunk() {
        LevelChunk chunk = this.levelChunk;
        if (chunk == null) {
            synchronized (this) {
                chunk = this.levelChunk;
                if (chunk == null) {
                    try {
                        this.levelChunk = chunk = ensureLoaded(this.serverLevel).get();
                    } catch (InterruptedException | ExecutionException e) {
                        LOGGER.error("Could not get chunk at {},{}", chunkX, chunkZ, e);
                        throw new FaweException(
                                TextComponent.of("Could not get chunk at " + chunkX + "," + chunkZ),
                                FaweException.Type.OTHER, false
                        );
                    }
                }
            }
        }
        return chunk;
    }

    private void updateGet(
            LevelChunk nmsChunk, LevelChunkSection[] chunkSections, LevelChunkSection section, char[] arr,
            int layer
    ) {
        try {
            sectionLock.writeLock().lock();
            if (this.getChunk() != nmsChunk) {
                this.levelChunk = nmsChunk;
                this.sections = new LevelChunkSection[chunkSections.length];
                System.arraycopy(chunkSections, 0, this.sections, 0, chunkSections.length);
                this.reset();
            }
            if (this.sections == null) {
                this.sections = new LevelChunkSection[chunkSections.length];
                System.arraycopy(chunkSections, 0, this.sections, 0, chunkSections.length);
            }
            if (this.sections[layer] != section) {
                this.sections[layer] = new LevelChunkSection[]{section}.clone()[0];
            }
        } finally {
            sectionLock.writeLock().unlock();
        }
        this.blocks[layer] = arr;
    }

}
