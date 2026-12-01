package com.example.autobuild;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;

/** Semua pengaturan. Disimpan ke config/autobuild.json. */
public final class BuildConfig {
    private BuildConfig() {}

    // ---- Diatur lewat UI ----
    /** Jeda antar pemasangan blok, tick (1..20). Makin kecil makin cepat. */
    public static int placeDelay = 4;
    /** Tambahan jeda acak 0..3 tick supaya tidak terlihat seperti bot. */
    public static boolean jitter = true;
    /** Hancurkan blok yang menghalangi di area bangunan (tanah, batu, pohon). */
    public static boolean clearTerrain = true;
    /** Bangun scaffold (pillar) untuk menjangkau bagian tinggi, lalu hancurkan lagi. */
    public static boolean scaffold = true;
    public static boolean autoEat = true;
    public static boolean safetyStop = true;
    public static int eatBelowFood = 14;
    /** 1..10, makin besar makin halus (dan makin lambat) kameranya. */
    public static int cameraSmooth = 5;
    public static float minHealth = 8.0f;
    public static double hostileRadius = 12.0;

    // ---- Sesi terakhir (supaya bisa dilanjutkan setelah restart) ----
    public static String lastFile = "";
    public static int lastX;
    public static int lastY;
    public static int lastZ;
    public static int lastRotation;
    public static boolean lastMirror;
    public static boolean hasLastPlacement;

    // ---- Dipakai lapisan jalan (disalin dari AutoChop) ----
    public static boolean breakLeaves = false;
    public static boolean hoeForLeaves = false;
    public static boolean productive = true;
    public static int minAxeDurability = 10;
    public static double searchBudgetMs = 2.0;
    public static int maxSearchNodes = 20000;
    public static int replanIntervalTicks = 30;
    public static int stuckTicks = 40;
    public static double stuckMinMove = 0.5;
    public static int maxStuckFails = 6;

    public static float cameraSmoothSeconds() {
        return 0.04f + (cameraSmooth - 1) * 0.04f;
    }

    /** Jeda efektif untuk pemasangan berikutnya (termasuk jitter). */
    public static int nextPlaceDelay() {
        int d = placeDelay;
        if (jitter) d += (int) (Math.random() * 4.0);
        return Math.max(1, d);
    }

    // ---------------------------------------------------------------- simpan / muat

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("autobuild.json");
    }

    public static void load() {
        try {
            Path f = file();
            if (!Files.exists(f)) return;
            JsonObject o = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
            placeDelay = clamp(getInt(o, "placeDelay", placeDelay), 1, 20);
            jitter = getBool(o, "jitter", jitter);
            clearTerrain = getBool(o, "clearTerrain", clearTerrain);
            scaffold = getBool(o, "scaffold", scaffold);
            autoEat = getBool(o, "autoEat", autoEat);
            safetyStop = getBool(o, "safetyStop", safetyStop);
            eatBelowFood = clamp(getInt(o, "eatBelowFood", eatBelowFood), 1, 19);
            cameraSmooth = clamp(getInt(o, "cameraSmooth", cameraSmooth), 1, 10);
            lastFile = o.has("lastFile") ? o.get("lastFile").getAsString() : lastFile;
            hasLastPlacement = getBool(o, "hasLastPlacement", false);
            lastX = getInt(o, "lastX", lastX);
            lastY = getInt(o, "lastY", lastY);
            lastZ = getInt(o, "lastZ", lastZ);
            lastRotation = clamp(getInt(o, "lastRotation", lastRotation), 0, 3);
            lastMirror = getBool(o, "lastMirror", lastMirror);
        } catch (Exception ignored) {
            // file rusak: pakai default
        }
    }

    public static void save() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("placeDelay", placeDelay);
            o.addProperty("jitter", jitter);
            o.addProperty("clearTerrain", clearTerrain);
            o.addProperty("scaffold", scaffold);
            o.addProperty("autoEat", autoEat);
            o.addProperty("safetyStop", safetyStop);
            o.addProperty("eatBelowFood", eatBelowFood);
            o.addProperty("cameraSmooth", cameraSmooth);
            o.addProperty("lastFile", lastFile);
            o.addProperty("hasLastPlacement", hasLastPlacement);
            o.addProperty("lastX", lastX);
            o.addProperty("lastY", lastY);
            o.addProperty("lastZ", lastZ);
            o.addProperty("lastRotation", lastRotation);
            o.addProperty("lastMirror", lastMirror);
            Path f = file();
            Files.createDirectories(f.getParent());
            Files.writeString(f, new GsonBuilder().setPrettyPrinting().create().toJson(o));
        } catch (Exception ignored) {
            // gagal simpan tidak boleh bikin crash
        }
    }

    private static int getInt(JsonObject o, String key, int def) {
        return o.has(key) ? o.get(key).getAsInt() : def;
    }

    private static boolean getBool(JsonObject o, String key, boolean def) {
        return o.has(key) ? o.get(key).getAsBoolean() : def;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
