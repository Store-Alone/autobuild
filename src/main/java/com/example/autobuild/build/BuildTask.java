package com.example.autobuild.build;

import com.example.autobuild.BuildConfig;
import com.example.autobuild.path.NavGrid;
import com.example.autobuild.path.Walker;
import com.example.autobuild.util.BlockBreaker;
import com.example.autobuild.util.InputHelper;
import com.example.autobuild.util.InventoryHelper;
import com.example.autobuild.util.SmoothCamera;
import net.minecraft.block.BlockState;
import net.minecraft.block.FallingBlock;
import net.minecraft.block.enums.SlabType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Eksekutor pembangunan survival yang meniru pemain: berjalan, membidik halus, memegang item yang
 * benar, klik kanan pada sisi blok tetangga. Bagian tinggi dijangkau dengan scaffold (pillar) yang
 * dihancurkan lagi setelah selesai. Blok yang menghalangi dihancurkan dengan alat terbaik.
 */
public final class BuildTask {
    public enum State {
        PLAN("Merencanakan"), WALK("Berjalan"), PLACE("Memasang"), BREAK("Menghancurkan"),
        SCAFFOLD_WALK("Ke titik scaffold"), SCAFFOLD_UP("Naik (scaffold)"),
        SCAFFOLD_CLEAN("Bersihkan scaffold"), FINISHED("Selesai");

        public final String label;

        State(String label) {
            this.label = label;
        }
    }

    private static final int SCAN = 160;
    private static final int EVAL = 40;
    private static final int MAX_CELL_FAILS = 3;
    private static final double PLACE_REACH = 4.3;
    private static final int MAX_SCAFFOLD = 20;
    private static final Set<Item> SCAFFOLD_ITEMS = Set.of(
            Items.DIRT, Items.COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.NETHERRACK);

    private final BuildPlan plan;
    private final Walker walker = new Walker();
    private final LinkedList<Cell> pending = new LinkedList<>();
    private final Set<Long> pendingSolid = new HashSet<>();
    private final Map<Long, Integer> fails = new HashMap<>();
    private final Set<Integer> clearedLayers = new HashSet<>();
    private final int totalSolid;

    private State state = State.PLAN;
    private int stateTicks;
    private boolean done;
    private String endReason;
    private String pauseReason;

    // target saat ini
    private Cell target;
    private boolean breaking;
    private Solver.Cand cand;
    private BlockPos stand;
    private long badFor = Long.MIN_VALUE;
    private final Set<Long> badStands = new HashSet<>();
    private int attempts;
    private int aimTicks;
    private int mismatch;
    private int resolves;
    private int waiting;
    private int cooldown;
    private int breakTicks;
    private int walkFails;

    // scaffold
    private BlockPos scaffoldBase;
    private int scaffoldHeight;
    private boolean session;
    private final List<BlockPos> scaffoldCells = new ArrayList<>();
    private int pPhase;
    private int pPlaced;
    private int pCycle;
    private int pPause;
    private int pBaseY;
    private BlockPos pCell;

    // statistik
    public int placed;
    private final long startMs = System.currentTimeMillis();
    private Map<Item, Integer> lastLack = new LinkedHashMap<>();

    public BuildTask(BuildPlan plan) {
        this.plan = plan;
        for (Cell c : plan.cells) {
            pending.add(c);
            pendingSolid.add(c.pos.asLong());
        }
        this.totalSolid = Math.max(1, plan.cells.size());
    }

    // ---------------------------------------------------------------- info untuk UI

    public State state() { return state; }

    public boolean isDone() { return done; }

    public String endReason() { return endReason; }

    /** Alasan jeda (bahan habis), lalu dikosongkan. */
    public String takePause() {
        String r = pauseReason;
        pauseReason = null;
        return r;
    }

    public double progress() {
        return 1.0 - (double) pendingSolid.size() / totalSolid;
    }

    public int remaining() { return pendingSolid.size(); }

    public int total() { return totalSolid; }

