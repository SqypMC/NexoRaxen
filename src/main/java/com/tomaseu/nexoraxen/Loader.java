package com.tomaseu.nexoraxen;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Logger;
import java.util.stream.Stream;

/** Reads the three config formats into one model. */
final class Loader {
    private final Logger log;
    private final Content content = new Content();

    Loader(Logger log) {
        this.log = log;
    }

    Content load(Path data, boolean importExisting) {
        for (String plugin : new String[]{"Nexo", "Oraxen", "ItemsAdder"}) {
            String format = plugin.toLowerCase(Locale.ROOT);
            List<Path> roots = new ArrayList<>();
            roots.add(data.resolve(format));
            Path existing = data.resolveSibling(plugin);
            if (importExisting && Files.isDirectory(existing) && Bukkit.getPluginManager().getPlugin(plugin) == null) {
                roots.add(existing);
            }
            for (Path root : roots) {
                if (!Files.isDirectory(root)) continue;
                if (format.equals("itemsadder")) itemsAdder(root);
                else nexoLike(root, format);
            }
        }
        external(data.resolve("external_packs"));
        return content;
    }

    // ---------------------------------------------------------------- files

    private static List<Path> children(Path dir) {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.list(dir)) {
            return s.sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static boolean isYml(Path p) {
        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
        return Files.isRegularFile(p) && (n.endsWith(".yml") || n.endsWith(".yaml"));
    }

    private static List<Path> ymls(Path dir) {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(Loader::isYml).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private YamlConfiguration read(Path p) {
        try {
            return Util.yaml(p.toFile());
        } catch (Exception e) {
            log.warning("Could not read " + p + ": " + e.getMessage());
            return null;
        }
    }

    private void asset(Path dir, String prefix) {
        if (Files.isDirectory(dir)) content.assets.add(new Content.AssetDir(dir, prefix));
    }

    private void external(Path dir) {
        for (Path p : children(dir)) {
            if (Files.isDirectory(p)) asset(p.resolve("assets"), "assets/");
            else if (p.toString().toLowerCase(Locale.ROOT).endsWith(".zip")) content.zips.add(p);
        }
    }

    // ---------------------------------------------------------------- Nexo and Oraxen

    private void nexoLike(Path root, String format) {
        Map<String, ConfigurationSection> raw = new LinkedHashMap<>();
        for (Path p : ymls(root.resolve("items"))) {
            YamlConfiguration y = read(p);
            if (y == null) continue;
            for (String key : y.getKeys(false)) {
                if (y.get(key) instanceof ConfigurationSection s) raw.put(key, s);
            }
        }
        raw.forEach((id, s) -> {
            if ("true".equalsIgnoreCase(Util.str(s, "template"))) return;
            try {
                nexoItem(id, inherit(id, s, raw, 0), format);
            } catch (RuntimeException e) {
                log.warning(format + " item " + id + " skipped: " + e);
            }
        });
        for (Path p : ymls(root.resolve("glyphs"))) glyphs(read(p), format);
        sounds(root.resolve("sounds.yml"));
        sounds(root.resolve("sound.yml"));
        Path pack = root.resolve("pack");
        asset(pack.resolve("assets"), "assets/");
        for (String folder : new String[]{"textures", "models", "sounds", "font", "lang"}) {
            asset(pack.resolve(folder), "assets/minecraft/" + folder + "/");
        }
        external(pack.resolve("external_packs"));
    }

    private ConfigurationSection inherit(String id, ConfigurationSection s, Map<String, ConfigurationSection> raw, int depth) {
        List<String> refs = Util.list(Util.get(s, "templates", "template"));
        refs.removeIf(r -> !raw.containsKey(r));
        if (refs.isEmpty() || depth > 5) return s;
        MemoryConfiguration merged = memory();
        for (String r : refs) merge(merged, inherit(id, raw.get(r), raw, depth + 1), id);
        merge(merged, s, id);
        return merged;
    }

    private static MemoryConfiguration memory() {
        MemoryConfiguration m = new MemoryConfiguration();
        m.options().pathSeparator(Util.SEP);
        return m;
    }

    private static void merge(ConfigurationSection into, ConfigurationSection from, String id) {
        for (String key : from.getKeys(false)) {
            Object value = from.get(key);
            if (value instanceof ConfigurationSection child) {
                ConfigurationSection target = into.getConfigurationSection(key);
                if (target == null) target = into.createSection(key);
                merge(target, child, id);
            } else if (value instanceof String text) {
                into.set(key, text.replace("<item_id>", id));
            } else if (value instanceof List<?> list) {
                into.set(key, list.stream().map(x -> x instanceof String t ? (Object) t.replace("<item_id>", id) : x).toList());
            } else {
                into.set(key, value);
            }
        }
    }

    private void nexoItem(String id, ConfigurationSection s, String format) {
        Content.CustomItem it = new Content.CustomItem(id, format);
        it.material = material(Util.str(s, "material"), id);
        it.itemName = Util.str(s, "itemname", "item_name", "name", "displayname", "display_name");
        it.customName = Util.str(s, "customname", "custom_name");
        it.lore = Util.list(Util.get(s, "lore"));
        common(it, s);

        ConfigurationSection pack = Util.sec(s, "pack");
        ConfigurationSection mechanics = Util.sec(s, "mechanics");
        ConfigurationSection block = Util.sec(mechanics, "custom_block", "noteblock", "block");
        if (block != null) {
            String type = Util.str(block, "type");
            if (type == null || type.equalsIgnoreCase("NOTEBLOCK") || type.equalsIgnoreCase("FULL")) {
                it.block = true;
                it.variation = Util.num(block, "custom_variation", "custom-variation");
                String model = Util.str(block, "model");
                if (model == null) model = Util.str(Util.sec(block, "appearance"), "model");
                it.blockModel = Util.ref(model, "minecraft");
            } else {
                log.warning(id + ": custom block type " + type + " is not supported (only note blocks).");
            }
        }
        ConfigurationSection furniture = Util.sec(mechanics, "furniture");
        if (furniture != null) {
            it.furniture = true;
            ConfigurationSection props = Util.sec(furniture, "properties", "display_entity_properties");
            it.transform = Util.str(props, "display_transform");
            Object scale = Util.get(props, "scale");
            if (scale != null) {
                try {
                    it.scale = Float.parseFloat(String.valueOf(scale).split(",")[0].trim());
                } catch (NumberFormatException e) {
                    log.warning(id + ": unreadable furniture scale " + scale);
                }
            }
        }
        if (pack != null) {
            it.customModelData = Util.num(pack, "custom_model_data");
            it.model = Util.ref(Util.str(pack, "model"), "minecraft");
            it.parent = Util.ref(Util.str(pack, "parent_model"), "minecraft");
            it.pulling = refs(Util.get(pack, "pulling_models"), "minecraft");
            it.pullingTextures = refs(Util.get(pack, "pulling_textures"), "minecraft");
            it.blocking = Util.ref(Util.str(pack, "blocking_model"), "minecraft");
            it.blockingTexture = Util.ref(Util.str(pack, "blocking_texture"), "minecraft");
            it.cast = Util.ref(Util.str(pack, "cast_model"), "minecraft");
            it.castTexture = Util.ref(Util.str(pack, "cast_texture"), "minecraft");
            it.charged = Util.ref(Util.str(pack, "charged_model"), "minecraft");
            it.firework = Util.ref(Util.str(pack, "firework_model"), "minecraft");
            Object textures = Util.get(pack, "textures");
            if (textures == null) textures = Util.get(pack, "texture");
            textures(it, textures, "minecraft");
        }
        add(it);
    }

    private static void common(Content.CustomItem it, ConfigurationSection s) {
        ConfigurationSection comp = Util.sec(s, "components");
        it.itemModel = Util.ref(Util.str(comp, "item_model"), "minecraft");
        it.maxStack = Util.num(comp, "max_stack_size");
        if (it.maxStack == null) it.maxStack = Util.num(s, "max_stack_size");
        it.maxDamage = Util.num(comp, "max_damage");
        if (it.maxDamage == null) it.maxDamage = Util.num(Util.sec(comp, "durability"), "value");
        if (it.maxDamage == null) it.maxDamage = Util.num(Util.sec(Util.sec(s, "mechanics"), "durability"), "value");
        if (it.maxDamage == null) it.maxDamage = Util.num(Util.sec(s, "durability"), "max_durability");
        it.unbreakable = "true".equalsIgnoreCase(Util.str(s, "unbreakable"));
        it.flags = Util.list(Util.get(s, "itemflags", "item_flags"));
        ConfigurationSection enchants = Util.sec(s, "enchantments", "enchants");
        if (enchants != null) {
            for (String key : enchants.getKeys(false)) {
                Integer level = Util.num(enchants, key);
                if (level != null) it.enchants.put(key, level);
            }
        } else {
            for (String line : Util.list(Util.get(s, "enchants", "enchantments"))) {
                int i = line.lastIndexOf(':');
                if (i > 0 && line.substring(i + 1).matches("\\d+")) {
                    it.enchants.put(line.substring(0, i), Integer.parseInt(line.substring(i + 1)));
                }
            }
        }
    }

    private static List<String> refs(Object o, String namespace) {
        List<String> out = new ArrayList<>();
        for (String s : Util.list(o)) {
            String r = Util.ref(s, namespace);
            if (r != null) out.add(r);
        }
        return out;
    }

    private static String defaultParent(Material m) {
        String n = m.name();
        if (n.equals("FISHING_ROD")) return "minecraft:item/handheld_rod";
        boolean tool = n.endsWith("_SWORD") || n.endsWith("_AXE") || n.endsWith("_PICKAXE") || n.endsWith("_SHOVEL")
                || n.endsWith("_HOE") || n.endsWith("_SPEAR") || n.equals("STICK") || n.equals("MACE");
        return tool ? "minecraft:item/handheld" : "minecraft:item/generated";
    }

    private static String[] slots(String parent) {
        return switch (parent.substring(parent.indexOf(':') + 1)) {
            case "block/cube_all" -> new String[]{"all"};
            case "block/cube_column", "block/cube_column_horizontal" -> new String[]{"end", "side"};
            case "block/cross" -> new String[]{"cross"};
            case "block/cube_top" -> new String[]{"top", "side"};
            case "block/orientable" -> new String[]{"front", "side", "top"};
            case "block/orientable_vertical" -> new String[]{"front", "side"};
            case "block/cube_bottom_top" -> new String[]{"top", "bottom", "side"};
            case "block/cube" -> new String[]{"down", "up", "north", "south", "west", "east"};
            default -> null;
        };
    }

    private static void textures(Content.CustomItem it, Object raw, String namespace) {
        if (raw == null) return;
        if (it.parent == null) it.parent = it.block ? "minecraft:block/cube_all" : defaultParent(it.material);
        if (raw instanceof ConfigurationSection map) {
            for (String key : map.getKeys(false)) {
                String r = Util.ref(Util.str(map, key), namespace);
                if (r != null) it.textures.put(key, r);
            }
            return;
        }
        List<String> list = refs(raw, namespace);
        if (list.isEmpty()) return;
        String[] keys = slots(it.parent);
        if (keys == null) {
            for (int i = 0; i < list.size(); i++) it.textures.put("layer" + i, list.get(i));
        } else {
            for (int i = 0; i < keys.length; i++) it.textures.put(keys[i], list.get(Math.min(i, list.size() - 1)));
        }
    }

    private void glyphs(YamlConfiguration y, String format) {
        if (y == null) return;
        for (String key : y.getKeys(false)) {
            if (!(y.get(key) instanceof ConfigurationSection s)) continue;
            String texture = Util.ref(Util.str(s, "texture"), "minecraft");
            if (texture == null) continue;
            Content.Glyph g = new Content.Glyph();
            g.id = key;
            g.format = format;
            g.texture = texture;
            Integer ascent = Util.num(s, "ascent"), height = Util.num(s, "height");
            Integer rows = Util.num(s, "rows"), columns = Util.num(s, "columns");
            if (height != null) g.height = height;
            g.ascent = ascent != null ? ascent : Math.min(8, g.height);
            if (rows != null) g.rows = Math.max(1, rows);
            if (columns != null) g.columns = Math.max(1, columns);
            String font = Util.ref(Util.str(s, "font"), "minecraft");
            if (font != null) g.font = font;
            g.chars = Util.str(s, "char", "unicode", "symbol");
            Integer code = Util.num(s, "code");
            if (g.chars == null && code != null && code > 0) g.chars = new String(Character.toChars(code));
            ConfigurationSection chat = Util.sec(s, "chat");
            g.placeholders.addAll(Util.list(Util.get(s, "placeholders")));
            g.placeholders.addAll(Util.list(Util.get(chat, "placeholders")));
            g.placeholders.removeIf(String::isBlank);
            g.permission = Util.str(s, "permission");
            if (g.permission == null) g.permission = Util.str(chat, "permission");
            content.glyphs.add(g);
        }
    }

    private void sounds(Path file) {
        if (!Files.isRegularFile(file)) return;
        YamlConfiguration y = read(file);
        if (y == null) return;
        Object all = y.get("sounds");
        if (all instanceof List<?> list) {
            for (Object o : list) {
                if (!(o instanceof Map<?, ?> map)) continue;
                MemoryConfiguration s = memory();
                map.forEach((k, v) -> s.set(String.valueOf(k), v));
                sound(Util.str(s, "id"), s, "minecraft");
            }
        } else if (all instanceof ConfigurationSection map) {
            for (String key : map.getKeys(false)) {
                if (map.get(key) instanceof ConfigurationSection s) sound(key, s, "minecraft");
            }
        }
    }

    private void sound(String id, ConfigurationSection s, String namespace) {
        if (id == null) return;
        List<Object> raw = new ArrayList<>();
        Object o = Util.get(s, "sounds");
        if (o == null) o = Util.get(s, "sound", "path");
        if (o instanceof List<?> list) raw.addAll(list);
        else if (o != null) raw.add(o);
        ConfigurationSection variants = Util.sec(s, "variants");
        if (variants != null) {
            for (String key : variants.getKeys(false)) {
                String path = Util.str(Util.sec(variants, key), "path");
                if (path != null) raw.add(path);
            }
        }
        List<String> files = new ArrayList<>();
        for (Object f : raw) {
            Object name = f instanceof Map<?, ?> m ? m.get("name") : f;
            if (name != null) files.add(Util.ref(String.valueOf(name), namespace));
        }
        files.removeIf(Objects::isNull);
        if (files.isEmpty()) return;
        String full = Util.ref(id, namespace);
        int i = full.indexOf(':');
        content.sounds.add(new Content.SoundDef(full.substring(0, i), full.substring(i + 1), files,
                Util.str(s, "subtitle"), "true".equalsIgnoreCase(Util.str(s, "stream")),
                decimal(s, "volume"), decimal(s, "pitch")));
    }

    private static float decimal(ConfigurationSection s, String key) {
        return Util.get(s, key) instanceof Number n ? n.floatValue() : 1f;
    }

    // ---------------------------------------------------------------- ItemsAdder

    private void itemsAdder(Path root) {
        asset(root.resolve("data/resource_pack/assets"), "assets/");
        List<Path> packs = new ArrayList<>(children(root.resolve("contents")));
        packs.addAll(children(root.resolve("data/items_packs")));
        Map<String, ConfigurationSection> items = new LinkedHashMap<>();
        Map<String, String> dictionary = new HashMap<>();

        for (Path pack : packs) {
            boolean single = isYml(pack);
            String folder = Util.norm(pack.getFileName().toString());
            if (single) folder = folder.substring(0, folder.lastIndexOf('.'));
            String first = null;
            for (Path p : single ? List.of(pack) : ymls(pack)) {
                if (!single && pack.relativize(p).toString().startsWith("resource")) continue;
                YamlConfiguration y = read(p);
                if (y == null) continue;
                ConfigurationSection info = Util.sec(y, "info");
                String declared = Util.str(info, "namespace");
                String ns = declared == null ? folder : Util.norm(declared);
                if (first == null) first = ns;
                ConfigurationSection dict = Util.sec(y, "dictionary");
                if (dict != null) {
                    String lang = Util.str(info, "dictionary-lang");
                    if (lang == null || lang.equalsIgnoreCase("en")) {
                        for (String key : dict.getKeys(false)) dictionary.put(key, String.valueOf(dict.get(key)));
                    }
                }
                ConfigurationSection section = Util.sec(y, "items");
                if (section != null) {
                    for (String key : section.getKeys(false)) {
                        if (section.get(key) instanceof ConfigurationSection s) items.put(ns + ":" + key, s);
                    }
                }
                images(Util.sec(y, "font_images"), ns);
                ConfigurationSection sounds = Util.sec(y, "sounds");
                if (sounds != null) {
                    for (String key : sounds.getKeys(false)) {
                        if (sounds.get(key) instanceof ConfigurationSection s) sound(ns + ":" + key, s, ns);
                    }
                }
            }
            if (!Files.isDirectory(pack)) continue;
            String ns = first == null ? folder : first;
            for (String sub : new String[]{"textures", "models", "sounds"}) {
                asset(pack.resolve(sub), "assets/" + ns + "/" + sub + "/");
            }
            for (String rp : new String[]{"resourcepack", "resource_pack"}) {
                for (Path child : children(pack.resolve(rp))) {
                    String name = child.getFileName().toString();
                    if (name.equals("assets")) asset(child, "assets/");
                    else if (name.equals("textures") || name.equals("models") || name.equals("sounds")) {
                        asset(child, "assets/" + ns + "/" + name + "/");
                    } else asset(child, "assets/" + name + "/");
                }
            }
        }

        items.forEach((id, s) -> {
            if ("false".equalsIgnoreCase(Util.str(s, "enabled")) || "true".equalsIgnoreCase(Util.str(s, "template"))) return;
            try {
                String ns = id.substring(0, id.indexOf(':'));
                ConfigurationSection effective = s;
                String base = Util.str(s, "variant_of");
                if (base != null) {
                    ConfigurationSection parent = items.get(base.contains(":") ? base : ns + ":" + base);
                    if (parent != null) {
                        MemoryConfiguration merged = memory();
                        merge(merged, parent, id);
                        merge(merged, s, id);
                        effective = merged;
                    }
                }
                itemsAdderItem(ns, id, effective, dictionary);
            } catch (RuntimeException e) {
                log.warning("itemsadder item " + id + " skipped: " + e);
            }
        });
    }

    private void images(ConfigurationSection images, String ns) {
        if (images == null) return;
        for (String key : images.getKeys(false)) {
            if (!(images.get(key) instanceof ConfigurationSection s) || "false".equalsIgnoreCase(Util.str(s, "enabled"))) continue;
            String texture = Util.ref(Util.str(s, "path", "texture"), ns);
            if (texture == null) continue;
            Content.Glyph g = new Content.Glyph();
            g.id = ns + ":" + key;
            g.format = "itemsadder";
            g.texture = texture;
            Integer height = Util.num(s, "scale_ratio"), ascent = Util.num(s, "y_position");
            g.height = height == null ? 9 : height;
            g.ascent = ascent == null ? Math.min(8, g.height) : ascent;
            g.chars = Util.str(s, "symbol", "char");
            g.permission = Util.str(s, "permission");
            g.placeholders.add(":" + key + ":");
            content.glyphs.add(g);
        }
    }

    private void itemsAdderItem(String ns, String id, ConfigurationSection s, Map<String, String> dictionary) {
        Content.CustomItem it = new Content.CustomItem(id, "itemsadder");
        ConfigurationSection resource = Util.sec(s, "resource"), graphics = Util.sec(s, "graphics");
        String material = Util.str(resource, "material");
        if (material == null) material = Util.str(s, "material");
        it.material = material(material, id);
        String name = Util.str(s, "display_name", "name", "displayname");
        if (name != null) it.itemName = dictionary.getOrDefault(name, name);
        it.lore = Util.list(Util.get(s, "lore")).stream().map(l -> dictionary.getOrDefault(l, l)).toList();
        common(it, s);
        it.customModelData = Util.num(resource, "model_id");
        String model = Util.str(graphics, "model");
        if (model == null && !"true".equalsIgnoreCase(Util.str(resource, "generate"))) model = Util.str(resource, "model_path");
        it.model = Util.ref(model, ns);
        it.parent = Util.ref(Util.str(graphics, "parent_model", "parent"), "minecraft");
        Object textures = Util.get(graphics, "textures", "texture");
        if (textures == null) textures = Util.get(resource, "textures", "texture");

        ConfigurationSection behaviours = Util.sec(s, "behaviours", "behaviors");
        ConfigurationSection specific = Util.sec(s, "specific_properties");
        ConfigurationSection block = Util.sec(behaviours, "block");
        if (block == null) block = Util.sec(specific, "block");
        if (block != null) {
            String type = Util.str(Util.sec(block, "placed_model"), "type");
            if (type == null || type.equalsIgnoreCase("REAL_NOTE") || type.equalsIgnoreCase("REAL")) it.block = true;
            else log.warning(id + ": block type " + type + " is not supported (only note blocks).");
        }
        ConfigurationSection furniture = Util.sec(behaviours, "furniture");
        if (furniture == null) furniture = Util.sec(specific, "furniture");
        it.furniture = furniture != null;

        List<String> list = textures instanceof ConfigurationSection ? List.of() : refs(textures, ns);
        if (it.block && list.size() == 6) {
            if (it.parent == null) it.parent = "minecraft:block/cube";
            String[] faces = {"down", "east", "north", "south", "up", "west"};
            for (int i = 0; i < 6; i++) {
                String face = faces[i];
                String match = list.stream().filter(t -> t.endsWith("_" + face) || t.endsWith("/" + face)).findFirst().orElse(list.get(i));
                it.textures.put(face, match);
            }
        } else if (it.material == Material.BOW && list.size() == 4) {
            textures(it, list.get(0), ns);
            it.pullingTextures = new ArrayList<>(list.subList(1, 4));
        } else if (it.material == Material.FISHING_ROD && list.size() == 2) {
            textures(it, list.get(0), ns);
            it.castTexture = list.get(1);
        } else {
            textures(it, textures, ns);
        }
        add(it);
    }

    // ---------------------------------------------------------------- shared

    private Material material(String name, String id) {
        if (name == null) return Material.PAPER;
        Material m = Material.matchMaterial(name);
        if (m == null || !m.isItem()) {
            log.warning(id + ": unknown material " + name + ", using PAPER");
            return Material.PAPER;
        }
        return m;
    }

    private void add(Content.CustomItem it) {
        if (content.items.containsKey(it.key)) {
            it.key = it.format + "/" + it.id;
            log.warning("Duplicate item id " + it.id + ", the second one is registered as " + it.key);
        }
        content.items.put(it.key, it);
    }
}
