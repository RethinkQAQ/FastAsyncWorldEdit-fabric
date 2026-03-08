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

package com.sk89q.worldedit.fabric;

import com.sk89q.worldedit.fabric.internal.FabricTransmogrifier;
import com.sk89q.worldedit.registry.state.Property;
import com.sk89q.worldedit.util.formatting.text.Component;
import com.sk89q.worldedit.util.formatting.text.TranslatableComponent;
import com.sk89q.worldedit.world.block.BlockState;
import com.sk89q.worldedit.world.block.BlockType;
import com.sk89q.worldedit.world.registry.BlockMaterial;
import com.sk89q.worldedit.world.registry.BundledBlockRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.TreeMap;
import java.util.stream.Collectors;

public class FabricBlockRegistry extends BundledBlockRegistry {

    private final Map<net.minecraft.world.level.block.state.BlockState, FabricBlockMaterial> materialMap = new HashMap<>();

    @Override
    public Component getRichName(final BlockType blockType) {
        return TranslatableComponent.of(FabricAdapter.adapt(blockType).getDescriptionId());
    }

    @Override
    public @Nullable BlockMaterial getMaterial(final BlockType blockType) {
        Block block = FabricAdapter.adapt(blockType);
        return materialMap.computeIfAbsent(
                block.defaultBlockState(),
                m -> new FabricBlockMaterial(m, super.getMaterial(blockType))
        );
    }

    @Override
    public @Nullable Map<String, ? extends Property<?>> getProperties(final BlockType blockType) {
        Block block = FabricAdapter.adapt(blockType);
        Map<String, Property<?>> map = new TreeMap<>();
        Collection<net.minecraft.world.level.block.state.properties.Property<?>> propertiesKeys = block
                .defaultBlockState()
                .getProperties();
        for (net.minecraft.world.level.block.state.properties.Property<?> key : propertiesKeys) {
            map.put(key.getName(), FabricTransmogrifier.transmogToWorldEditProperty(key));
        }
        return map;
    }

    @Override
    public OptionalInt getInternalBlockStateId(BlockState state) {
        net.minecraft.world.level.block.state.BlockState equivalent = FabricAdapter.adapt(state);
        return OptionalInt.of(Block.getId(equivalent));
    }

    // FAWE start
    @Override
    public Collection<String> values() {
        List<String> states = new ArrayList<>();
        for (Block block : net.minecraft.core.registries.BuiltInRegistries.BLOCK) {
            net.minecraft.world.level.block.state.BlockState defaultState = block.defaultBlockState();
            net.minecraft.resources.ResourceLocation id =
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block);
            StringBuilder sb = new StringBuilder(id.toString());
            Collection<net.minecraft.world.level.block.state.properties.Property<?>> properties =
                    defaultState.getProperties();
            if (!properties.isEmpty()) {
                sb.append('[');
                sb.append(properties.stream()
                        .map(p -> {
                            Comparable<?> val = defaultState.getValue(p);
                            String valStr = val instanceof StringRepresentable sr
                                    ? sr.getSerializedName()
                                    : val.toString().toLowerCase(Locale.ROOT);
                            return p.getName() + "=" + valStr;
                        })
                        .collect(Collectors.joining(",")));
                sb.append(']');
            }
            states.add(sb.toString());
        }
        return states;
    }

    @Override
    public Map<String, ? extends List<Property<?>>> getAllProperties() {
        Map<String, List<Property<?>>> result = new TreeMap<>();
        for (Block block : net.minecraft.core.registries.BuiltInRegistries.BLOCK) {
            for (net.minecraft.world.level.block.state.properties.Property<?> prop :
                    block.defaultBlockState().getProperties()) {
                result.computeIfAbsent(prop.getName(), k -> new ArrayList<>())
                        .add(FabricTransmogrifier.transmogToWorldEditProperty(prop));
            }
        }
        return result;
    }
    // FAWE end

}
