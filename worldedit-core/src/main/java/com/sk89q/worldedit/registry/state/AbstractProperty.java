package com.sk89q.worldedit.registry.state;

import com.fastasyncworldedit.core.registry.state.PropertyKey;
import com.fastasyncworldedit.core.util.MathMan;
import com.sk89q.worldedit.world.block.BlockTypesCache;

import javax.annotation.Nullable;
import java.util.List;

import static com.google.common.base.Preconditions.checkState;

public abstract class AbstractProperty<T> implements Property<T> {

    // FAWE start
    private PropertyKey key;
    // FAWE end
    private String name;
    private final List<T> values;

    // FAWE start
    private int bitMask;
    private int bitMaskInverse;
    private int bitOffset;
    private final int numBits;
    private final int rawBitOffset; // 暂存原始 offset，等 BlockTypesCache 就绪后再用
    private boolean offsetInitialised = false;

    public AbstractProperty(final String name, final List<T> values) {
        this(name, values, 0);
    }

    public AbstractProperty(final String name, final List<T> values, int bitOffset) {
        this.name = name;
        this.values = values;
        this.numBits = MathMan.log2nlz(values.size());
        this.rawBitOffset = bitOffset;
        // 不在这里访问 BlockTypesCache.BIT_OFFSET，不在这里调用 PropertyKey.getOrCreate
    }

    private void ensureOffsetInitialised() {
        if (!offsetInitialised) {
            synchronized (this) {
                if (!offsetInitialised) {
                    this.bitOffset = rawBitOffset + BlockTypesCache.BIT_OFFSET;
                    this.bitMask = (((1 << numBits) - 1)) << this.bitOffset;
                    this.bitMaskInverse = ~this.bitMask;
                    this.key = PropertyKey.getOrCreate(name);
                    this.offsetInitialised = true;
                }
            }
        }
    }

    @Override
    public PropertyKey getKey() {
        ensureOffsetInitialised();
        return key;
    }

    @Deprecated
    public int getNumBits() {
        return numBits;
    }

    @Deprecated
    public int getBitOffset() {
        ensureOffsetInitialised();
        return bitOffset;
    }

    @Deprecated
    public int getBitMask() {
        ensureOffsetInitialised();
        return bitMask;
    }

    public abstract <C extends AbstractProperty<T>> C withOffset(int bitOffset);

    @Deprecated
    public int modify(int state, T value) {
        ensureOffsetInitialised();
        int index = getIndex(value);
        if (index != -1) {
            return modifyIndex(state, index);
        }
        return state;
    }

    public int modifyIndex(int state, int index) {
        ensureOffsetInitialised();
        return ((state & bitMaskInverse) | (index << this.bitOffset));
    }

    public T getValue(int state) {
        ensureOffsetInitialised();
        return values.get((state & bitMask) >> bitOffset);
    }

    public int getIndex(int state) {
        ensureOffsetInitialised();
        return (state & bitMask) >> bitOffset;
    }
    // FAWE end

    @Override
    public List<T> getValues() {
        return this.values;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "{name=" + name + "}";
    }

    @Override
    public int hashCode() {
        return name.hashCode();
    }

    @Override
    public String getName() {
        return this.name;
    }

    // FAWE start
    @Nullable
    @Override
    public T getValueFor(String string) throws IllegalArgumentException {
        return (T) string;
    }

    public void setName(final String name) {
        checkState(this.name == null, "name already set");
        this.name = name;
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof Property property)) {
            return false;
        }
        return getName().equals(property.getName()) && property.getValues().equals(getValues());
    }
    // FAWE end
}