    public long etaSeconds() {
        if (placed < 5) return -1;
        double per = (System.currentTimeMillis() - startMs) / 1000.0 / placed;
        return (long) (per * pendingSolid.size());
    }

    public void start(MinecraftClient mc) {
        walker.stop(mc);
        state = State.PLAN;
        stateTicks = 0;
    }

    public void stop(MinecraftClient mc) {
        walker.stop(mc);
        BlockBreaker.release(mc);
        if (mc.options != null) {
            mc.options.useKey.setPressed(false);
            mc.options.sneakKey.setPressed(false);
        }
    }

    // ---------------------------------------------------------------- tick

    public void tick(MinecraftClient mc) {
        if (done) return;
        ClientPlayerEntity p = mc.player;
        ClientWorld w = mc.world;
        if (p == null || w == null || mc.interactionManager == null) return;
        if (cooldown > 0 && state != State.PLACE) cooldown--;
        stateTicks++;
        switch (state) {
            case PLAN -> tickPlan(mc);
            case WALK -> tickWalk(mc);
            case PLACE -> tickPlace(mc);
            case BREAK -> tickBreak(mc);
            case SCAFFOLD_WALK -> tickScaffoldWalk(mc);
            case SCAFFOLD_UP -> tickScaffoldUp(mc);
            case SCAFFOLD_CLEAN -> tickScaffoldClean(mc);
            default -> { }
        }
    }

    private void enter(State s) {
        state = s;
        stateTicks = 0;
    }

    private void finish(String reason) {
        done = true;
        endReason = reason;
        state = State.FINISHED;
    }

    // ---------------------------------------------------------------- util sel

    private boolean isDone(ClientWorld w, Cell c) {
        BlockState cur = w.getBlockState(c.pos);
        if (c.clear) return cur.isAir() || cur.isReplaceable();
        return Solver.sameKey(cur, c.desired);
    }

    private static boolean canBreak(ClientWorld w, BlockPos pos, BlockState s) {
        if (s.isAir() || s.isReplaceable()) return false;
        if (s.hasBlockEntity()) return false;            // peti, tungku, dll milik player: jangan dihancurkan
        return s.getHardness(w, pos) >= 0.0f;
    }

    private void markFail(Cell c, int n) {
        fails.merge(c.pos.asLong(), n, Integer::sum);
    }

    private boolean failed(Cell c) {
        return fails.getOrDefault(c.pos.asLong(), 0) >= MAX_CELL_FAILS;
    }

    private void removeDone(ClientWorld w) {
        int seen = 0;
        Iterator<Cell> it = pending.iterator();
        while (it.hasNext() && seen < SCAN) {
            Cell c = it.next();
            if (isDone(w, c)) {
                it.remove();
                if (!c.clear) pendingSolid.remove(c.pos.asLong());
            } else {
                seen++;
            }
        }
    }

    /** Saat lapisan terendah dimulai: tambahkan sel bersihkan untuk tanah/batu yang masuk ke volume bangunan. */
    private void ensureClear(ClientWorld w) {
        if (!BuildConfig.clearTerrain) return;
        Cell first = null;
        for (Cell c : pending) {
            if (!c.clear) {
                first = c;
                break;
            }
        }
        if (first == null) return;
        int y = first.pos.getY();
        if (!clearedLayers.add(y)) return;
        List<Cell> add = new ArrayList<>();
        for (int x = plan.minX(); x <= plan.maxX(); x++) {
            for (int z = plan.minZ(); z <= plan.maxZ(); z++) {
                BlockPos pos = new BlockPos(x, y, z);
                if (pendingSolid.contains(pos.asLong())) continue;
                BlockState s = w.getBlockState(pos);
                if (canBreak(w, pos, s)) {
                    add.add(new Cell(pos, net.minecraft.block.Blocks.AIR.getDefaultState(), null, 0, -1, true));
                }
            }
        }
        if (!add.isEmpty()) pending.addAll(0, add);
    }

    // ---------------------------------------------------------------- PLAN

