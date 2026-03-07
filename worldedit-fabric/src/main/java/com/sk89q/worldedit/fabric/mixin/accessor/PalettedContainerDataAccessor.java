package com.sk89q.worldedit.fabric.mixin.accessor;

import net.minecraft.util.BitStorage;
import net.minecraft.world.level.chunk.Palette;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.world.level.chunk.PalettedContainer$Data")
public interface PalettedContainerDataAccessor<T> {

    @Accessor("storage")
    BitStorage fawe$getStorage();

    @Accessor("palette")
    Palette<T> fawe$getPalette();

    /*@Invoker("<init>")
    static <T> PalettedContainer.Data<T> fawe$create(
            BitStorage storage,
            Palette<T> palette,
            List<T> list
    ) {
        throw new AssertionError();
    }*/
}
