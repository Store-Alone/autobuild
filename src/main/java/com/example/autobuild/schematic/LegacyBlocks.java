package com.example.autobuild.schematic;

/** Terjemahan ID numerik .schematic lama (MCEdit) ke nama blok modern. Terbatas pada blok umum. */
final class LegacyBlocks {
    private LegacyBlocks() {}

    private static final String[] COLORS = {
            "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
            "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"};
    private static final String[] WOOD = {"oak", "spruce", "birch", "jungle", "acacia", "dark_oak"};
    private static final String[] STAIR_FACE = {"east", "west", "south", "north"};

    /** Mengembalikan string blockstate, "minecraft:air" untuk udara, atau null kalau tidak dikenal. */
    static String map(int id, int data) {
        int d = data & 15;
        switch (id) {
            case 0: return "minecraft:air";
            case 1: {
                String[] v = {"stone", "granite", "polished_granite", "diorite", "polished_diorite", "andesite", "polished_andesite"};
                return "minecraft:" + (d < v.length ? v[d] : "stone");
            }
            case 2: return "minecraft:grass_block";
            case 3: return d == 1 ? "minecraft:coarse_dirt" : d == 2 ? "minecraft:podzol" : "minecraft:dirt";
            case 4: return "minecraft:cobblestone";
            case 5: return "minecraft:" + WOOD[Math.min(d, 5)] + "_planks";
            case 7: return "minecraft:bedrock";
            case 8: case 9: case 10: case 11: return "minecraft:air"; // air/cairan dilewati
            case 12: return d == 1 ? "minecraft:red_sand" : "minecraft:sand";
            case 13: return "minecraft:gravel";
            case 14: return "minecraft:gold_ore";
            case 15: return "minecraft:iron_ore";
            case 16: return "minecraft:coal_ore";
            case 17: return log(WOOD[d & 3], d >> 2);
            case 162: return log(WOOD[4 + (d & 1)], d >> 2);
            case 18: return "minecraft:" + WOOD[d & 3] + "_leaves[persistent=true]";
            case 161: return "minecraft:" + WOOD[4 + (d & 1)] + "_leaves[persistent=true]";
            case 19: return "minecraft:sponge";
            case 20: return "minecraft:glass";
            case 21: return "minecraft:lapis_ore";
            case 22: return "minecraft:lapis_block";
            case 24: return d == 1 ? "minecraft:chiseled_sandstone" : d == 2 ? "minecraft:cut_sandstone" : "minecraft:sandstone";
            case 35: return "minecraft:" + COLORS[d] + "_wool";
            case 41: return "minecraft:gold_block";
            case 42: return "minecraft:iron_block";
            case 43: return slab(d & 7, "double");
            case 44: return slab(d & 7, (d & 8) != 0 ? "top" : "bottom");
            case 125: return "minecraft:" + WOOD[Math.min(d & 7, 5)] + "_slab[type=double]";
            case 126: return "minecraft:" + WOOD[Math.min(d & 7, 5)] + "_slab[type=" + ((d & 8) != 0 ? "top" : "bottom") + "]";
            case 45: return "minecraft:bricks";
            case 47: return "minecraft:bookshelf";
            case 48: return "minecraft:mossy_cobblestone";
            case 49: return "minecraft:obsidian";
            case 50: return torch(d);
            case 53: return stairs("oak", d);
            case 67: return stairs("cobblestone", d);
            case 108: return stairs("brick", d);
            case 109: return stairs("stone_brick", d);
            case 114: return stairs("nether_brick", d);
            case 128: return stairs("sandstone", d);
            case 134: return stairs("spruce", d);
            case 135: return stairs("birch", d);
            case 136: return stairs("jungle", d);
            case 156: return stairs("quartz", d);
            case 163: return stairs("acacia", d);
            case 164: return stairs("dark_oak", d);
            case 180: return stairs("red_sandstone", d);
            case 203: return stairs("purpur", d);
            case 57: return "minecraft:diamond_block";
            case 58: return "minecraft:crafting_table";
            case 65: return ladder(d);
            case 79: return "minecraft:ice";
            case 80: return "minecraft:snow_block";
            case 82: return "minecraft:clay";
            case 85: return "minecraft:oak_fence";
            case 113: return "minecraft:nether_brick_fence";
            case 188: return "minecraft:spruce_fence";
            case 189: return "minecraft:birch_fence";
            case 190: return "minecraft:jungle_fence";
            case 191: return "minecraft:dark_oak_fence";
            case 192: return "minecraft:acacia_fence";
            case 86: return "minecraft:carved_pumpkin[facing=" + horiz(d) + "]";
            case 87: return "minecraft:netherrack";
            case 88: return "minecraft:soul_sand";
            case 89: return "minecraft:glowstone";
            case 95: return "minecraft:" + COLORS[d] + "_stained_glass";
            case 98: {
                String[] v = {"stone_bricks", "mossy_stone_bricks", "cracked_stone_bricks", "chiseled_stone_bricks"};
                return "minecraft:" + v[Math.min(d, 3)];
            }
            case 102: return "minecraft:glass_pane";
            case 160: return "minecraft:" + COLORS[d] + "_stained_glass_pane";
            case 112: return "minecraft:nether_bricks";
            case 123: case 124: return "minecraft:redstone_lamp";
            case 139: return d == 1 ? "minecraft:mossy_cobblestone_wall" : "minecraft:cobblestone_wall";
            case 155: return d == 1 ? "minecraft:chiseled_quartz_block" : "minecraft:quartz_block";
            case 159: return "minecraft:" + COLORS[d] + "_terracotta";
            case 172: return "minecraft:terracotta";
            case 168: return "minecraft:prismarine";
            case 169: return "minecraft:sea_lantern";
            case 170: return "minecraft:hay_block";
            case 171: return "minecraft:" + COLORS[d] + "_carpet";
            case 173: return "minecraft:coal_block";
            case 174: return "minecraft:packed_ice";
            case 179: return d == 1 ? "minecraft:chiseled_red_sandstone" : d == 2 ? "minecraft:cut_red_sandstone" : "minecraft:red_sandstone";
            case 181: return "minecraft:red_sandstone_slab[type=double]";
            case 182: return "minecraft:red_sandstone_slab[type=" + ((d & 8) != 0 ? "top" : "bottom") + "]";
            case 201: return "minecraft:purpur_block";
            case 205: return "minecraft:purpur_slab[type=" + ((d & 8) != 0 ? "top" : "bottom") + "]";
            case 206: return "minecraft:end_stone_bricks";
            case 213: return "minecraft:magma_block";
            case 214: return "minecraft:nether_wart_block";
            case 215: return "minecraft:red_nether_bricks";
            case 216: return "minecraft:bone_block";
            case 251: return "minecraft:" + COLORS[d] + "_concrete";
            case 252: return "minecraft:" + COLORS[d] + "_concrete_powder";
            default: return null;
        }
    }

