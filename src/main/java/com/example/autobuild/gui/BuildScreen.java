package com.example.autobuild.gui;

import com.example.autobuild.BuildBot;
import com.example.autobuild.BuildConfig;
import com.example.autobuild.build.BuildPlan;
import com.example.autobuild.build.BuildTask;
import com.example.autobuild.build.Cell;
import com.example.autobuild.schematic.Schematic;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.Stream;

/** Menu AutoBuild: File, Bahan (seperti Litematica), Penempatan + pratinjau lapisan, Pengaturan. */
public final class BuildScreen extends Screen {
    private static final int ACCENT = 0xFF3AA0FF;
    private static final int PANEL = 0xEB0D1218;
    private static final int PANEL2 = 0xFF151B23;
    private static final int PANEL3 = 0xFF1C242E;
    private static final int TEXT = 0xFFE6EDF3;
    private static final int DIM = 0xFF8B98A5;
    private static final int GOOD = 0xFF6BFF8A;
    private static final int BAD = 0xFFFF6B6B;
    private static final int WARN = 0xFFFFD866;
    private static final String[] TABS = {"File", "Bahan", "Penempatan", "Pengaturan"};
    private static final String[] SORTS = {"Nama", "Dibutuhkan", "Kurang"};

    private static int tab;
    private static int fileScroll;
    private static int matScroll;
    private static int matSort = 2;
    private static boolean onlyMissing;
    private static int layer;
    private static int ox;
    private static int oy;
    private static int oz;
    private static int rot;
    private static boolean mir;
    private static boolean placementInit;
    private static String message = "";

    private static final Map<Item, String> NAMES = new HashMap<>();

    private int px;
    private int py;
    private int pw;
    private int ph;
    private int top;
    private int bottom;
    private List<Path> files = new ArrayList<>();

    private TextFieldWidget fx;
    private TextFieldWidget fy;
    private TextFieldWidget fz;
    private ButtonWidget mainBtn;

    private BuildPlan cachePlan;
    private int cacheY = Integer.MIN_VALUE;
    private final Map<Long, Cell> cacheCells = new HashMap<>();

    public BuildScreen() {
        super(Text.literal("AutoBuild"));
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private static Path dir() {
        Path d = FabricLoader.getInstance().getGameDir().resolve("schematics");
        try {
            Files.createDirectories(d);
        } catch (IOException ignored) {
            // folder tidak bisa dibuat: daftar kosong
        }
        return d;
    }

    private void scanFiles() {
        List<Path> out = new ArrayList<>();
        try (Stream<Path> s = Files.list(dir())) {
            s.filter(Files::isRegularFile).forEach(f -> {
                String n = f.getFileName().toString().toLowerCase(Locale.ROOT);
                if (n.endsWith(".schem") || n.endsWith(".schematic") || n.endsWith(".litematic")) out.add(f);
            });
        } catch (IOException ignored) {
            // tidak ada file
        }
        out.sort(Comparator.comparing(f -> f.getFileName().toString().toLowerCase(Locale.ROOT)));
        files = out;
    }

    // ---------------------------------------------------------------- layout

    @Override
    protected void init() {
        pw = Math.min(width - 16, 420);
        ph = Math.min(height - 12, 300);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        top = py + 42;
        bottom = py + ph - 46;

        if (!placementInit) {
            ox = BuildConfig.lastX;
            oy = BuildConfig.lastY;
            oz = BuildConfig.lastZ;
            rot = BuildConfig.lastRotation;
            mir = BuildConfig.lastMirror;
            placementInit = true;
        }
        if (files.isEmpty()) scanFiles();

        int tw = (pw - 20) / TABS.length;
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            ButtonWidget b = ButtonWidget.builder(Text.literal(TABS[i]).formatted(i == tab ? Formatting.AQUA : Formatting.WHITE),
                    x -> {
                        tab = idx;
                        clearAndInit();
                    }).dimensions(px + 10 + i * tw, py + 20, tw - 2, 16).build();
            b.active = i != tab;
            addDrawableChild(b);
        }

        initFooter();
        switch (tab) {
            case 0 -> initFiles();
            case 1 -> initMaterials();
            case 2 -> initPlacement();
            default -> initSettings();
        }
    }

