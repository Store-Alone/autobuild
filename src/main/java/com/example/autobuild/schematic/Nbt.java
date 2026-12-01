package com.example.autobuild.schematic;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Pembaca NBT mandiri (tidak bergantung API Minecraft yang sering berubah).
 * Compound -> Map, list -> List, array -> byte[]/int[]/long[], angka -> Byte/Short/Integer/Long/Float/Double.
 */
public final class Nbt {
    private Nbt() {}

    public static Map<String, Object> read(Path path) throws IOException {
        byte[] raw = Files.readAllBytes(path);
        InputStream in = new ByteArrayInputStream(raw);
        if (raw.length > 2 && (raw[0] & 0xFF) == 0x1F && (raw[1] & 0xFF) == 0x8B) {
            in = new GZIPInputStream(in);
        }
        try (DataInputStream d = new DataInputStream(new BufferedInputStream(in))) {
            int type = d.readUnsignedByte();
            if (type != 10) throw new IOException("Bukan file NBT (root bukan compound)");
            d.readUTF();
            return readCompound(d, 0);
        }
    }

    private static Map<String, Object> readCompound(DataInputStream d, int depth) throws IOException {
        Map<String, Object> m = new HashMap<>();
        while (true) {
            int type = d.readUnsignedByte();
            if (type == 0) break;
            String name = d.readUTF();
            m.put(name, readPayload(d, type, depth + 1));
        }
        return m;
    }

    private static Object readPayload(DataInputStream d, int type, int depth) throws IOException {
        if (depth > 512) throw new IOException("NBT terlalu dalam");
        switch (type) {
            case 1: return d.readByte();
            case 2: return d.readShort();
            case 3: return d.readInt();
            case 4: return d.readLong();
            case 5: return d.readFloat();
            case 6: return d.readDouble();
            case 7: {
                int n = d.readInt();
                byte[] b = new byte[n];
                d.readFully(b);
                return b;
            }
            case 8: return d.readUTF();
            case 9: {
                int t = d.readUnsignedByte();
                int n = d.readInt();
                List<Object> l = new ArrayList<>(Math.max(0, Math.min(n, 65536)));
                for (int i = 0; i < n; i++) l.add(readPayload(d, t, depth + 1));
                return l;
            }
            case 10: return readCompound(d, depth);
            case 11: {
                int n = d.readInt();
                int[] a = new int[n];
                for (int i = 0; i < n; i++) a[i] = d.readInt();
                return a;
            }
            case 12: {
                int n = d.readInt();
                long[] a = new long[n];
                for (int i = 0; i < n; i++) a[i] = d.readLong();
                return a;
            }
            default:
                throw new IOException("Tipe NBT tidak dikenal: " + type);
        }
    }

    // ---------------------------------------------------------------- helper akses

    public static int getInt(Map<String, Object> m, String key, int def) {
        Object o = m.get(key);
        return o instanceof Number n ? n.intValue() : def;
    }

    public static String getString(Map<String, Object> m, String key, String def) {
        Object o = m.get(key);
        return o instanceof String s ? s : def;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> getCompound(Map<String, Object> m, String key) {
        Object o = m.get(key);
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    @SuppressWarnings("unchecked")
    public static List<Object> getList(Map<String, Object> m, String key) {
        Object o = m.get(key);
        return o instanceof List ? (List<Object>) o : null;
    }
}
