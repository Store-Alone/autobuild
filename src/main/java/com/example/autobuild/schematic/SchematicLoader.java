package com.example.autobuild.schematic;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Membaca .schem (Sponge v1/v2/v3), .litematic (Litematica), dan .schematic lama (MCEdit).
 * Format dikenali dari ISI file, bukan ekstensinya.
 */
public final class SchematicLoader {
    private SchematicLoader() {}

    public static Schematic load(Path path) throws IOException {
        String file = path.getFileName().toString();
        String name = file.contains(".") ? file.substring(0, file.lastIndexOf('.')) : file;
        Map<String, Object> root = Nbt.read(path);

        if (root.containsKey("Regions")) return litematic(name, root);
        Map<String, Object> inner = root.containsKey("Schematic") ? Nbt.getCompound(root, "Schematic") : root;
        if (inner == null) throw new IOException("Format schematic tidak dikenali");
        if (inner.containsKey("Blocks") && inner.get("Blocks") instanceof byte[]) return legacy(name, inner);
        if (inner.containsKey("Palette") || inner.containsKey("Blocks")) return sponge(name, inner);
        throw new IOException("Format schematic tidak dikenali (bukan Sponge, Litematica, atau MCEdit)");
    }

    // ---------------------------------------------------------------- Sponge (.schem)

    private static Schematic sponge(String name, Map<String, Object> s) throws IOException {
        int w = Nbt.getInt(s, "Width", 0);
        int h = Nbt.getInt(s, "Height", 0);
        int l = Nbt.getInt(s, "Length", 0);
        Map<String, Object> paletteMap;
        byte[] blockData;
        Map<String, Object> blocks = Nbt.getCompound(s, "Blocks");
        if (blocks != null && blocks.containsKey("Palette")) {
            paletteMap = Nbt.getCompound(blocks, "Palette");
            blockData = blocks.get("Data") instanceof byte[] b ? b : null;
        } else {
            paletteMap = Nbt.getCompound(s, "Palette");
            blockData = s.get("BlockData") instanceof byte[] b ? b : null;
        }
        if (paletteMap == null || blockData == null || w <= 0 || h <= 0 || l <= 0) {
            throw new IOException("File .schem tidak lengkap");
        }
        int max = 0;
        for (Object v : paletteMap.values()) {
            if (v instanceof Number n) max = Math.max(max, n.intValue());
        }
        String[] palette = new String[max + 1];
        for (Map.Entry<String, Object> e : paletteMap.entrySet()) {
            if (e.getValue() instanceof Number n) palette[n.intValue()] = e.getKey();
        }
        int volume = w * h * l;
        int[] data = new int[volume];
        int pos = 0;
        for (int i = 0; i < volume; i++) {
            int value = 0;
            int shift = 0;
            while (true) {
                if (pos >= blockData.length) throw new IOException("Data blok terpotong");
                int b = blockData[pos++] & 0xFF;
                value |= (b & 0x7F) << shift;
                if ((b & 0x80) == 0) break;
                shift += 7;
                if (shift > 35) throw new IOException("Varint rusak");
            }
            data[i] = value;
        }
        return new Schematic(name, w, h, l, palette, data);
    }

    // ---------------------------------------------------------------- Litematica

