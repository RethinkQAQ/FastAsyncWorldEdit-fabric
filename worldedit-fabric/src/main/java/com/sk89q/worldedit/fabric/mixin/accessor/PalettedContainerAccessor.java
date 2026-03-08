package com.sk89q.worldedit.fabric.mixin.accessor;

import net.minecraft.core.IdMap;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(PalettedContainer.class)
public interface PalettedContainerAccessor<T> {

    @Accessor("data")
    PalettedContainer.Data<T> fawe$getData();

    @Accessor("data")
    void fawe$setData(PalettedContainer.Data<T> data);

    @Accessor("registry")
    IdMap<T> fawe$getRegistry();

    @Invoker("get")
    T fawe$get(int index);
}
