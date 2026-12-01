package com.example.autobuild.build;

import net.minecraft.block.BlockState;
import net.minecraft.item.Item;
import net.minecraft.util.math.BlockPos;

/** Satu target di dunia: pasang blok (desired + item) atau bersihkan (clear = true, desired = udara). */
public final class Cell {
    public final BlockPos pos;
    public final BlockState desired;
    /** Item yang dipasang; null untuk sel bersihkan. */
    public final Item item;
    /** Jumlah item yang dibutuhkan (2 untuk slab ganda). */
    public final int need;
    /** 0 = blok biasa, 1 = menempel/rapuh (obor, pintu, tanaman) -> dipasang setelah blok biasa di lapisannya. */
    public final int cls;
    public final boolean clear;

    public Cell(BlockPos pos, BlockState desired, Item item, int need, int cls, boolean clear) {
        this.pos = pos;
        this.desired = desired;
        this.item = item;
        this.need = need;
        this.cls = cls;
        this.clear = clear;
    }
}