    private static Schematic litematic(String name, Map<String, Object> root) throws IOException {
        Map<String, Object> regions = Nbt.getCompound(root, "Regions");
        if (regions == null || regions.isEmpty()) throw new IOException("Litematic tanpa region");

        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        List<Map<String, Object>> list = new ArrayList<>();
        List<int[]> origins = new ArrayList<>();
        for (Object o : regions.values()) {
            if (!(o instanceof Map)) continue;
            @SuppressWarnings("unchecked")
            Map<String, Object> r = (Map<String, Object>) o;
            Map<String, Object> pos = Nbt.getCompound(r, "Position");
            Map<String, Object> size = Nbt.getCompound(r, "Size");
            if (pos == null || size == null) continue;
            int sx = Nbt.getInt(size, "x", 0), sy = Nbt.getInt(size, "y", 0), sz = Nbt.getInt(size, "z", 0);
            int ox = Nbt.getInt(pos, "x", 0) + (sx < 0 ? sx + 1 : 0);
            int oy = Nbt.getInt(pos, "y", 0) + (sy < 0 ? sy + 1 : 0);
            int oz = Nbt.getInt(pos, "z", 0) + (sz < 0 ? sz + 1 : 0);
            int ax = Math.abs(sx), ay = Math.abs(sy), az = Math.abs(sz);
            if (ax == 0 || ay == 0 || az == 0) continue;
            minX = Math.min(minX, ox);
            minY = Math.min(minY, oy);
            minZ = Math.min(minZ, oz);
            maxX = Math.max(maxX, ox + ax - 1);
            maxY = Math.max(maxY, oy + ay - 1);
            maxZ = Math.max(maxZ, oz + az - 1);
            list.add(r);
            origins.add(new int[]{ox, oy, oz, ax, ay, az});
        }
        if (list.isEmpty()) throw new IOException("Litematic kosong");

        int w = maxX - minX + 1, h = maxY - minY + 1, l = maxZ - minZ + 1;
        long vol = (long) w * h * l;
        if (vol > 200_000_000L) throw new IOException("Schematic terlalu besar");
        int[] data = new int[(int) vol];

        List<String> palette = new ArrayList<>();
        Map<String, Integer> index = new HashMap<>();
        palette.add("minecraft:air");
        index.put("minecraft:air", 0);

        for (int ri = 0; ri < list.size(); ri++) {
            Map<String, Object> r = list.get(ri);
            int[] g = origins.get(ri);
            List<Object> pal = Nbt.getList(r, "BlockStatePalette");
            if (pal == null || !(r.get("BlockStates") instanceof long[] bits)) continue;
            int[] map = new int[pal.size()];
            for (int i = 0; i < pal.size(); i++) {
                String st = "minecraft:air";
                if (pal.get(i) instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> e = (Map<String, Object>) pal.get(i);
                    st = stateString(e);
                }
                Integer gi = index.get(st);
                if (gi == null) {
                    gi = palette.size();
                    palette.add(st);
                    index.put(st, gi);
                }
                map[i] = gi;
            }
            int bitsPer = Math.max(2, 32 - Integer.numberOfLeadingZeros(Math.max(1, pal.size() - 1)));
            long mask = (1L << bitsPer) - 1L;
            int ax = g[3], ay = g[4], az = g[5];
            for (int y = 0; y < ay; y++) {
                for (int z = 0; z < az; z++) {
                    for (int x = 0; x < ax; x++) {
                        long li = (long) x + (long) z * ax + (long) y * ax * az;
                        long bitIndex = li * bitsPer;
                        int startLong = (int) (bitIndex >>> 6);
                        int endLong = (int) (((li + 1) * bitsPer - 1) >>> 6);
                        int offset = (int) (bitIndex & 63L);
                        long v;
                        if (startLong >= bits.length) continue;
                        if (startLong == endLong) {
                            v = (bits[startLong] >>> offset) & mask;
                        } else {
                            long hi = endLong < bits.length ? bits[endLong] : 0L;
                            v = ((bits[startLong] >>> offset) | (hi << (64 - offset))) & mask;
                        }
                        if (v >= map.length) continue;
                        int gx = g[0] - minX + x, gy = g[1] - minY + y, gz = g[2] - minZ + z;
                        data[gx + gz * w + gy * w * l] = map[(int) v];
                    }
                }
            }
        }
        return new Schematic(name, w, h, l, palette.toArray(new String[0]), data);
    }

    private static String stateString(Map<String, Object> e) {
        String n = Nbt.getString(e, "Name", "minecraft:air");
        Map<String, Object> props = Nbt.getCompound(e, "Properties");
        if (props == null || props.isEmpty()) return n;
        StringBuilder sb = new StringBuilder(n).append('[');
        boolean first = true;
        for (Map.Entry<String, Object> p : props.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            sb.append(p.getKey()).append('=').append(p.getValue());
        }
        return sb.append(']').toString();
    }

    // ---------------------------------------------------------------- MCEdit lama (.schematic)

    private static Schematic legacy(String name, Map<String, Object> s) throws IOException {
        int w = Nbt.getInt(s, "Width", 0);
        int h = Nbt.getInt(s, "Height", 0);
        int l = Nbt.getInt(s, "Length", 0);
        byte[] blocks = (byte[]) s.get("Blocks");
        byte[] dat = s.get("Data") instanceof byte[] b ? b : new byte[blocks.length];
        byte[] add = s.get("AddBlocks") instanceof byte[] b ? b : null;
        if (w <= 0 || h <= 0 || l <= 0 || blocks.length < w * h * l) {
            throw new IOException("File .schematic tidak lengkap");
        }
        int volume = w * h * l;
        int[] data = new int[volume];
        List<String> palette = new ArrayList<>();
        Map<Integer, Integer> index = new HashMap<>();
        for (int i = 0; i < volume; i++) {
            int id = blocks[i] & 0xFF;
            if (add != null) {
                int nib = (i & 1) == 0 ? (add[i >> 1] & 0x0F) : ((add[i >> 1] >> 4) & 0x0F);
                id |= nib << 8;
            }
            int d = dat[i] & 0x0F;
            int key = (id << 4) | d;
            Integer pi = index.get(key);
            if (pi == null) {
                pi = palette.size();
                palette.add(LegacyBlocks.map(id, d)); // null = tidak dikenal
                index.put(key, pi);
            }
            data[i] = pi;
        }
        return new Schematic(name, w, h, l, palette.toArray(new String[0]), data);
    }
}
