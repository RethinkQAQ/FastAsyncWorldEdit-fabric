package com.sk89q.worldedit.fabric.mixin.accessor;

import net.minecraft.util.BitStorage;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(PalettedContainer.Data.class)
public interface PalettedContainerDataAccessor<T> {

    @Accessor("storage")
    BitStorage fawe$getStorage();

    @Accessor("palette")
    Palette<T> fawe$getPalette();

    @Accessor("configuration")
    PalettedContainer.Configuration<T> fawe$getConfiguration();

    @Invoker("<init>")
    static <T> PalettedContainer.Data<T> fawe$create(
            PalettedContainer.Configuration<T> configuration,
            BitStorage storage,
            Palette<T> palette
    ) {
        throw new AssertionError();
    }
}
