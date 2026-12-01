package com.example.autobuild.path;

import com.example.autobuild.BuildConfig;
import com.example.autobuild.util.InputHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/** Gabungan search A* bertahap + follower + replan berkala + deteksi nyangkut. */
public final class Walker {
    public enum Status { SEARCHING, WALKING, ARRIVED, FAILED }

    private final PathFollower follower = new PathFollower();

    private Set<Long> goals;
    private Vec3d aim = Vec3d.ZERO;
    private double aimRadius;

    private PathFinder search;
    /** Sel tempat player nyangkut berulang: dihindari saat mencari jalur baru. */
    private final Set<Long> avoid = new HashSet<>();
    private int wiggleTicks;
    private int wiggleSide;
    /** false = tahap 1 (jalur TANPA merusak daun), true = tahap 2 (boleh lewat daun). */
    private boolean leafPhase;
    private int replanTimer;
    private int stuckTimer;
    private int stuckFails;
    private Vec3d stuckRef;

    public void begin(Set<Long> goals, Vec3d aim, double aimRadius) {
        this.goals = goals;
        this.aim = aim;
        this.aimRadius = aimRadius;
        this.search = null;
        this.follower.clear();
        this.replanTimer = 0;
        this.stuckTimer = 0;
        this.stuckFails = 0;
        this.stuckRef = null;
        this.avoid.clear();
        this.wiggleTicks = 0;
    }

    public void stop(MinecraftClient mc) {
        wiggleTicks = 0;
        search = null;
        goals = null;
        follower.clear();
        InputHelper.releaseMovement(mc);
    }

    private void startSearch(ClientWorld w, BlockPos feet) {
        // Tahap 1: daun dianggap dinding -> cepat dan tidak merusak daun. Tahap 2 hanya kalau tahap 1 gagal.
        leafPhase = false;
        int nodes = BuildConfig.breakLeaves
                ? Math.min(6000, BuildConfig.maxSearchNodes)
                : BuildConfig.maxSearchNodes;
        search = new PathFinder(new NavGrid(w, false, avoid), feet, goals, aim, aimRadius, nodes);
        replanTimer = 0;
    }

    public boolean isClearing() { return follower.isClearing(); }

    public Status tick(MinecraftClient mc) {
        return tick(mc, false);
    }

    /**
     * keepLook = true: kamera TIDAK diputar ke arah jalan (dipakai bot untuk terus membidik/menebang),
     * badan bergerak dengan tombol maju/mundur/geser sesuai arah jalur.
     */
    public Status tick(MinecraftClient mc, boolean keepLook) {
        ClientPlayerEntity p = mc.player;
        ClientWorld w = mc.world;
        if (p == null || w == null || goals == null || goals.isEmpty()) {
            return Status.FAILED;
        }

        BlockPos feet = p.getBlockPos();
        if (goals.contains(feet.asLong()) && (p.isOnGround() || p.isTouchingWater())) {
            InputHelper.releaseMovement(mc);
            return Status.ARRIVED;
        }

        NavGrid grid = new NavGrid(w);

        if (search == null && !follower.hasPath()) {
            startSearch(w, feet);
        }

        if (search != null) {
            long budget = (long) (BuildConfig.searchBudgetMs * 1_000_000.0);
            PathFinder.Status s = search.step(budget);
            if (s == PathFinder.Status.FOUND) {
                follower.setPath(search.result(), feet);
                search = null;
                replanTimer = 0;
            } else if (s == PathFinder.Status.FAILED) {
                if (!leafPhase && BuildConfig.breakLeaves) {
                    // tidak ada jalur bebas daun: coba lagi dengan daun boleh dihancurkan
                    leafPhase = true;
                    search = new PathFinder(new NavGrid(w, true, avoid), feet, goals, aim, aimRadius,
                            BuildConfig.maxSearchNodes);
                } else {
                    search = null;
                    if (!follower.hasPath()) {
                        InputHelper.releaseMovement(mc);
                        return Status.FAILED;
                    }
                }
            }
        }

        replanTimer++;
        if (search == null && follower.hasPath()
                && (replanTimer >= BuildConfig.replanIntervalTicks || follower.nextBlocked(grid))) {
            startSearch(w, feet);
        }

        if (follower.hasPath()) {
            if (follower.isFinished()) {
                follower.clear();
                InputHelper.releaseMovement(mc);
                if (search == null) startSearch(w, feet);
            } else {
                follower.tick(mc, p, keepLook);
            }
        } else {
            InputHelper.releaseMovement(mc);
        }

        // pemulihan nyangkut: mundur + lompat, lalu geser sambil lompat (melepas dari sudut/tepi)
        if (wiggleTicks > 0 && !follower.isClearing()) {
            wiggleTicks--;
            GameOptions o = mc.options;
            boolean first = wiggleTicks > 9;
            o.forwardKey.setPressed(!first);
            o.backKey.setPressed(first);
            o.leftKey.setPressed(!first && wiggleSide < 0);
            o.rightKey.setPressed(!first && wiggleSide > 0);
            o.jumpKey.setPressed(p.isOnGround() && (wiggleTicks == 12 || wiggleTicks == 6 || wiggleTicks == 1));
            o.sprintKey.setPressed(false);
            return Status.WALKING;
        }

        // sedang menghancurkan daun penghalang: bukan nyangkut
        if (follower.isClearing()) {
            stuckTimer = 0;
            stuckRef = null;
            return Status.WALKING;
        }

        // Deteksi nyangkut: < 0,5 block dalam 3 detik
        if (++stuckTimer >= BuildConfig.stuckTicks) {
            Vec3d pos = new Vec3d(p.getX(), p.getY(), p.getZ());
            if (stuckRef != null && pos.distanceTo(stuckRef) < BuildConfig.stuckMinMove) {
                if (++stuckFails >= BuildConfig.maxStuckFails) {
                    InputHelper.releaseMovement(mc);
                    return Status.FAILED;
                }
                BlockPos stuckAt = follower.current();
                if (stuckFails >= 2 && stuckAt != null) avoid.add(stuckAt.asLong()); // cari jalur lain
                wiggleTicks = 16;
                wiggleSide = ThreadLocalRandom.current().nextBoolean() ? 1 : -1;
                startSearch(w, feet);
            }
            stuckRef = pos;
            stuckTimer = 0;
        }

        return follower.hasPath() ? Status.WALKING : Status.SEARCHING;
    }
}
