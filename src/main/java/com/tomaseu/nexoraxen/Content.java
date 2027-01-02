package com.tomaseu.nexoraxen;

import org.bukkit.Material;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Everything read from the Nexo, Oraxen and ItemsAdder folders. */
final class Content {
    final Map<String, CustomItem> items = new LinkedHashMap<>();
    /** Note block state ("instrument=x,note=n") to custom block. */
    final Map<String, CustomItem> blocks = new HashMap<>();
    final List<Glyph> glyphs = new ArrayList<>();
    final List<SoundDef> sounds = new ArrayList<>();
    final List<AssetDir> assets = new ArrayList<>();
    final List<Path> zips = new ArrayList<>();

    record AssetDir(Path dir, String prefix) {}

    record SoundDef(String namespace, String name, List<String> files, String subtitle,
                    boolean stream, float volume, float pitch) {}

    static final class CustomItem {
        final String id;
        final String format;
        String key;
        Material material = Material.PAPER;
        String itemName, customName, itemModel, model, parent, blockModel, blockState;
        Integer customModelData, variation, maxStack, maxDamage;
        List<String> lore = new ArrayList<>(), flags = new ArrayList<>();
        final Map<String, Integer> enchants = new LinkedHashMap<>();
        final Map<String, String> textures = new LinkedHashMap<>();
        List<String> pulling = new ArrayList<>(), pullingTextures = new ArrayList<>();
        String blocking, blockingTexture, cast, castTexture, charged, firework, transform;
        boolean unbreakable, block, furniture;
        float scale = 1f;
        /** HEAD, CHEST, LEGS or FEET for wearable items. */
        String equipSlot, equipAsset;
        /** Equipment layer (humanoid, humanoid_leggings, wings) to texture. */
        final Map<String, String> armorLayers = new LinkedHashMap<>();
        final List<Modifier> modifiers = new ArrayList<>();

        CustomItem(String id, String format) {
            this.id = id;
            this.format = format;
            this.key = id;
        }
    }

    static final class Glyph {
        String id, format, texture, permission, chars;
        String font = "minecraft:default";
        int ascent = 8, height = 8, rows = 1, columns = 1;
        /** Width on screen in pixels, filled in while the pack is built. */
        int advance = 9;
        final List<String> placeholders = new ArrayList<>();
    }

    record Modifier(String attribute, double amount, String operation, String slot) {}

    /** Ingredients and results are "item:key", "material:NAME" or "tag:namespace:name". */
    static final class RecipeDef {
        String id, format, type, permission, result, input, template, base, addition;
        int amount = 1, time;
        float experience;
        boolean copy = true;
        final List<String> shape = new ArrayList<>();
        final Map<Character, String> key = new LinkedHashMap<>();
        final List<String> shapeless = new ArrayList<>();

        Set<String> ingredients() {
            Set<String> all = new HashSet<>(key.values());
            all.addAll(shapeless);
            for (String s : new String[]{input, template, base, addition}) if (s != null) all.add(s);
            return all;
        }
    }

    final List<RecipeDef> recipes = new ArrayList<>();

    /** An ItemsAdder HUD rule: group is decrement, increment or on_min_value. */
    record Trigger(String group, String event, int every, int minSky, int maxSky, String biome, double amount,
                   String effect, int amplifier, int duration) {}

    static final class Hud {
        String id, format, text, permission, stat, positive, half, negative;
        /** TEXT, FRAMES or STATUS. */
        String type = "TEXT";
        String color = "PURPLE";
        boolean bossbar, hideBar, spectator, leftward;
        boolean enabledByDefault = true, inWater = true, creative = true, riding = true;
        int ticks = 10, x;
        double start, min, max = 10;
        final List<String> frames = new ArrayList<>(), worlds = new ArrayList<>();
        final List<Trigger> triggers = new ArrayList<>();
    }

    static final class Menu {
        String id, title, permission;
        boolean open;
        int rows = 3;
        final Map<Integer, Button> buttons = new LinkedHashMap<>();
    }

    record Button(String item, int amount, String name, List<String> lore, List<String> commands, boolean close) {}

    final Map<String, Hud> huds = new LinkedHashMap<>();
    final Map<String, Menu> menus = new LinkedHashMap<>();

    CustomItem find(String name) {
        CustomItem exact = items.get(name);
        if (exact != null) return exact;
        for (CustomItem it : items.values()) {
            if (it.key.equalsIgnoreCase(name) || it.id.substring(it.id.indexOf(':') + 1).equalsIgnoreCase(name)) return it;
        }
        return null;
    }

    Glyph glyph(String id) {
        for (Glyph g : glyphs) if (g.id.equalsIgnoreCase(id)) return g;
        for (Glyph g : glyphs) if (g.id.substring(g.id.indexOf(':') + 1).equalsIgnoreCase(id)) return g;
        return null;
    }
}
