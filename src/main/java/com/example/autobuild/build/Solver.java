package com.example.autobuild.build;

import com.example.autobuild.path.NavGrid;
import net.minecraft.block.BlockState;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import net.minecraft.block.enums.SlabType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Mencari cara memasang satu blok seperti pemain: blok mana yang diklik, di sisi mana, di titik mana,
 * dan dari posisi berdiri mana, sehingga state hasil pemasangan (arah, setengah atas/bawah, dll)
 * sama dengan schematic. Hasil simulasi memakai logika pemasangan asli game (getPlacementState).
 */
public final class Solver {
    private Solver() {}

    /** support = blok yang diklik, face = sisi yang diklik, hit = titik bidik. */
    public record Cand(BlockPos support, Direction face, Vec3d hit, boolean sneak) {}

    /** Sifat yang menentukan bentuk/arah dan harus sama. Sisanya (koneksi pagar, powered, dll) dihitung game. */
    private static final Set<String> KEYS = Set.of(
            "facing", "half", "axis", "type", "face", "hinge", "rotation", "orientation", "attachment");

    private static final String[] INTERACTIVE = {
            "door", "trapdoor", "fence_gate", "button", "lever", "anvil", "bed", "crafting_table", "note_block",
            "repeater", "comparator", "loom", "cartography", "smithing", "grindstone", "stonecutter",
            "enchanting", "bell", "chest", "barrel", "furnace", "smoker", "blast_furnace", "hopper", "dropper",
            "dispenser", "shulker", "brewing", "jukebox", "lectern", "beacon", "cake", "composter", "cauldron",
            "daylight_detector", "command_block", "respawn_anchor", "sign"};

    public static boolean sameKey(BlockState a, BlockState b) {
        if (a.getBlock() != b.getBlock()) return false;
        for (Property<?> p : a.getProperties()) {
            String n = p.getName();
            if (!KEYS.contains(n)) continue;
            if (n.equals("type") && !a.contains(Properties.SLAB_TYPE)) continue; // peti/piston: dihitung game
            if (!b.contains(p)) continue;
            if (!a.get(p).equals(b.get(p))) return false;
        }
        return true;
    }

    public static boolean isInteractive(BlockState s) {
        if (s.hasBlockEntity()) return true;
        String path = Registries.BLOCK.getId(s.getBlock()).getPath();
        for (String w : INTERACTIVE) {
            if (path.contains(w)) return true;
        }
        return false;
    }

    private static boolean solidSupport(ClientWorld w, BlockPos s) {
        BlockState ss = w.getBlockState(s);
        return !ss.isAir() && !ss.isReplaceable() && ss.getFluidState().isEmpty()
                && !ss.getOutlineShape(w, s).isEmpty();
    }

    /** Ada blok tetangga yang bisa dijadikan tempat menempel? */
    public static boolean hasSupport(ClientWorld w, BlockPos t) {
        for (Direction d : Direction.values()) {
            if (solidSupport(w, t.offset(d))) return true;
        }
        return false;
    }

    /** State yang dicari saat memasang: slab ganda dipasang sebagai satu slab dulu. */
    public static BlockState wanted(Cell c, BlockState current) {
        BlockState d = c.desired;
        if (d.contains(Properties.SLAB_TYPE) && d.get(Properties.SLAB_TYPE) == SlabType.DOUBLE
                && !(current.getBlock() == d.getBlock() && current.contains(Properties.SLAB_TYPE)
                && current.get(Properties.SLAB_TYPE) != SlabType.DOUBLE)) {
            return d.with(Properties.SLAB_TYPE, SlabType.BOTTOM);
        }
        return d;
    }

    /** Cari klik pemasangan dari titik mata eye. null kalau dari sini tidak bisa. */
    public static Cand solvePlace(ClientWorld w, ClientPlayerEntity p, Vec3d eye, Cell cell,
                                  BlockState current, double reach) {
        BlockPos t = cell.pos;
        BlockState want = wanted(cell, current);
        ItemStack stack = new ItemStack(cell.item);

        // melengkapi slab ganda: klik slab yang sudah ada
        if (cell.desired.contains(Properties.SLAB_TYPE)
                && cell.desired.get(Properties.SLAB_TYPE) == SlabType.DOUBLE
                && current.getBlock() == cell.desired.getBlock()
                && current.contains(Properties.SLAB_TYPE)
                && current.get(Properties.SLAB_TYPE) != SlabType.DOUBLE) {
            Direction face = current.get(Properties.SLAB_TYPE) == SlabType.BOTTOM ? Direction.UP : Direction.DOWN;
            Cand c = tryFace(w, p, eye, t, face.getOpposite(), t, cell.desired, stack, reach, true);
            return c;
        }

        boolean fine = want.contains(Properties.BLOCK_HALF) || want.contains(Properties.SLAB_TYPE)
                || want.contains(Properties.DOOR_HINGE) || want.contains(Properties.BLOCK_FACE);
        Direction[] order = {Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP};
        Cand fallback = null;
        for (Direction d : order) {
            BlockPos s = t.offset(d);
            if (!solidSupport(w, s)) continue;
            Cand c = tryFace(w, p, eye, t, d, s, want, stack, reach, fine);
            if (c == null) continue;
            if (!c.sneak()) return c;       // prefer support yang tidak perlu jongkok
            if (fallback == null) fallback = c;
        }
        return fallback;
    }