    private void initFooter() {
        BuildBot bot = BuildBot.INSTANCE;
        int y = py + ph - 26;
        int w = pw - 20;
        if (bot.isEnabled()) {
            ButtonWidget pause = ButtonWidget.builder(Text.literal(bot.isPaused() ? "Lanjutkan (N)" : "Jeda (N)"), b -> {
                bot.togglePause(client);
                clearAndInit();
            }).dimensions(px + 10, y, w / 2 - 2, 18).build();
            addDrawableChild(pause);
            addDrawableChild(ButtonWidget.builder(Text.literal("Stop").formatted(Formatting.RED), b -> {
                bot.stop(client, "Dihentikan dari menu", true);
                clearAndInit();
            }).dimensions(px + 10 + w / 2 + 2, y, w / 2 - 2, 18).build());
        } else {
            mainBtn = ButtonWidget.builder(Text.literal("MULAI MEMBANGUN").formatted(Formatting.GREEN), b -> {
                BuildConfig.save();
                client.setScreen(null);
                bot.start(client);
            }).dimensions(px + 10, y, w, 18).build();
            mainBtn.active = bot.plan() != null;
            addDrawableChild(mainBtn);
        }
    }

    // ---------------------------------------------------------------- tab File

    private int rowsVisible() {
        return Math.max(1, (bottom - (top + 22)) / 20);
    }

    private int listWidth() {
        return (int) ((pw - 30) * 0.52);
    }

    private void initFiles() {
        int lx = px + 10;
        int lw = listWidth();
        addDrawableChild(ButtonWidget.builder(Text.literal("Muat ulang daftar"), b -> {
            scanFiles();
            clearAndInit();
        }).dimensions(lx, top, lw, 18).build());
        int rows = rowsVisible();
        fileScroll = Math.max(0, Math.min(fileScroll, Math.max(0, files.size() - rows)));
        String cur = BuildConfig.lastFile;
        for (int i = 0; i < rows && fileScroll + i < files.size(); i++) {
            final Path f = files.get(fileScroll + i);
            String name = f.getFileName().toString();
            boolean sel = BuildBot.INSTANCE.schematic() != null && name.equals(cur);
            String shown = textRenderer.trimToWidth(name, lw - 12);
            addDrawableChild(ButtonWidget.builder(Text.literal((sel ? "> " : "") + shown)
                            .formatted(sel ? Formatting.AQUA : Formatting.WHITE), b -> select(f))
                    .dimensions(lx, top + 22 + i * 20, lw, 18).build());
        }
    }

    private void select(Path f) {
        BuildBot bot = BuildBot.INSTANCE;
        try {
            bot.loadSchematic(f);
            Schematic s = bot.schematic();
            boolean same = BuildConfig.hasLastPlacement && f.getFileName().toString().equals(BuildConfig.lastFile)
                    && (BuildConfig.lastX != 0 || BuildConfig.lastY != 0 || BuildConfig.lastZ != 0);
            if (!same || !placementInit) {
                BlockPos p = client.player != null ? client.player.getBlockPos() : BlockPos.ORIGIN;
                ox = p.getX();
                oy = p.getY();
                oz = p.getZ();
                rot = 0;
                mir = false;
            }
            layer = 0;
            matScroll = 0;
            bot.setPlacement(new BlockPos(ox, oy, oz), rot, mir);
            message = "Dimuat: " + s.name + " (" + s.width + "x" + s.height + "x" + s.length + ")";
        } catch (Exception e) {
            message = "Gagal memuat: " + e.getMessage();
        }
        clearAndInit();
    }

    // ---------------------------------------------------------------- tab Bahan

    private record Row(Item item, int need, int have) {
        int missing() {
            return Math.max(0, need - have);
        }
    }