    private enum Act { NONE, PLACE, BREAK }

    private int deferred;

    private Act classify(ClientWorld w, ClientPlayerEntity p, Cell c, BlockState cur, Map<Item, Integer> lack) {
        if (c.clear) {
            if (canBreak(w, c.pos, cur)) return Act.BREAK;
            return Act.NONE;
        }
        boolean slabComplete = c.desired.contains(Properties.SLAB_TYPE)
                && c.desired.get(Properties.SLAB_TYPE) == SlabType.DOUBLE
                && cur.getBlock() == c.desired.getBlock()
                && cur.contains(Properties.SLAB_TYPE)
                && cur.get(Properties.SLAB_TYPE) != SlabType.DOUBLE;
        if (!slabComplete && !cur.isAir() && !cur.isReplaceable()) {
            if (canBreak(w, c.pos, cur)) return Act.BREAK;
            markFail(c, MAX_CELL_FAILS);
            return Act.NONE;
        }
        if (InventoryHelper.countItem(p.getInventory(), c.item) < 1) {
            lack.merge(c.item, c.need, Integer::sum);
            return Act.NONE;
        }
        if (!slabComplete && !Solver.hasSupport(w, c.pos)) {
            deferred++;
            return Act.NONE;
        }
        if (c.desired.getBlock() instanceof FallingBlock) {
            BlockState below = w.getBlockState(c.pos.down());
            if (below.isAir() || below.isReplaceable()) {
                deferred++;
                return Act.NONE;
            }
        }
        return Act.PLACE;
    }

    private void tickPlan(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        ClientWorld w = mc.world;
        InputHelper.releaseMovement(mc);
        BlockBreaker.release(mc);
        mc.options.useKey.setPressed(false);
        walker.stop(mc);

        removeDone(w);
        if (pendingSolid.isEmpty()) {
            boolean anyClear = false;
            for (Cell c : pending) {
                if (c.clear) {
                    anyClear = true;
                    break;
                }
            }
            if (session) {
                enter(State.SCAFFOLD_CLEAN);
                return;
            }
            if (!anyClear || !BuildConfig.clearTerrain) {
                finish("Selesai: " + placed + " blok dipasang");
                return;
            }
        }
        ensureClear(w);

        Map<Item, Integer> lack = new LinkedHashMap<>();
        deferred = 0;
        List<Cell> actionable = new ArrayList<>();
        List<Act> acts = new ArrayList<>();
        int seen = 0;
        for (Cell c : pending) {
            if (seen++ >= SCAN || actionable.size() >= EVAL) break;
            if (failed(c)) continue;
            BlockState cur = w.getBlockState(c.pos);
            Act a = classify(w, p, c, cur, lack);
            if (a == Act.NONE) continue;
            actionable.add(c);
            acts.add(a);
        }
        lastLack = lack;

        Vec3d eye = p.getEyePos();
        // 1) yang bisa dikerjakan dari posisi sekarang
        for (int i = 0; i < actionable.size(); i++) {
            Cell c = actionable.get(i);
            BlockState cur = w.getBlockState(c.pos);
            if (acts.get(i) == Act.BREAK) {
                Vec3d aim = Solver.solveBreak(w, p, eye, c.pos, 4.4);
                if (aim != null) {
                    beginTarget(c, true, null, null);
                    enter(State.BREAK);
                    return;
                }
            } else if (!p.getBoundingBox().intersects(new Box(c.pos))) {
                Solver.Cand k = Solver.solvePlace(w, p, eye, c, cur, PLACE_REACH);
                if (k != null) {
                    beginTarget(c, false, k, null);
                    enter(State.PLACE);
                    return;
                }
            }
        }

        // sedang di atas scaffold: jangan turun; kalau tidak ada lagi yang terjangkau, bersihkan scaffold
        if (session) {
            enter(State.SCAFFOLD_CLEAN);
            return;
        }

        // 2) cari posisi berdiri lalu jalan
        int tried = 0;
        for (int i = 0; i < actionable.size() && tried < 4; i++) {
            Cell c = actionable.get(i);
            tried++;
            BlockState cur = w.getBlockState(c.pos);
            boolean brk = acts.get(i) == Act.BREAK;
            if (badFor != c.pos.asLong()) {
                badStands.clear();
                badFor = c.pos.asLong();
            }
            BlockPos st = Solver.solveStand(w, p, c, cur, brk, pendingSolid, badStands);
            if (st != null) {
                beginTarget(c, brk, null, st);
                Set<Long> goals = new HashSet<>();
                goals.add(st.asLong());
                walker.begin(goals, Vec3d.ofCenter(st), 0.0);
                walkFails = 0;
                enter(State.WALK);
                return;
            }
        }
        // 3) tidak ada posisi berdiri: coba scaffold untuk sel pertama, atau tandai gagal
        if (!actionable.isEmpty()) {
            Cell c = actionable.get(0);
            if (BuildConfig.scaffold && startScaffold(mc, c)) return;
            markFail(c, 1);
            return;
        }

        // 4) tidak ada yang bisa dikerjakan
        if (!lack.isEmpty()) {
            pauseReason = "Bahan kurang: " + lackText(lack) + ". Isi inventory lalu lanjutkan.";
            return;
        }
        if (deferred > 0 && countFailed() == 0) {
            finish("Selesai sebagian: " + deferred + " blok tidak punya tempat menempel (melayang di schematic)");
            return;
        }
        finish("Selesai: " + placed + " blok dipasang, " + (pendingSolid.size()) + " blok gagal/terlewat");
    }