    /** Coba beberapa titik pada sisi (d.opposite) dari blok s. */
    private static Cand tryFace(ClientWorld w, ClientPlayerEntity p, Vec3d eye, BlockPos target, Direction d,
                                BlockPos s, BlockState want, ItemStack stack, double reach, boolean fine) {
        Direction face = d.getOpposite();
        // saat melengkapi slab, 's' = target dan face sudah benar; untuk kasus biasa face = lawan arah d
        if (s.equals(target)) face = d.getOpposite();
        VoxelShape shape = w.getBlockState(s).getOutlineShape(w, s);
        if (shape.isEmpty()) return null;
        Vec3d base = Vec3d.ofCenter(s).add(face.getOffsetX() * 0.5, face.getOffsetY() * 0.5, face.getOffsetZ() * 0.5);
        double[] us = fine ? new double[]{0.5, 0.2, 0.8} : new double[]{0.5};
        List<Vec3d> pts = new ArrayList<>();
        for (double u : us) {
            for (double v : us) {
                double du = u - 0.5;
                double dv = v - 0.5;
                Vec3d pt;
                if (face.getAxis() == Direction.Axis.Y) pt = base.add(du, 0, dv);
                else if (face.getAxis() == Direction.Axis.X) pt = base.add(0, du, dv);
                else pt = base.add(du, dv, 0);
                pts.add(pt);
            }
        }
        for (Vec3d pt : pts) {
            double dist = eye.distanceTo(pt);
            if (dist > reach) continue;
            Vec3d dir = pt.subtract(eye).normalize();
            BlockHitResult rc = w.raycast(new RaycastContext(eye, pt.add(dir.multiply(0.15)),
                    RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, p));
            if (rc.getType() != HitResult.Type.BLOCK) continue;
            if (!rc.getBlockPos().equals(s) || rc.getSide() != face) continue;
            if (!simulate(w, p, eye, rc, target, want, stack)) continue;
            return new Cand(s, face, rc.getPos(), isInteractive(w.getBlockState(s)));
        }
        return null;
    }

    private static boolean simulate(ClientWorld w, ClientPlayerEntity p, Vec3d eye, BlockHitResult bhr,
                                    BlockPos target, BlockState want, ItemStack stack) {
        float oy = p.getYaw();
        float op = p.getPitch();
        Vec3d d = bhr.getPos().subtract(eye);
        double hz = Math.sqrt(d.x * d.x + d.z * d.z);
        float yaw = (float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90.0);
        float pitch = (float) (-Math.toDegrees(Math.atan2(d.y, hz)));
        try {
            p.setYaw(yaw);
            p.setPitch(pitch);
            ItemPlacementContext ctx = new ItemPlacementContext(p, Hand.MAIN_HAND, stack, bhr);
            if (!ctx.getBlockPos().equals(target)) return false;
            if (!ctx.canPlace()) return false;
            BlockState got = want.getBlock().getPlacementState(ctx);
            if (got == null) return false;
            if (!got.canPlaceAt(w, target)) return false;
            return sameKey(got, want);
        } catch (Throwable t) {
            return false;
        } finally {
            p.setYaw(oy);
            p.setPitch(op);
        }
    }

    /** Titik bidik untuk menghancurkan blok dari mata eye, atau null kalau tidak terlihat/terjangkau. */
    public static Vec3d solveBreak(ClientWorld w, ClientPlayerEntity p, Vec3d eye, BlockPos pos, double reach) {
        Vec3d c = Vec3d.ofCenter(pos);
        if (eye.distanceTo(c) > reach) return null;
        BlockHitResult rc = w.raycast(new RaycastContext(eye, c, RaycastContext.ShapeType.OUTLINE,
                RaycastContext.FluidHandling.NONE, p));
        if (rc.getType() == HitResult.Type.BLOCK && rc.getBlockPos().equals(pos)) return c;
        return null;
    }

    // ---------------------------------------------------------------- posisi berdiri

    public static Vec3d eyeAt(BlockPos feet) {
        return new Vec3d(feet.getX() + 0.5, feet.getY() + 1.62, feet.getZ() + 0.5);
    }

    /**
     * Cari sel berdiri terdekat dari player yang bisa memasang (atau menghancurkan) target.
     * Sel berdiri tidak boleh menimpa target atau blok yang masih akan dipasang.
     */
    public static BlockPos solveStand(ClientWorld w, ClientPlayerEntity p, Cell cell, BlockState current,
                                      boolean breaking, Set<Long> pendingSolid, Set<Long> bad) {
        BlockPos t = cell.pos;
        NavGrid grid = new NavGrid(w, false);
        List<BlockPos> cand = new ArrayList<>();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                for (int dy = -4; dy <= 2; dy++) {
                    BlockPos c = t.add(dx, dy, dz);
                    if (c.equals(t) || c.up().equals(t)) continue;
                    if (bad.contains(c.asLong())) continue;
                    if (pendingSolid.contains(c.asLong()) || pendingSolid.contains(c.up().asLong())) continue;
                    if (!grid.valid(c)) continue;
                    cand.add(c);
                }
            }
        }
        final BlockPos from = p.getBlockPos();
        cand.sort(Comparator.comparingDouble(c -> c.getSquaredDistance(from)));
        int tested = 0;
        for (BlockPos c : cand) {
            if (++tested > 150) break;
            Vec3d eye = eyeAt(c);
            if (breaking) {
                if (solveBreak(w, p, eye, t, 3.9) != null) return c;
            } else if (solvePlace(w, p, eye, cell, current, 3.9) != null) {
                return c;
            }
        }
        return null;
    }

    @SuppressWarnings("unused")
    private static Item unused() {
        return null;
    }
}
