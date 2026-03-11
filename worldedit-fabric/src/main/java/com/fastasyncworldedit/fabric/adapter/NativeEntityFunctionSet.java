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

package com.fastasyncworldedit.fabric.adapter;

import javax.annotation.Nonnull;
import java.util.AbstractSet;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

public class NativeEntityFunctionSet<NativeEntity, Result> extends AbstractSet<Result> {

    private final List<NativeEntity> nativeEntities;
    private final Function<NativeEntity, UUID> uuidGetter;
    private final Function<NativeEntity, Result> resultFunction;

    public NativeEntityFunctionSet(
            List<NativeEntity> nativeEntities,
            Function<NativeEntity, UUID> uuidGetter,
            Function<NativeEntity, Result> resultFunction
    ) {
        this.nativeEntities = nativeEntities;
        this.uuidGetter = uuidGetter;
        this.resultFunction = resultFunction;
    }

    @Override
    public int size() {
        return nativeEntities.size();
    }

    @Override
    public boolean isEmpty() {
        return false;
    }

    @Override
    public boolean contains(Object get) {
        if (!(get instanceof com.sk89q.worldedit.entity.Entity e)) {
            return false;
        }
        UUID getUUID = e.getState().getUUID();
        for (NativeEntity entity : nativeEntities) {
            UUID uuid = uuidGetter.apply(entity);
            if (uuid.equals(getUUID)) {
                return true;
            }
        }
        return false;
    }

    @Nonnull
    @Override
    public Iterator<Result> iterator() {
        return nativeEntities
                .stream()
                .map(resultFunction)
                .iterator();
    }

}