    private int countFailed() {
        int n = 0;
        for (Cell c : pending) {
            if (failed(c)) n++;
        }
        return n;
    }

    private String lackText(Map<Item, Integer> lack) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        for (Map.Entry<Item, Integer> e : lack.entrySet()) {
            if (i++ >= 3) {
                sb.append(" dll");
                break;
            }
            if (sb.length() > 0) sb.append(", ");
            sb.append(e.getValue()).append("x ").append(new ItemStack(e.getKey()).getName().getString());
        }
        return sb.toString();
    }

    public Map<Item, Integer> lastLack() { return lastLack; }

    private void beginTarget(Cell c, boolean brk, Solver.Cand k, BlockPos st) {
        target = c;
        breaking = brk;
        cand = k;
        stand = st;
        attempts = 0;
        aimTicks = 0;
        mismatch = 0;
        resolves = 0;
        waiting = 0;
        breakTicks = 0;
    }

    private void toPlan() {
        enter(State.PLAN);
    }

    // ---------------------------------------------------------------- WALK

    private void tickWalk(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        ClientWorld w = mc.world;
        if (target == null || isDone(w, target)) {
            walker.stop(mc);
            toPlan();
            return;
        }
        if (stateTicks > 700) {
            walker.stop(mc);
            markFail(target, 1);
            toPlan();
            return;
        }
        Walker.Status s = walker.tick(mc, false);
        if (s == Walker.Status.ARRIVED) {
            walker.stop(mc);
            BlockState cur = w.getBlockState(target.pos);
            if (breaking) {
                enter(State.BREAK);
            } else {
                Solver.Cand k = Solver.solvePlace(w, p, p.getEyePos(), target, cur, 4.4);
                if (k == null) {
                    if (stand != null) badStands.add(stand.asLong());
                    markFail(target, 0);
                    toPlan();
                } else {
                    cand = k;
                    enter(State.PLACE);
                }
            }
        } else if (s == Walker.Status.FAILED) {
            walker.stop(mc);
            if (stand != null) badStands.add(stand.asLong());
            if (++walkFails >= 3) {
                markFail(target, 1);
                walkFails = 0;
            }
            toPlan();
        }
    }

    // ---------------------------------------------------------------- PLACE

    private void onPlaced() {
        placed++;
        fails.remove(target.pos.asLong());
        mc().options.useKey.setPressed(false);
        toPlan();
    }

    private static MinecraftClient mc() {
        return MinecraftClient.getInstance();
    }

    private void tickPlace(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        ClientWorld w = mc.world;
        InputHelper.releaseMovement(mc);
        BlockBreaker.release(mc);
        if (target == null || cand == null) {
            toPlan();
            return;
        }
        BlockPos tp = target.pos;
        if (isDone(w, target)) {
            onPlaced();
            return;
        }
        if (waiting > 0) {
            waiting--;
            if (waiting == 0 && ++attempts >= 4) {
                markFail(target, 1);
                toPlan();
            }
            return;
        }
        if (stateTicks > 400) {
            markFail(target, 1);
            toPlan();
            return;
        }
        BlockState cur = w.getBlockState(tp);
        if (!cur.isAir() && !cur.isReplaceable() && !Solver.sameKey(cur, target.desired)
                && !(cur.getBlock() == target.desired.getBlock() && cur.contains(Properties.SLAB_TYPE))) {
            toPlan(); // ada blok lain yang menghalangi: rencanakan ulang (hancurkan dulu)
            return;
        }
        if (p.getBoundingBox().intersects(new Box(tp))) {
            toPlan(); // player berdiri di tempat blok akan dipasang
            return;
        }

        // pegang item yang benar
        ItemStack held = p.getMainHandStack();
        if (!held.isOf(target.item)) {
            int slot = InventoryHelper.findItemSlot(p.getInventory(), target.item);
            if (slot < 0) {
                toPlan();
                return;
            }
            InventoryHelper.moveToHotbar(mc, p, slot);
            return;
        }

        mc.options.sneakKey.setPressed(cand.sneak());
        SmoothCamera.aimAt(p, cand.hit());

        HitResult hr = mc.crosshairTarget;
        if (!(hr instanceof BlockHitResult bhr) || hr.getType() != HitResult.Type.BLOCK
                || !bhr.getBlockPos().equals(cand.support()) || bhr.getSide() != cand.face()) {
            if (++aimTicks > 50) resolveAgain(mc);
            return;
        }
        aimTicks = 0;

        BlockState got = null;
        try {
            ItemPlacementContext ctx = new ItemPlacementContext(p, Hand.MAIN_HAND, held, bhr);
            if (ctx.getBlockPos().equals(tp) && ctx.canPlace()) {
                got = target.desired.getBlock().getPlacementState(ctx);
            }
        } catch (Throwable ignored) {
            got = null;
        }
        if (got == null || !Solver.sameKey(got, Solver.wanted(target, cur))) {
            if (++mismatch > 10) resolveAgain(mc);
            return;
        }
        mismatch = 0;

        if (cooldown > 0) {
            cooldown--;
            return;
        }
        mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, bhr);
        p.swingHand(Hand.MAIN_HAND);
        cooldown = BuildConfig.nextPlaceDelay();
        waiting = 5;
    }

    /** Titik bidik tidak cocok dari posisi nyata: hitung ulang dari sini, atau cari posisi lain. */
    private void resolveAgain(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        ClientWorld w = mc.world;
        aimTicks = 0;
        mismatch = 0;
        mc.options.sneakKey.setPressed(false);
        if (++resolves <= 2) {
            Solver.Cand k = Solver.solvePlace(w, p, p.getEyePos(), target, w.getBlockState(target.pos), 4.4);
            if (k != null) {
                cand = k;
                return;
            }
        }
        badStands.add(p.getBlockPos().asLong());
        badFor = target.pos.asLong();
        markFail(target, 0);
        if (resolves > 4) markFail(target, 1);
        toPlan();
    }

    // ---------------------------------------------------------------- BREAK

    private void tickBreak(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        ClientWorld w = mc.world;
        InputHelper.releaseMovement(mc);
        mc.options.useKey.setPressed(false);
        if (target == null) {
            toPlan();
            return;
        }
        BlockPos tp = target.pos;
        BlockState cur = w.getBlockState(tp);
        if (cur.isAir() || cur.isReplaceable()) {
            BlockBreaker.release(mc);
            toPlan();
            return;
        }
        if (!canBreak(w, tp, cur) || ++breakTicks > 400) {
            BlockBreaker.release(mc);
            markFail(target, 1);
            toPlan();
            return;
        }
        Vec3d aim = Solver.solveBreak(w, p, p.getEyePos(), tp, 4.5);
        if (aim == null) {
            BlockBreaker.release(mc);
            toPlan(); // tidak terlihat/terjangkau dari sini: cari posisi berdiri
            return;
        }
        PlayerInventory inv = p.getInventory();
        int slot = InventoryHelper.bestToolSlot(inv, cur);
        if (slot >= 0 && InventoryHelper.miningSpeed(p.getMainHandStack(), cur)
                < inv.getStack(slot).getMiningSpeedMultiplier(cur) - 0.01f) {
            BlockBreaker.release(mc);
            InventoryHelper.moveToHotbar(mc, p, slot);
            return;
        }
        BlockBreaker.work(mc, p, tp, 3.0f);
    }

    // ---------------------------------------------------------------- SCAFFOLD

    private int scaffoldSlot(PlayerInventory inv) {
        int best = -1;
        int bestCount = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty() || !SCAFFOLD_ITEMS.contains(s.getItem())) continue;
            if (s.getCount() > bestCount) {
                bestCount = s.getCount();
                best = i;
            }
        }
        return best;
    }

    private boolean startScaffold(MinecraftClient mc, Cell c) {
        ClientPlayerEntity p = mc.player;
        ClientWorld w = mc.world;
        if (scaffoldSlot(p.getInventory()) < 0) return false;
        BlockPos tp = c.pos;
        NavGrid grid = new NavGrid(w, false);
        BlockPos bestBase = null;
        int bestH = 0;
        double bestScore = Double.MAX_VALUE;
        for (int r = 1; r <= 3; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) != r && Math.abs(dz) != r) continue;
                    for (int y = tp.getY() - 1; y >= tp.getY() - MAX_SCAFFOLD - 1; y--) {
                        BlockPos base = new BlockPos(tp.getX() + dx, y, tp.getZ() + dz);
                        if (!grid.valid(base)) continue;
                        int h = (tp.getY() - 1) - y;
                        if (h < 1) continue;
                        if (h > MAX_SCAFFOLD) break;
                        boolean ok = true;
                        for (int k = 0; k <= h + 2 && ok; k++) {
                            BlockPos cc = base.up(k);
                            if (pendingSolid.contains(cc.asLong())) ok = false;
                            else if (k >= 1 && !grid.passable(cc)) ok = false;
                        }
                        if (ok) {
                            double score = base.getSquaredDistance(p.getBlockPos()) * 0.2 + h * 3 + r;
                            if (score < bestScore) {
                                bestScore = score;
                                bestBase = base;
                                bestH = h;
                            }
                        }
                        break;
                    }
                }
            }
        }
        if (bestBase == null) return false;
        scaffoldBase = bestBase;
        scaffoldHeight = bestH;
        scaffoldCells.clear();
        pPlaced = 0;
        pPhase = 0;
        Set<Long> goals = new HashSet<>();
        goals.add(bestBase.asLong());
        walker.begin(goals, Vec3d.ofCenter(bestBase), 0.0);
        enter(State.SCAFFOLD_WALK);
        return true;
    }

    private void tickScaffoldWalk(MinecraftClient mc) {
        if (stateTicks > 700) {
            walker.stop(mc);
            toPlan();
            return;
        }
        Walker.Status s = walker.tick(mc, false);
        if (s == Walker.Status.ARRIVED) {
            walker.stop(mc);
            pPlaced = 0;
            pPhase = 0;
            pCycle = 0;
            enter(State.SCAFFOLD_UP);
        } else if (s == Walker.Status.FAILED) {
            walker.stop(mc);
            toPlan();
        }
    }

    /** Lompat sambil klik kanan di puncak lompatan, sampai setinggi scaffoldHeight. */
    private void tickScaffoldUp(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        ClientWorld w = mc.world;
        GameOptions o = mc.options;
        BlockBreaker.release(mc);
        InputHelper.releaseMovement(mc);
        if (++pCycle > 60 || p.isTouchingWater() || p.isInLava()) {
            o.useKey.setPressed(false);
            session = !scaffoldCells.isEmpty();
            toPlan();
            return;
        }
        if (!SCAFFOLD_ITEMS.contains(p.getMainHandStack().getItem())) {
            o.useKey.setPressed(false);
            int slot = scaffoldSlot(p.getInventory());
            if (slot < 0) {
                session = !scaffoldCells.isEmpty();
                toPlan();
                return;
            }
            InventoryHelper.moveToHotbar(mc, p, slot);
            return;
        }
        SmoothCamera.aim(p, Float.NaN, 86.0f);

        if (pPhase == 0) {
            o.useKey.setPressed(false);
            if (!p.isOnGround() || p.getPitch() < 70.0f) return;
            BlockPos f = p.getBlockPos();
            BlockPos head = f.up(2);
            if (!w.getBlockState(head).getCollisionShape(w, head).isEmpty()) {
                session = !scaffoldCells.isEmpty();
                if (target != null) markFail(target, 1);
                toPlan();
                return;
            }
            pBaseY = f.getY();
            pCell = f;
            o.jumpKey.setPressed(true);
            pPhase = 1;
            return;
        }
        if (pPhase == 1) {
            BlockState st = w.getBlockState(pCell);
            if (!st.isAir() && !st.isReplaceable()) {
                o.useKey.setPressed(false);
                scaffoldCells.add(pCell);
                pPlaced++;
                pCycle = 0;
                pPause = 1 + ThreadLocalRandom.current().nextInt(4);
                pPhase = 2;
                return;
            }
            o.useKey.setPressed(p.getY() >= pBaseY + 1.0 - 0.02);
            return;
        }
        o.useKey.setPressed(false);
        if (!p.isOnGround()) return;
        if (pPause-- > 0) return;
        if (pPlaced >= scaffoldHeight) {
            session = true;
            toPlan();
            return;
        }
        pPhase = 0;
        pCycle = 0;
    }

    /** Hancurkan scaffold dari atas ke bawah (yang sedang diinjak dulu). */
    private void tickScaffoldClean(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        ClientWorld w = mc.world;
        InputHelper.releaseMovement(mc);
        mc.options.useKey.setPressed(false);
        scaffoldCells.removeIf(c -> w.getBlockState(c).isAir());
        if (scaffoldCells.isEmpty() || stateTicks > 1500) {
            BlockBreaker.release(mc);
            scaffoldCells.clear();
            session = false;
            toPlan();
            return;
        }
        if (!p.isOnGround()) {
            BlockBreaker.release(mc);
            return;
        }
        BlockPos top = null;
        for (BlockPos c : scaffoldCells) {
            if (top == null || c.getY() > top.getY()) top = c;
        }
        if (p.getEyePos().distanceTo(Vec3d.ofCenter(top)) > 4.2) {
            abandonScaffold(mc);
            return;
        }
        BlockState st = w.getBlockState(top);
        PlayerInventory inv = p.getInventory();
        int slot = InventoryHelper.bestToolSlot(inv, st);
        if (slot >= 0 && InventoryHelper.miningSpeed(p.getMainHandStack(), st)
                < inv.getStack(slot).getMiningSpeedMultiplier(st) - 0.01f) {
            BlockBreaker.release(mc);
            InventoryHelper.moveToHotbar(mc, p, slot);
            return;
        }
        BlockBreaker.work(mc, p, top, 6.0f);
    }

    private void abandonScaffold(MinecraftClient mc) {
        BlockBreaker.release(mc);
        scaffoldCells.clear(); // tidak terjangkau: sisanya dibiarkan
        session = false;
        toPlan();
    }
}
