package com.example.autobuild;

import com.example.autobuild.build.BuildPlan;
import com.example.autobuild.build.BuildTask;
import com.example.autobuild.safety.AutoEat;
import com.example.autobuild.safety.BuildSafety;
import com.example.autobuild.schematic.Schematic;
import com.example.autobuild.schematic.SchematicLoader;
import com.example.autobuild.util.BlockBreaker;
import com.example.autobuild.util.InputHelper;
import com.example.autobuild.util.SmoothCamera;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.nio.file.Path;

/** Pengendali utama: schematic terpilih, penempatan, dan siklus start / jeda / lanjut / stop. */
public final class BuildBot {
    public static final BuildBot INSTANCE = new BuildBot();

    private final BuildSafety safety = new BuildSafety();
    private final AutoEat eat = new AutoEat();

    private Schematic schematic;
    private BuildPlan plan;
    private BuildTask task;
    private boolean enabled;
    private boolean paused;
    private String pauseMessage = "";
    private long ticks;

    private BuildBot() {}

    public boolean isEnabled() { return enabled; }

    public boolean isPaused() { return enabled && paused; }

    public Schematic schematic() { return schematic; }

    public BuildPlan plan() { return plan; }

    public BuildTask task() { return task; }

    public String pauseMessage() { return pauseMessage; }

    public String status() {
        if (!enabled || task == null) return "Siap";
        if (paused) return "Dijeda";
        return task.state().label;
    }

    // ---------------------------------------------------------------- schematic & penempatan

    public void loadSchematic(Path file) throws IOException {
        Schematic s = SchematicLoader.load(file);
        this.schematic = s;
        this.plan = null;
        BuildConfig.lastFile = file.getFileName().toString();
    }

    public void setPlacement(BlockPos origin, int rotation, boolean mirror) {
        if (schematic == null) return;
        this.plan = new BuildPlan(schematic, origin, rotation, mirror);
        BuildConfig.lastX = origin.getX();
        BuildConfig.lastY = origin.getY();
        BuildConfig.lastZ = origin.getZ();
        BuildConfig.lastRotation = rotation;
        BuildConfig.lastMirror = mirror;
        BuildConfig.hasLastPlacement = true;
    }

    // ---------------------------------------------------------------- kontrol

    public void start(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null || enabled) return;
        if (plan == null) {
            say(mc, "Pilih schematic dan atur penempatan dulu (tekan B)");
            return;
        }
        safety.reset(p);
        String problem = safety.check(mc, p, mc.world);
        if (problem != null) {
            say(mc, "Tidak bisa mulai: " + problem);
            return;
        }
        eat.reset(mc);
        SmoothCamera.release();
        task = new BuildTask(plan);
        task.start(mc);
        enabled = true;
        paused = false;
        ticks = 0;
        BuildConfig.save();
        say(mc, "Mulai membangun " + plan.schem.name + " (" + plan.cells.size() + " blok)");
    }

    public void pause(MinecraftClient mc, String why) {
        if (!enabled || paused) return;
        paused = true;
        pauseMessage = why == null ? "" : why;
        if (task != null) task.stop(mc);
        eat.reset(mc);
        InputHelper.releaseAll(mc);
        SmoothCamera.release();
        say(mc, "Dijeda" + (pauseMessage.isEmpty() ? "" : ": " + pauseMessage));
    }

    public void resume(MinecraftClient mc) {
        if (!enabled || !paused) return;
        paused = false;
        pauseMessage = "";
        if (task != null) task.start(mc);
        safety.reset(mc.player);
        say(mc, "Dilanjutkan");
    }

    public void togglePause(MinecraftClient mc) {
        if (!enabled) return;
        if (paused) resume(mc);
        else pause(mc, "Dijeda manual");
    }

    public void panic(MinecraftClient mc) {
        stop(mc, "PANIC", true);
    }

    public void stop(MinecraftClient mc, String reason, boolean notify) {
        boolean wasActive = enabled || task != null;
        enabled = false;
        paused = false;
        if (task != null) {
            task.stop(mc);
        }
        int placed = task != null ? task.placed : 0;
        task = null;
        eat.reset(mc);
        InputHelper.releaseAll(mc);
        BlockBreaker.release(mc);
        SmoothCamera.release();
        if (notify && wasActive) say(mc, "Berhenti: " + reason + " | " + placed + " blok dipasang");
    }

    public void tick(MinecraftClient mc) {
        if (!enabled) return;
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null) {
            stop(mc, "Tidak ada dunia", false);
            return;
        }
        if (mc.currentScreen != null || paused) {
            InputHelper.releaseAll(mc);
            return;
        }
        ticks++;

        String problem = safety.check(mc, p, mc.world);
        if (problem != null) {
            pause(mc, problem);
            return;
        }
        if (eat.tick(mc, p)) {
            BlockBreaker.release(mc);
            return;
        }

        task.tick(mc);

        String pr = task.takePause();
        if (pr != null) {
            pause(mc, pr);
            return;
        }
        if (task.isDone()) {
            stop(mc, task.endReason() == null ? "Selesai" : task.endReason(), true);
            return;
        }
        if (ticks % 10 == 0 && mc.inGameHud != null) {
            long eta = task.etaSeconds();
            String e = eta < 0 ? "" : String.format(" | sisa %d:%02d", eta / 60, eta % 60);
            mc.inGameHud.setOverlayMessage(Text.literal(String.format("Membangun %d%% (%d/%d) | %s%s",
                    (int) (task.progress() * 100), task.total() - task.remaining(), task.total(),
                    task.state().label, e)), false);
        }
    }

    private static void say(MinecraftClient mc, String msg) {
        if (mc.player != null) {
            mc.player.sendMessage(Text.literal("[AutoBuild] " + msg), false);
        }
    }
}