    private List<Row> rows() {
        BuildPlan plan = BuildBot.INSTANCE.plan();
        List<Row> out = new ArrayList<>();
        if (plan == null || client.player == null) return out;
        PlayerInventory inv = client.player.getInventory();
        Map<Item, Integer> have = new HashMap<>();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty()) have.merge(s.getItem(), s.getCount(), Integer::sum);
        }
        BuildTask t = BuildBot.INSTANCE.task();
        for (Map.Entry<Item, Integer> e : plan.need.entrySet()) {
            int h = have.getOrDefault(e.getKey(), 0);
            Row r = new Row(e.getKey(), e.getValue(), h);
            if (onlyMissing && r.missing() == 0) continue;
            out.add(r);
        }
        Comparator<Row> cmp = switch (matSort) {
            case 1 -> Comparator.comparingInt((Row r) -> -r.need());
            case 2 -> Comparator.comparingInt((Row r) -> -r.missing());
            default -> Comparator.comparing((Row r) -> name(r.item()));
        };
        out.sort(cmp.thenComparing(r -> name(r.item())));
        return out;
    }

    private static String name(Item item) {
        return NAMES.computeIfAbsent(item, i -> new ItemStack(i).getName().getString());
    }

    private static String stacks(int n) {
        if (n < 64) return String.valueOf(n);
        int s = n / 64;
        int r = n % 64;
        return r == 0 ? s + " stack" : s + " stack + " + r;
    }

    private void initMaterials() {
        int x = px + 10;
        int w = (pw - 28) / 3;
        addDrawableChild(ButtonWidget.builder(Text.literal("Urut: " + SORTS[matSort]), b -> {
            matSort = (matSort + 1) % SORTS.length;
            clearAndInit();
        }).dimensions(x, top, w, 18).build());
        addDrawableChild(toggle(x + w + 4, top, w, 18, "Hanya kurang", () -> onlyMissing, v -> {
            onlyMissing = v;
            matScroll = 0;
        }));
        addDrawableChild(ButtonWidget.builder(Text.literal("Salin daftar"), b -> {
            StringBuilder sb = new StringBuilder();
            for (Row r : rows()) {
                sb.append(name(r.item())).append(": butuh ").append(r.need()).append(" (").append(stacks(r.need()))
                        .append("), punya ").append(r.have()).append(", kurang ").append(r.missing()).append('\n');
            }
            client.keyboard.setClipboard(sb.toString());
            message = "Daftar bahan disalin ke clipboard";
        }).dimensions(x + (w + 4) * 2, top, w, 18).build());
    }

    private void renderMaterials(DrawContext c) {
        BuildPlan plan = BuildBot.INSTANCE.plan();
        int x1 = px + 10;
        int x2 = px + pw - 10;
        if (plan == null) {
            c.drawCenteredTextWithShadow(textRenderer, Text.literal("Pilih schematic di tab File dulu"),
                    px + pw / 2, top + 50, DIM);
            return;
        }
        int hy = top + 24;
        c.fill(x1, hy, x2, hy + 14, PANEL3);
        c.drawTextWithShadow(textRenderer, "Item", x1 + 22, hy + 3, DIM);
        c.drawTextWithShadow(textRenderer, "Butuh", x2 - 190, hy + 3, DIM);
        c.drawTextWithShadow(textRenderer, "Punya", x2 - 120, hy + 3, DIM);
        c.drawTextWithShadow(textRenderer, "Kurang", x2 - 60, hy + 3, DIM);

        List<Row> rows = rows();
        int rh = 18;
        int listTop = hy + 16;
        int visible = Math.max(1, (bottom - listTop) / rh);
        matScroll = Math.max(0, Math.min(matScroll, Math.max(0, rows.size() - visible)));
        c.enableScissor(x1, listTop, x2, bottom);
        for (int i = 0; i < visible && matScroll + i < rows.size(); i++) {
            Row r = rows.get(matScroll + i);
            int y = listTop + i * rh;
            if ((i & 1) == 0) c.fill(x1, y, x2, y + rh, PANEL2);
            c.drawItem(new ItemStack(r.item()), x1 + 2, y + 1);
            c.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(name(r.item()), x2 - x1 - 215),
                    x1 + 22, y + 5, TEXT);
            c.drawTextWithShadow(textRenderer, stacks(r.need()), x2 - 190, y + 5, TEXT);
            c.drawTextWithShadow(textRenderer, String.valueOf(r.have()), x2 - 120, y + 5, r.missing() > 0 ? WARN : TEXT);
            c.drawTextWithShadow(textRenderer, r.missing() > 0 ? stacks(r.missing()) : "OK", x2 - 60, y + 5,
                    r.missing() > 0 ? BAD : GOOD);
        }
        c.disableScissor();
        int totalMissing = 0;
        for (Row r : rows) totalMissing += r.missing();
        c.drawTextWithShadow(textRenderer, rows.size() + " jenis | total " + plan.totalItems + " item | kurang " + totalMissing,
                x1, bottom + 4, DIM);
    }

    // ---------------------------------------------------------------- tab Penempatan

    private void initPlacement() {
        BuildBot bot = BuildBot.INSTANCE;
        int x = px + 10;
        int cw = 156;
        int y = top + 12;
        fx = field(x, y, 48, "X", ox);
        fy = field(x + 54, y, 48, "Y", oy);
        fz = field(x + 108, y, 48, "Z", oz);
        addDrawableChild(fx);
        addDrawableChild(fy);
        addDrawableChild(fz);
        y += 22;
        addDrawableChild(ButtonWidget.builder(Text.literal("Posisiku"), b -> {
            if (client.player != null) {
                BlockPos p = client.player.getBlockPos();
                ox = p.getX();
                oy = p.getY();
                oz = p.getZ();
                apply();
                clearAndInit();
            }
        }).dimensions(x, y, cw / 2 - 2, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Terapkan"), b -> {
            readFields();
            apply();
            clearAndInit();
        }).dimensions(x + cw / 2 + 2, y, cw / 2 - 2, 18).build());
        y += 22;
        addDrawableChild(ButtonWidget.builder(Text.literal("Putar 90° (" + rot * 90 + "°)"), b -> {
            readFields();
            rot = (rot + 1) % 4;
            apply();
            clearAndInit();
        }).dimensions(x, y, cw / 2 - 2, 18).build());
        addDrawableChild(toggle(x + cw / 2 + 2, y, cw / 2 - 2, 18, "Mirror", () -> mir, v -> {
            readFields();
            mir = v;
            apply();
        }));
        y += 22;
        String[] names = {"X-", "X+", "Y-", "Y+", "Z-", "Z+"};
        int nw = (cw - 5 * 2) / 6;
        for (int i = 0; i < 6; i++) {
            final int idx = i;
            addDrawableChild(ButtonWidget.builder(Text.literal(names[i]), b -> {
                readFields();
                int d = idx % 2 == 0 ? -1 : 1;
                if (idx < 2) ox += d;
                else if (idx < 4) oy += d;
                else oz += d;
                apply();
                clearAndInit();
            }).dimensions(x + i * (nw + 2), y, nw, 18).build());
        }
        y += 24;
        BuildPlan plan = bot.plan();
        int maxL = plan == null ? 1 : Math.max(1, plan.sizeY - 1);
        layer = Math.max(0, Math.min(layer, maxL));
        IntSlider sl = new IntSlider(x, y, cw, 18, "Lapisan", 0, maxL, layer, v -> layer = v);
        sl.active = plan != null;
        addDrawableChild(sl);
    }

    private TextFieldWidget field(int x, int y, int w, String name, int value) {
        TextFieldWidget f = new TextFieldWidget(textRenderer, x, y, w, 18, Text.literal(name));
        f.setMaxLength(9);
        f.setText(String.valueOf(value));
        f.setTextPredicate(t -> t.isEmpty() || t.matches("-?\\d{0,8}"));
        return f;
    }

    private void readFields() {
        if (fx == null) return;
        ox = parse(fx.getText(), ox);
        oy = parse(fy.getText(), oy);
        oz = parse(fz.getText(), oz);
    }

    private static int parse(String s, int def) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private void apply() {
        BuildBot.INSTANCE.setPlacement(new BlockPos(ox, oy, oz), rot, mir);
        cacheY = Integer.MIN_VALUE;
        BuildConfig.save();
    }

    private void renderPlacement(DrawContext c, int mx, int my) {
        BuildPlan plan = BuildBot.INSTANCE.plan();
        int x = px + 10;
        c.drawTextWithShadow(textRenderer, "Pojok barat-utara-bawah bangunan", x, top, DIM);
        int gx1 = px + 176;
        int gx2 = px + pw - 10;
        int gy1 = top;
        int gy2 = bottom;
        c.fill(gx1, gy1, gx2, gy2, PANEL2);
        border(c, gx1, gy1, gx2 - gx1, gy2 - gy1, PANEL3);
        if (plan == null) {
            c.drawCenteredTextWithShadow(textRenderer, Text.literal("Belum ada schematic"),
                    (gx1 + gx2) / 2, (gy1 + gy2) / 2, DIM);
            return;
        }
        c.drawTextWithShadow(textRenderer, "Ukuran: " + plan.sizeX + " x " + plan.sizeY + " x " + plan.sizeZ,
                x, bottom - 22, TEXT);
        c.drawTextWithShadow(textRenderer, "Ke: " + plan.maxX() + ", " + plan.maxY() + ", " + plan.maxZ(),
                x, bottom - 11, DIM);

        int ly = plan.minY() + layer;
        if (cachePlan != plan || cacheY != ly) {
            cacheCells.clear();
            List<Cell> cells = plan.layers.get(ly);
            if (cells != null) {
                for (Cell cell : cells) {
                    long key = ((long) (cell.pos.getX() - plan.minX()) << 32) | (cell.pos.getZ() - plan.minZ());
                    cacheCells.put(key, cell);
                }
            }
            cachePlan = plan;
            cacheY = ly;
        }
        int aw = gx2 - gx1 - 4;
        int ah = gy2 - gy1 - 14;
        int cs = Math.max(1, Math.min(aw / Math.max(1, plan.sizeX), ah / Math.max(1, plan.sizeZ)));
        int ex = gx1 + 2;
        int ey = gy1 + 12;
        c.drawTextWithShadow(textRenderer, "Lapisan Y=" + ly + "  (atas = utara)", gx1 + 3, gy1 + 2, DIM);
        c.enableScissor(gx1 + 1, gy1 + 11, gx2 - 1, gy2 - 1);
        Cell hover = null;
        for (Map.Entry<Long, Cell> e : cacheCells.entrySet()) {
            int cx = (int) (e.getKey() >> 32);
            int cz = (int) (long) e.getKey();
            int sx = ex + cx * cs;
            int sy = ey + cz * cs;
            if (sx > gx2 || sy > gy2) continue;
            int col = 0xFF000000 | e.getValue().desired.getBlock().getDefaultMapColor().color;
            c.fill(sx, sy, sx + cs, sy + cs, col);
            if (mx >= sx && mx < sx + cs && my >= sy && my < sy + cs) hover = e.getValue();
        }
        c.disableScissor();
        if (hover != null) {
            String n = name(hover.item);
            c.drawTextWithShadow(textRenderer, n + " @ " + hover.pos.getX() + "," + hover.pos.getY() + "," + hover.pos.getZ(),
                    gx1 + 3, gy2 - 10, WARN);
        }
    }

    // ---------------------------------------------------------------- tab Pengaturan

    private void initSettings() {
        int w = (pw - 28) / 2;
        int x = px + 10;
        int x2 = x + w + 8;
        int y = top;
        int s = 22;
        addDrawableChild(toggle(x, y, w, 18, "Bersihkan medan", () -> BuildConfig.clearTerrain, v -> BuildConfig.clearTerrain = v));
        addDrawableChild(toggle(x2, y, w, 18, "Scaffold (pillar)", () -> BuildConfig.scaffold, v -> BuildConfig.scaffold = v));
        y += s;
        addDrawableChild(toggle(x, y, w, 18, "Jeda acak", () -> BuildConfig.jitter, v -> BuildConfig.jitter = v));
        addDrawableChild(toggle(x2, y, w, 18, "Auto makan", () -> BuildConfig.autoEat, v -> BuildConfig.autoEat = v));
        y += s;
        addDrawableChild(toggle(x, y, w, 18, "Stop jika bahaya", () -> BuildConfig.safetyStop, v -> BuildConfig.safetyStop = v));
        y += s + 4;
        addDrawableChild(new IntSlider(x, y, w, 18, "Jeda antar blok (tick)", 1, 20, BuildConfig.placeDelay,
                v -> BuildConfig.placeDelay = v));
        addDrawableChild(new IntSlider(x2, y, w, 18, "Kehalusan kamera", 1, 10, BuildConfig.cameraSmooth,
                v -> BuildConfig.cameraSmooth = v));
        y += s;
        addDrawableChild(new IntSlider(x, y, w, 18, "HP minimum", 2, 18, (int) BuildConfig.minHealth,
                v -> BuildConfig.minHealth = v));
        addDrawableChild(new IntSlider(x2, y, w, 18, "Makan di bawah", 2, 19, BuildConfig.eatBelowFood,
                v -> BuildConfig.eatBelowFood = v));
    }

    private void renderSettings(DrawContext c) {
        int y = bottom - 44;
        c.drawTextWithShadow(textRenderer, "Scaffold memakai dirt/cobblestone/netherrack dari inventory", px + 10, y, DIM);
        c.drawTextWithShadow(textRenderer, "Bersihkan medan menghancurkan blok yang menghalangi di volume bangunan", px + 10, y + 11, DIM);
        c.drawTextWithShadow(textRenderer, "Peti dan blok berisi data tidak pernah dihancurkan otomatis", px + 10, y + 22, DIM);
    }

    // ---------------------------------------------------------------- render

    @Override
    public void renderBackground(DrawContext c, int mouseX, int mouseY, float delta) {
        super.renderBackground(c, mouseX, mouseY, delta);
        c.fill(px, py, px + pw, py + ph, PANEL);
        c.fill(px, py, px + pw, py + 16, PANEL3);
        c.fill(px, py + 16, px + pw, py + 17, ACCENT);
        border(c, px, py, pw, ph, 0xFF2A3541);
    }

    @Override
    public void render(DrawContext c, int mouseX, int mouseY, float delta) {
        super.render(c, mouseX, mouseY, delta);
        c.drawTextWithShadow(textRenderer, "AutoBuild", px + 8, py + 4, TEXT);
        BuildBot bot = BuildBot.INSTANCE;
        String st = bot.status();
        c.drawTextWithShadow(textRenderer, st, px + pw - 8 - textRenderer.getWidth(st), py + 4,
                bot.isEnabled() ? (bot.isPaused() ? WARN : GOOD) : DIM);

        switch (tab) {
            case 0 -> renderFiles(c);
            case 1 -> renderMaterials(c);
            case 2 -> renderPlacement(c, mouseX, mouseY);
            default -> renderSettings(c);
        }
        renderFooter(c);
    }

    private void renderFiles(DrawContext c) {
        int rx = px + 10 + listWidth() + 10;
        int rw = px + pw - 10 - rx;
        c.fill(rx, top, rx + rw, bottom, PANEL2);
        Schematic s = BuildBot.INSTANCE.schematic();
        int y = top + 6;
        if (files.isEmpty()) {
            c.drawTextWithShadow(textRenderer, "Folder kosong. Taruh file di:", rx + 6, y, WARN);
            c.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(".minecraft/schematics", rw - 12), rx + 6, y + 12, DIM);
            c.drawTextWithShadow(textRenderer, ".schem / .litematic / .schematic", rx + 6, y + 24, DIM);
            return;
        }
        if (s == null) {
            c.drawTextWithShadow(textRenderer, "Klik file untuk memuat", rx + 6, y, DIM);
            c.drawTextWithShadow(textRenderer, files.size() + " file di .minecraft/schematics", rx + 6, y + 12, DIM);
            return;
        }
        BuildPlan plan = BuildBot.INSTANCE.plan();
        c.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(s.name, rw - 12), rx + 6, y, ACCENT);
        c.drawTextWithShadow(textRenderer, "Ukuran: " + s.width + " x " + s.height + " x " + s.length, rx + 6, y + 14, TEXT);
        if (plan != null) {
            c.drawTextWithShadow(textRenderer, "Blok dipasang: " + plan.cells.size(), rx + 6, y + 26, TEXT);
            c.drawTextWithShadow(textRenderer, "Jenis bahan: " + plan.need.size(), rx + 6, y + 38, TEXT);
            int unk = plan.skippedUnknown;
            c.drawTextWithShadow(textRenderer, "Tidak dikenal: " + unk, rx + 6, y + 50, unk > 0 ? WARN : GOOD);
            c.drawTextWithShadow(textRenderer, "Tanpa item (dilewati): " + plan.skippedNoItem, rx + 6, y + 62, DIM);
        }
        c.drawTextWithShadow(textRenderer, "Lanjut ke tab Penempatan", rx + 6, bottom - 12, DIM);
    }

    private void renderFooter(DrawContext c) {
        BuildBot bot = BuildBot.INSTANCE;
        int bx = px + 10;
        int bw = pw - 20;
        int by = py + ph - 38;
        c.fill(bx, by, bx + bw, by + 6, PANEL3);
        double pr = 0.0;
        String txt;
        BuildTask t = bot.task();
        if (bot.isEnabled() && t != null) {
            pr = t.progress();
            long eta = t.etaSeconds();
            txt = (int) (pr * 100) + "%  " + (t.total() - t.remaining()) + "/" + t.total()
                    + (eta >= 0 ? String.format("  sisa %d:%02d", eta / 60, eta % 60) : "");
            if (bot.isPaused() && !bot.pauseMessage().isEmpty()) txt = bot.pauseMessage();
        } else if (!message.isEmpty()) {
            txt = message;
        } else {
            txt = "B = menu, N = jeda/lanjut, END = stop darurat";
        }
        c.fill(bx, by, bx + (int) (bw * pr), by + 6, ACCENT);
        c.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(txt, bw), bx, by - 11,
                bot.isPaused() ? WARN : TEXT);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        int d = verticalAmount > 0 ? -1 : 1;
        if (tab == 0) {
            int max = Math.max(0, files.size() - rowsVisible());
            int ns = Math.max(0, Math.min(max, fileScroll + d * 2));
            if (ns != fileScroll) {
                fileScroll = ns;
                clearAndInit();
            }
            return true;
        }
        if (tab == 1) {
            matScroll = Math.max(0, matScroll + d * 2);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public void removed() {
        readFields();
        BuildConfig.save();
    }

    // ---------------------------------------------------------------- widget bantu

    /** Garis tepi 1 piksel dari fill (tidak memakai fungsi border bawaan DrawContext). */
    private static void border(DrawContext c, int x, int y, int w, int h, int color) {
        c.fill(x, y, x + w, y + 1, color);
        c.fill(x, y + h - 1, x + w, y + h, color);
        c.fill(x, y, x + 1, y + h, color);
        c.fill(x + w - 1, y, x + w, y + h, color);
    }

    private ButtonWidget toggle(int x, int y, int w, int h, String name, BooleanSupplier get, Consumer<Boolean> set) {
        final ButtonWidget[] ref = new ButtonWidget[1];
        ref[0] = ButtonWidget.builder(toggleText(name, get.getAsBoolean()), b -> {
            boolean now = !get.getAsBoolean();
            set.accept(now);
            ref[0].setMessage(toggleText(name, now));
        }).dimensions(x, y, w, h).build();
        return ref[0];
    }

    private static Text toggleText(String name, boolean on) {
        return Text.literal(name + ": ")
                .append(Text.literal(on ? "ON" : "OFF").formatted(on ? Formatting.GREEN : Formatting.RED));
    }

    private static final class IntSlider extends SliderWidget {
        private final String label;
        private final int min;
        private final int max;
        private final IntConsumer onChange;

        IntSlider(int x, int y, int w, int h, String label, int min, int max, int value, IntConsumer onChange) {
            super(x, y, w, h, Text.empty(), (value - min) / (double) Math.max(1, max - min));
            this.label = label;
            this.min = min;
            this.max = max;
            this.onChange = onChange;
            updateMessage();
        }

        private int current() {
            return min + (int) Math.round(value * (max - min));
        }

        @Override
        protected void updateMessage() {
            setMessage(Text.literal(label + ": " + current()));
        }

        @Override
        protected void applyValue() {
            onChange.accept(current());
        }
    }
}
