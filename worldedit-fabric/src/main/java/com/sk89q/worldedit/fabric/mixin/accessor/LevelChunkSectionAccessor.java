package com.sk89q.worldedit.fabric.mixin.accessor;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LevelChunkSection.class)
public interface LevelChunkSectionAccessor {

    @Accessor("tickingFluidCount")
    short fawe$getTickingFluidCount();

    @Accessor("tickingFluidCount")
    void fawe$setTickingFluidCount(short tickingFluidCount);

    @Accessor("tickingBlockCount")
    short fawe$getTickingBlockCount();

    @Accessor("tickingBlockCount")
    void fawe$setTickingBlockCount(short tickingBlockCount);

    @Accessor("biomes")
    PalettedContainerRO<Holder<Biome>> fawe$getBiomes();

    @Accessor("biomes")
    void fawe$setBiomes(PalettedContainerRO<Holder<Biome>> biomes);
}