    private static String log(String wood, int orient) {
        if (orient == 3) return "minecraft:" + wood + "_wood";
        String axis = orient == 1 ? "x" : orient == 2 ? "z" : "y";
        return "minecraft:" + wood + "_log[axis=" + axis + "]";
    }

    private static String slab(int kind, String type) {
        String[] v = {"stone", "sandstone", "oak", "cobblestone", "brick", "stone_brick", "nether_brick", "quartz"};
        String n = kind == 2 ? "oak_slab" : v[Math.min(kind, 7)] + "_slab";
        return "minecraft:" + n + "[type=" + type + "]";
    }

    private static String stairs(String mat, int d) {
        return "minecraft:" + mat + "_stairs[facing=" + STAIR_FACE[d & 3] + ",half=" + ((d & 4) != 0 ? "top" : "bottom") + "]";
    }

    private static String torch(int d) {
        switch (d) {
            case 1: return "minecraft:wall_torch[facing=west]";
            case 2: return "minecraft:wall_torch[facing=east]";
            case 3: return "minecraft:wall_torch[facing=north]";
            case 4: return "minecraft:wall_torch[facing=south]";
            default: return "minecraft:torch";
        }
    }

    private static String ladder(int d) {
        String[] f = {"north", "north", "north", "south", "west", "east"};
        return "minecraft:ladder[facing=" + f[Math.min(d, 5)] + "]";
    }

    private static String horiz(int d) {
        String[] f = {"south", "west", "north", "east"};
        return f[d & 3];
    }
}
