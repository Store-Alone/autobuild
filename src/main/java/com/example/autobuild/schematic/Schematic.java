package com.example.autobuild.schematic;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Property;
import net.minecraft.util.Identifier;

import java.util.Optional;

/**
 * Isi schematic mentah (belum diputar/digeser). Index blok = x + z * width + y * width * length.
 * palette berisi string blockstate, mis. "minecraft:oak_stairs[facing=north,half=bottom]".
 */
public final class Schematic {
    public final String name;
    public final int width;
    public final int height;
    public final int length;
    public final String[] palette;
    public final int[] data;

    private BlockState[] states;
    private int unknown = -1;

    public Schematic(String name, int width, int height, int length, String[] palette, int[] data) {
        this.name = name;
        this.width = width;
        this.height = height;
        this.length = length;
        this.palette = palette;
        this.data = data;
    }

    public int volume() {
        return width * height * length;
    }

    public int index(int x, int y, int z) {
        return x + z * width + y * width * length;
    }

    /** BlockState tiap entri palette; null = blok tidak dikenal di versi ini. */
    public synchronized BlockState[] states() {
        if (states == null) {
            BlockState[] s = new BlockState[palette.length];
            for (int i = 0; i < palette.length; i++) {
                s[i] = palette[i] == null ? null : parse(palette[i]);
            }
            states = s;
        }
        return states;
    }

    /** Jumlah sel yang berisi blok tidak dikenal (dilewati saat membangun). */
    public synchronized int unknownCells() {
        if (unknown < 0) {
            BlockState[] s = states();
            int n = 0;
            for (int v : data) {
                if (v < 0 || v >= s.length || s[v] == null) n++;
            }
            unknown = n;
        }
        return unknown;
    }

    public static BlockState parse(String s) {
        String name = s;
        String props = null;
        int br = s.indexOf('[');
        if (br >= 0) {
            name = s.substring(0, br);
            int end = s.lastIndexOf(']');
            props = s.substring(br + 1, end > br ? end : s.length());
        }
        Identifier id = Identifier.tryParse(name.contains(":") ? name : "minecraft:" + name);
        if (id == null || !Registries.BLOCK.containsId(id)) return null;
        Block block = Registries.BLOCK.get(id);
        BlockState st = block.getDefaultState();
        if (props != null && !props.isBlank()) {
            for (String kv : props.split(",")) {
                int e = kv.indexOf('=');
                if (e < 0) continue;
                String k = kv.substring(0, e).trim();
                String v = kv.substring(e + 1).trim();
                Property<?> p = block.getStateManager().getProperty(k);
                if (p != null) st = withProp(st, p, v);
            }
        }
        return st;
    }

    private static <T extends Comparable<T>> BlockState withProp(BlockState st, Property<T> p, String v) {
        Optional<T> o = p.parse(v);
        return o.isPresent() ? st.with(p, o.get()) : st;
    }

    public static boolean isAirName(String s) {
        return s != null && (s.equals("minecraft:air") || s.equals("minecraft:cave_air")
                || s.equals("minecraft:void_air") || s.equals("air"));
    }

    @SuppressWarnings("unused")
    private static final Block KEEP = Blocks.AIR;
}
