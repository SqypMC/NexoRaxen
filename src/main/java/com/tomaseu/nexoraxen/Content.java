package com.tomaseu.nexoraxen;

import org.bukkit.Material;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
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
        final List<String> placeholders = new ArrayList<>();
    }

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
        return null;
    }
}
