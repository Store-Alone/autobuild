package com.example.autobuild.build;

import com.example.autobuild.schematic.Schematic;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.BedPart;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Schematic + penempatan (titik pojok minimum, rotasi searah jarum jam 0..3, mirror) menjadi
 * daftar sel berurutan: lapisan dari bawah, di dalam lapisan blok biasa dulu lalu yang menempel,
 * dan urutan ular (serpentine) supaya player tidak bolak-balik.
 */
public final class BuildPlan {
    private static final String[] ATTACH_WORDS = {
            "torch", "lantern", "button", "lever", "sign", "banner", "carpet", "rail", "pressure_plate",
            "door", "ladder", "vine", "redstone", "repeater", "comparator", "skull", "head", "candle",
            "grass", "fern", "flower", "tulip", "poppy", "dandelion", "orchid", "allium", "azure",
            "cornflower", "lily", "rose", "peony", "lilac", "sapling", "mushroom", "bush", "bell",
            "lichen", "sculk_vein", "tripwire", "frame", "pot"};

    public final Schematic schem;
    public final BlockPos origin;
    public final int rotation;
    public final boolean mirror;

    public final int sizeX;
    public final int sizeY;
    public final int sizeZ;

    public final List<Cell> cells = new ArrayList<>();
    public final TreeMap<Integer, List<Cell>> layers = new TreeMap<>();
    /** Item -> jumlah total yang dibutuhkan. */
    public final Map<Item, Integer> need = new LinkedHashMap<>();
    public int totalItems;
    /** Sel berisi blok tidak dikenal / tanpa item (dilewati). */
    public int skippedUnknown;
    public int skippedNoItem;

    public BuildPlan(Schematic s, BlockPos origin, int rotation, boolean mirror) {
        this.schem = s;
        this.origin = origin;
        this.rotation = ((rotation % 4) + 4) % 4;
        this.mirror = mirror;

        int cw = s.width;
        int cl = s.length;
        for (int i = 0; i < this.rotation; i++) {
            int t = cw;
            cw = cl;
            cl = t;
        }
        this.sizeX = cw;
        this.sizeY = s.height;
        this.sizeZ = cl;

        BlockState[] st = s.states();
        int n = st.length;
        BlockState[] tr = new BlockState[n];
        Item[] items = new Item[n];
        int[] needs = new int[n];
        int[] cls = new int[n];
        boolean[] skip = new boolean[n];
        for (int i = 0; i < n; i++) {
            BlockState b = st[i];
            if (b == null) {
                skip[i] = true;
                continue;
            }
            if (shouldSkip(b)) {
                skip[i] = true;
                continue;
            }
            Item it = b.getBlock().asItem();
            if (it == Items.AIR) {
                skip[i] = true;
                items[i] = null;
                continue;
            }
            BlockState d = b;
            if (mirror) d = d.mirror(BlockMirror.LEFT_RIGHT);
            d = d.rotate(rotationOf(this.rotation));
            tr[i] = d;
            items[i] = it;
            needs[i] = d.contains(Properties.SLAB_TYPE) && d.get(Properties.SLAB_TYPE) == SlabType.DOUBLE ? 2 : 1;
            cls[i] = classOf(d);
        }

        final int W = s.width;
        final int L = s.length;
        List<int[]> keys = new ArrayList<>();
        List<Cell> tmp = new ArrayList<>();
        for (int y = 0; y < s.height; y++) {
            for (int z = 0; z < L; z++) {
                for (int x = 0; x < W; x++) {
                    int pi = s.data[x + z * W + y * W * L];
                    if (pi < 0 || pi >= n) {
                        skippedUnknown++;
                        continue;
                    }
                    BlockState b = st[pi];
                    if (b == null) {
                        skippedUnknown++;
                        continue;
                    }
                    if (skip[pi]) {
                        if (!shouldSkip(b) && items[pi] == null && b.getBlock().asItem() == Items.AIR) skippedNoItem++;
                        continue;
                    }
                    int tx = x;
                    int tz = z;
                    int w2 = W;
                    int l2 = L;
                    if (mirror) tz = l2 - 1 - tz;
                    for (int r = 0; r < this.rotation; r++) {
                        int nx = l2 - 1 - tz;
                        int nz = tx;
                        tx = nx;
                        tz = nz;
                        int t = w2;
                        w2 = l2;
                        l2 = t;
                    }
                    BlockPos pos = origin.add(tx, y, tz);
                    Cell c = new Cell(pos, tr[pi], items[pi], needs[pi], cls[pi], false);
                    tmp.add(c);
                    need.merge(items[pi], needs[pi], Integer::sum);
                    totalItems += needs[pi];
                }
            }
        }

        // urutan: y, kelas, baris z, lalu x naik/turun bergantian (ular)
        tmp.sort(Comparator
                .comparingInt((Cell c) -> c.pos.getY())
                .thenComparingInt(c -> c.cls)
                .thenComparingInt(c -> c.pos.getZ())
                .thenComparingInt(c -> ((c.pos.getZ() - origin.getZ()) & 1) == 0 ? c.pos.getX() : -c.pos.getX()));
        cells.addAll(tmp);
        for (Cell c : cells) {
            layers.computeIfAbsent(c.pos.getY(), k -> new ArrayList<>()).add(c);
        }
        keys.clear();
    }

    public int minX() { return origin.getX(); }
    public int minY() { return origin.getY(); }
    public int minZ() { return origin.getZ(); }
    public int maxX() { return origin.getX() + sizeX - 1; }
    public int maxY() { return origin.getY() + sizeY - 1; }
    public int maxZ() { return origin.getZ() + sizeZ - 1; }

    public boolean inBox(BlockPos p) {
        return p.getX() >= minX() && p.getX() <= maxX()
                && p.getY() >= minY() && p.getY() <= maxY()
                && p.getZ() >= minZ() && p.getZ() <= maxZ();
    }

    private static BlockRotation rotationOf(int r) {
        return switch (r) {
            case 1 -> BlockRotation.CLOCKWISE_90;
            case 2 -> BlockRotation.CLOCKWISE_180;
            case 3 -> BlockRotation.COUNTERCLOCKWISE_90;
            default -> BlockRotation.NONE;
        };
    }

    private static boolean shouldSkip(BlockState b) {
        if (b.isAir()) return true;
        var blk = b.getBlock();
        if (blk == Blocks.WATER || blk == Blocks.LAVA || blk == Blocks.BUBBLE_COLUMN
                || blk == Blocks.STRUCTURE_VOID || blk == Blocks.PISTON_HEAD || blk == Blocks.MOVING_PISTON
                || blk == Blocks.FIRE || blk == Blocks.SOUL_FIRE || blk == Blocks.NETHER_PORTAL
                || blk == Blocks.END_PORTAL || blk == Blocks.END_GATEWAY) return true;
        if (b.contains(Properties.DOUBLE_BLOCK_HALF) && b.get(Properties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) return true;
        return b.contains(Properties.BED_PART) && b.get(Properties.BED_PART) == BedPart.HEAD;
    }

    private static int classOf(BlockState d) {
        String path = Registries.BLOCK.getId(d.getBlock()).getPath();
        for (String w : ATTACH_WORDS) {
            if (path.contains(w)) return 1;
        }
        return 0;
    }
}
