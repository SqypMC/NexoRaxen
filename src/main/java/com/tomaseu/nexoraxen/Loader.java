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
import java.util.Set;
import java.util.TreeSet;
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
        nativeHuds(data.resolve("huds"));
        checkHuds();
        menus(data.resolve("guis"));
        recipes();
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
        recipeFiles(root, format);
        if (format.equals("oraxen")) oraxenHuds(root.resolve("hud.yml"));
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
        armor(it, s, pack, mechanics);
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
        modifiers(it, s);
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
                equipment(Util.sec(y, "equipments"), ns);
                equipment(Util.sec(y, "armors_rendering"), ns);
                recipeCategories(Util.sec(y, "recipes"), ns);
                itemsAdderHuds(Util.sec(y, "huds"), ns);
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
        itemsAdderArmor(it, ns, s, behaviours, specific);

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

    // ---------------------------------------------------------------- armor

    private final Map<String, Map<String, String>> equipmentSets = new HashMap<>();

    private static String slot(String s) {
        if (s == null) return null;
        return switch (s.toUpperCase(Locale.ROOT)) {
            case "HEAD", "HELMET" -> "HEAD";
            case "CHEST", "CHESTPLATE" -> "CHEST";
            case "LEGS", "LEGGINGS" -> "LEGS";
            case "FEET", "BOOTS" -> "FEET";
            default -> null;
        };
    }

    /** "ruby_chestplate" and "my_pack:ruby_boots" both belong to the set "ruby". */
    static String armorSet(String id) {
        String name = Util.norm(id.substring(id.indexOf(':') + 1));
        for (String suffix : new String[]{"_helmet", "_chestplate", "_leggings", "_boots"}) {
            if (name.endsWith(suffix)) return name.substring(0, name.length() - suffix.length());
        }
        return null;
    }

    static String slotFor(Content.CustomItem it) {
        String own = slot(it.material.getEquipmentSlot().name());
        if (own != null) return own;
        String name = Util.norm(it.id);
        if (name.endsWith("_helmet")) return "HEAD";
        if (name.endsWith("_leggings")) return "LEGS";
        if (name.endsWith("_boots")) return "FEET";
        if (name.endsWith("_chestplate") || name.endsWith("_elytra") || it.armorLayers.containsKey("wings")) return "CHEST";
        return "HEAD";
    }

    private void armor(Content.CustomItem it, ConfigurationSection s, ConfigurationSection pack, ConfigurationSection mechanics) {
        ConfigurationSection equippable = Util.sec(Util.sec(s, "components"), "equippable");
        if (equippable != null) {
            it.equipSlot = slot(Util.str(equippable, "slot"));
            Object asset = Util.loose(equippable, "assetid", "model");
            if (asset != null) it.equipAsset = Util.ref(String.valueOf(asset), "minecraft");
        }
        Object found = Util.loose(s, "customarmor");
        if (found == null) found = Util.loose(pack, "customarmor");
        if (found instanceof ConfigurationSection custom) {
            String set = null;
            for (String key : custom.getKeys(false)) {
                String value = String.valueOf(custom.get(key));
                switch (key.toLowerCase(Locale.ROOT).replace("_", "")) {
                    case "id" -> set = value;
                    case "layer1" -> it.armorLayers.put("humanoid", Util.ref(value, "minecraft"));
                    case "layer2" -> it.armorLayers.put("humanoid_leggings", Util.ref(value, "minecraft"));
                    case "elytra" -> it.armorLayers.put("wings", Util.ref(value, "minecraft"));
                    default -> log.warning(it.id + ": mob armor layer " + key + " is not supported");
                }
            }
            if (it.equipAsset == null && !it.armorLayers.isEmpty()) {
                if (set == null) set = armorSet(it.id);
                it.equipAsset = "nexoraxen:" + Util.safe(set == null ? it.id : set);
            }
        }
        Object hat = Util.get(mechanics, "hat");
        boolean hatOff = "false".equalsIgnoreCase(String.valueOf(hat))
                || hat instanceof ConfigurationSection h && "false".equalsIgnoreCase(Util.str(h, "enabled"));
        if (it.equipSlot == null && hat != null && !hatOff) it.equipSlot = "HEAD";
        if (it.equipSlot == null && it.equipAsset != null) it.equipSlot = slotFor(it);
    }

    private void equipment(ConfigurationSection sets, String ns) {
        if (sets == null) return;
        for (String key : sets.getKeys(false)) {
            if (!(sets.get(key) instanceof ConfigurationSection s)) continue;
            Map<String, String> layers = new LinkedHashMap<>();
            String one = Util.str(s, "layer_1"), two = Util.str(s, "layer_2");
            if (one != null) layers.put("humanoid", Util.ref(one, ns));
            if (two != null) layers.put("humanoid_leggings", Util.ref(two, ns));
            equipmentSets.put(ns + ":" + Util.norm(key), layers);
        }
    }

    private void itemsAdderArmor(Content.CustomItem it, String ns, ConfigurationSection s,
                                 ConfigurationSection behaviours, ConfigurationSection specific) {
        ConfigurationSection equip = Util.sec(s, "equipment");
        ConfigurationSection old = Util.sec(specific, "armor");
        String set = Util.str(equip, "id");
        if (set == null) set = Util.str(old, "custom_armor");
        if (set != null) {
            it.equipAsset = Util.ref(set, ns);
            Map<String, String> layers = equipmentSets.get(it.equipAsset);
            if (layers == null) log.warning(it.id + ": unknown equipment " + set);
            else it.armorLayers.putAll(layers);
        }
        ConfigurationSection elytra = Util.sec(s, "elytra");
        if (elytra == null) elytra = Util.sec(Util.sec(s, "graphics"), "elytra");
        String wings = Util.str(elytra, "wings_texture");
        if (wings != null) {
            if (it.equipAsset == null) it.equipAsset = Util.ref(it.id, ns);
            it.armorLayers.put("wings", Util.ref(wings, ns));
        }
        it.equipSlot = slot(Util.str(old, "slot"));
        if (it.equipSlot == null) it.equipSlot = slot(Util.str(equip, "slot"));
        if (it.equipSlot == null && Util.get(behaviours, "hat") != null) it.equipSlot = "HEAD";
        if (it.equipSlot == null && (equip != null || old != null || it.equipAsset != null)) it.equipSlot = slotFor(it);
        ConfigurationSection modifiers = Util.sec(equip, "slot_attribute_modifiers");
        if (modifiers != null) attributes(it, modifiers, it.equipSlot);
    }

    private static void modifiers(Content.CustomItem it, ConfigurationSection s) {
        Object all = Util.loose(s, "attributemodifiers");
        if (all instanceof List<?> list) {
            for (Object o : list) {
                if (!(o instanceof Map<?, ?> m) || m.get("attribute") == null || !(m.get("amount") instanceof Number amount)) continue;
                Object operation = m.get("operation"), slot = m.get("slot");
                it.modifiers.add(new Content.Modifier(String.valueOf(m.get("attribute")), amount.doubleValue(),
                        operation == null ? "0" : String.valueOf(operation), slot == null ? null : String.valueOf(slot)));
            }
        } else if (all instanceof ConfigurationSection slots) { // ItemsAdder: slot -> attribute -> amount
            for (String slot : slots.getKeys(false)) {
                if (slots.get(slot) instanceof ConfigurationSection values) attributes(it, values, slot);
            }
        }
    }

    private static void attributes(Content.CustomItem it, ConfigurationSection values, String slot) {
        for (String key : values.getKeys(false)) {
            if (values.get(key) instanceof Number n) it.modifiers.add(new Content.Modifier(key, n.doubleValue(), "0", slot));
        }
    }

    // ---------------------------------------------------------------- recipes
    // Anything that cannot be reproduced exactly is skipped, never registered in a cheaper form.

    private record Pending(String format, String type, String id, String namespace, ConfigurationSection s) {}

    private final List<Pending> pending = new ArrayList<>();

    private void recipeFiles(Path root, String format) {
        Path dir = root.resolve("recipes");
        for (Path p : ymls(dir)) {
            Path relative = dir.relativize(p);
            String type = relative.getName(0).toString().toLowerCase(Locale.ROOT);
            if (relative.getNameCount() == 1) type = type.substring(0, type.lastIndexOf('.'));
            type = type.replace("_recipes", "");
            if (type.startsWith("disabled") || type.equals("tags")) continue;
            YamlConfiguration y = read(p);
            if (y == null) continue;
            for (String key : y.getKeys(false)) {
                if (y.get(key) instanceof ConfigurationSection s) pending.add(new Pending(format, type, key, null, s));
            }
        }
    }

    private void recipeCategories(ConfigurationSection recipes, String ns) {
        if (recipes == null) return;
        for (String type : recipes.getKeys(false)) {
            if (!(recipes.get(type) instanceof ConfigurationSection group)) continue;
            for (String key : group.getKeys(false)) {
                if (group.get(key) instanceof ConfigurationSection s) {
                    pending.add(new Pending("itemsadder", type.toLowerCase(Locale.ROOT), key, ns, s));
                }
            }
        }
    }

    private void recipes() {
        Set<String> unsupported = new TreeSet<>();
        for (Pending p : pending) {
            if ("false".equalsIgnoreCase(Util.str(p.s, "enabled"))) continue;
            try {
                if (p.namespace == null) nexoRecipe(p, unsupported);
                else itemsAdderRecipe(p, unsupported);
            } catch (RuntimeException e) {
                log.warning("Recipe " + p.id + " (" + p.format + " " + p.type + ") skipped: " + e.getMessage());
            }
        }
        if (!unsupported.isEmpty()) log.warning("Recipe types not supported yet: " + String.join(", ", unsupported));
    }

    private static String station(String type) {
        return switch (type) {
            case "shaped", "shapeless", "blasting", "smoking", "smithing" -> type;
            case "furnace", "smelting" -> "furnace";
            case "campfire", "campfire_cooking" -> "campfire";
            case "stonecutting", "stonecutter" -> "stonecutting";
            default -> null;
        };
    }

    private static int defaultTime(String type) {
        return type.equals("campfire") ? 600 : type.equals("furnace") ? 200 : 100;
    }

    private static Content.RecipeDef definition(Pending p, String type) {
        Content.RecipeDef r = new Content.RecipeDef();
        r.id = p.namespace == null ? p.id : p.namespace + ":" + p.id;
        r.format = p.format;
        r.type = type;
        r.permission = Util.str(p.s, "permission");
        if (r.permission == null) r.permission = Util.str(p.s, "permission_suffix");
        return r;
    }

    private static ConfigurationSection section(ConfigurationSection s, String key) {
        if (Util.loose(s, key) instanceof ConfigurationSection child) return child;
        throw new IllegalArgumentException("missing " + key);
    }

    private static String need(String value, String what) {
        if (value == null) throw new IllegalArgumentException("unknown or missing " + what);
        return value;
    }

    private static int number(ConfigurationSection s, String key, int fallback) {
        return Util.loose(s, key) instanceof Number n ? n.intValue() : fallback;
    }

    private static float experience(ConfigurationSection s, String key) {
        return Util.loose(s, key) instanceof Number n ? n.floatValue() : 0f;
    }

    private void finish(Content.RecipeDef r) {
        if (r.result.startsWith("tag:")) throw new IllegalArgumentException("a tag cannot be a result");
        if (r.type.equals("shaped")) {
            int width = r.shape.stream().mapToInt(String::length).max().orElse(0);
            if (r.shape.isEmpty() || r.shape.size() > 3 || width == 0 || width > 3) {
                throw new IllegalArgumentException("the shape must be 1 to 3 rows of 1 to 3 characters");
            }
            Set<Character> used = new java.util.HashSet<>();
            for (int i = 0; i < r.shape.size(); i++) {
                StringBuilder row = new StringBuilder();
                for (int x = 0; x < width; x++) {
                    char symbol = x < r.shape.get(i).length() ? r.shape.get(i).charAt(x) : ' ';
                    if (r.key.containsKey(symbol)) used.add(symbol);
                    row.append(r.key.containsKey(symbol) ? symbol : ' ');
                }
                r.shape.set(i, row.toString());
            }
            r.key.keySet().retainAll(used);
            if (used.isEmpty()) throw new IllegalArgumentException("no ingredients");
        }
        if (r.type.equals("shapeless") && (r.shapeless.isEmpty() || r.shapeless.size() > 9)) {
            throw new IllegalArgumentException("a shapeless recipe needs 1 to 9 ingredients");
        }
        content.recipes.add(r);
    }

    private String custom(String format, String id) {
        for (Content.CustomItem it : content.items.values()) {
            if (it.format.equals(format) && it.id.equalsIgnoreCase(id)) return "item:" + it.key;
        }
        for (Content.CustomItem it : content.items.values()) {
            if (it.id.equalsIgnoreCase(id) || it.key.equalsIgnoreCase(id)) return "item:" + it.key;
        }
        return null;
    }

    private static String vanilla(String name) {
        Material m = Material.matchMaterial(name);
        return m != null && m.isItem() ? "material:" + m.name() : null;
    }

    private String nexoIngredient(ConfigurationSection s, String format) {
        Object item = Util.loose(s, "nexoitem", "oraxenitem");
        if (item != null) return custom(format, String.valueOf(item));
        Object type = Util.loose(s, "minecrafttype", "minecraftitem");
        if (type != null) return vanilla(String.valueOf(type));
        Object tag = Util.loose(s, "tag", "minecrafttag");
        return tag == null ? null : "tag:" + Util.ref(String.valueOf(tag).replace("#", ""), "minecraft");
    }

    private void nexoRecipe(Pending p, Set<String> unsupported) {
        String type = station(p.type);
        if (type == null || Util.get(p.s, "trim_pattern") != null) {
            unsupported.add(p.type);
            return;
        }
        Content.RecipeDef r = definition(p, type);
        ConfigurationSection result = section(p.s, "result");
        r.result = need(nexoIngredient(result, p.format), "result");
        r.amount = number(result, "amount", 1);
        switch (type) {
            case "shaped" -> {
                r.shape.addAll(Util.list(Util.get(p.s, "shape")));
                ConfigurationSection ingredients = section(p.s, "ingredients");
                for (String symbol : ingredients.getKeys(false)) {
                    if (!(ingredients.get(symbol) instanceof ConfigurationSection s)) continue;
                    if (number(s, "amount", 1) > 1) throw new IllegalArgumentException("stacked shaped ingredients are not supported");
                    r.key.put(symbol.charAt(0), need(nexoIngredient(s, p.format), "ingredient " + symbol));
                }
            }
            case "shapeless" -> {
                ConfigurationSection ingredients = section(p.s, "ingredients");
                for (String name : ingredients.getKeys(false)) {
                    if (!(ingredients.get(name) instanceof ConfigurationSection s)) continue;
                    String ingredient = need(nexoIngredient(s, p.format), "ingredient " + name);
                    int amount = number(s, "amount", 1);
                    if (amount > 9) throw new IllegalArgumentException("too many ingredients");
                    for (int i = 0; i < amount; i++) r.shapeless.add(ingredient);
                }
            }
            case "smithing" -> {
                r.template = need(nexoIngredient(section(p.s, "template"), p.format), "template");
                r.base = need(nexoIngredient(section(p.s, "base"), p.format), "base");
                r.addition = need(nexoIngredient(section(p.s, "addition"), p.format), "addition");
                r.copy = !"false".equalsIgnoreCase(Util.str(p.s, "copy_components"));
            }
            default -> {
                r.input = need(nexoIngredient(section(p.s, "input"), p.format), "input");
                r.time = number(p.s, "cookingtime", defaultTime(type));
                r.experience = experience(p.s, "experience");
            }
        }
        finish(r);
    }

    private String itemsAdderIngredient(Object value, String ns) {
        if (value instanceof ConfigurationSection s) {
            if (Util.get(s, "potion_type") != null || number(s, "amount", 1) > 1) {
                throw new IllegalArgumentException("potion types and stacked ingredients are not supported");
            }
            value = Util.get(s, "item");
        }
        if (value == null) return null;
        String v = String.valueOf(value);
        if (!v.contains(":")) {
            String material = vanilla(v);
            return material != null ? material : custom("itemsadder", ns + ":" + v);
        }
        return v.toLowerCase(Locale.ROOT).startsWith("minecraft:") ? vanilla(v) : custom("itemsadder", v);
    }

    private void itemsAdderResult(Content.RecipeDef r, Pending p) {
        ConfigurationSection result = section(p.s, "result");
        r.result = need(itemsAdderIngredient(Util.get(result, "item"), p.namespace), "result");
        r.amount = number(result, "amount", 1);
    }

    private void itemsAdderCooking(Pending p, String type) {
        Content.RecipeDef r = definition(p, type);
        itemsAdderResult(r, p);
        r.input = need(itemsAdderIngredient(Util.get(p.s, "ingredient"), p.namespace), "ingredient");
        r.time = number(p.s, "cooktime", defaultTime(type));
        r.experience = experience(p.s, "exp");
        finish(r);
    }

    private void itemsAdderRecipe(Pending p, Set<String> unsupported) {
        String ns = p.namespace;
        if (p.type.equals("cooking")) {
            List<String> machines = Util.list(Util.get(p.s, "machines"));
            for (String machine : machines.isEmpty() ? List.of("FURNACE") : machines) {
                String type = switch (machine.toUpperCase(Locale.ROOT)) {
                    case "FURNACE" -> "furnace";
                    case "BLAST_FURNACE" -> "blasting";
                    case "SMOKER" -> "smoking";
                    case "CAMPFIRE", "SOUL_CAMPFIRE" -> "campfire";
                    default -> null;
                };
                if (type == null) unsupported.add(machine);
                else itemsAdderCooking(p, type);
            }
            return;
        }
        String type = p.type.equals("crafting_table")
                ? "true".equalsIgnoreCase(Util.str(p.s, "shapeless")) ? "shapeless" : "shaped"
                : station(p.type);
        if (type == null) {
            unsupported.add(p.type);
            return;
        }
        if (List.of("furnace", "blasting", "smoking", "campfire").contains(type)) {
            itemsAdderCooking(p, type);
            return;
        }
        Content.RecipeDef r = definition(p, type);
        itemsAdderResult(r, p);
        switch (type) {
            case "shaped" -> {
                r.shape.addAll(Util.list(Util.get(p.s, "pattern")));
                ConfigurationSection ingredients = section(p.s, "ingredients");
                for (String symbol : ingredients.getKeys(false)) {
                    r.key.put(symbol.charAt(0), need(itemsAdderIngredient(ingredients.get(symbol), ns), "ingredient " + symbol));
                }
            }
            case "shapeless" -> {
                Object all = Util.get(p.s, "ingredients");
                if (all instanceof ConfigurationSection ingredients) {
                    for (String name : ingredients.getKeys(false)) {
                        r.shapeless.add(need(itemsAdderIngredient(ingredients.get(name), ns), "ingredient " + name));
                    }
                } else {
                    for (String name : Util.list(all)) r.shapeless.add(need(itemsAdderIngredient(name, ns), "ingredient " + name));
                }
            }
            case "smithing" -> {
                r.template = need(itemsAdderIngredient(Util.get(p.s, "template"), ns), "template");
                r.base = need(itemsAdderIngredient(Util.get(p.s, "base"), ns), "base");
                r.addition = need(itemsAdderIngredient(Util.get(p.s, "addition"), ns), "addition");
            }
            default -> r.input = need(itemsAdderIngredient(Util.get(p.s, "ingredient"), ns), "ingredient");
        }
        finish(r);
    }

    // ---------------------------------------------------------------- HUDs and menus

    private static boolean isTrue(ConfigurationSection s, String key) {
        return "true".equalsIgnoreCase(Util.str(s, key));
    }

    private static boolean notFalse(ConfigurationSection s, String key) {
        return !"false".equalsIgnoreCase(Util.str(s, key));
    }

    private static double real(ConfigurationSection s, String key, double fallback) {
        return Util.loose(s, key) instanceof Number n ? n.doubleValue() : fallback;
    }

    private void addHud(Content.Hud h) {
        if (content.huds.containsKey(h.id)) h.id = h.format + "/" + h.id;
        content.huds.put(h.id, h);
    }

    private static Content.Hud hud(String id, String format) {
        Content.Hud h = new Content.Hud();
        h.id = id;
        h.format = format;
        return h;
    }

    private void nativeHuds(Path dir) {
        for (Path p : ymls(dir)) {
            YamlConfiguration y = read(p);
            if (y == null) continue;
            for (String key : y.getKeys(false)) {
                if (!(y.get(key) instanceof ConfigurationSection s) || !notFalse(s, "enabled")) continue;
                Content.Hud h = hud(key, "nexoraxen");
                h.text = Util.str(s, "text");
                if (h.text == null) {
                    log.warning("HUD " + key + " has no text");
                    continue;
                }
                h.bossbar = "bossbar".equalsIgnoreCase(Util.str(s, "type"));
                h.permission = Util.str(s, "permission");
                h.enabledByDefault = notFalse(s, "enabled_by_default");
                h.inWater = !isTrue(s, "disabled_in_water");
                h.spectator = isTrue(s, "show_in_spectator");
                h.hideBar = isTrue(s, "hide_bar");
                String color = Util.str(s, "color");
                h.color = color != null ? color : h.hideBar ? "WHITE" : "PURPLE";
                h.ticks = Math.max(2, Math.min(40, number(s, "updateticks", 10)));
                addHud(h);
            }
        }
    }

    private void oraxenHuds(Path file) {
        if (!Files.isRegularFile(file)) return;
        YamlConfiguration y = read(file);
        if (y == null) return;
        int ticks = number(y, "updatetimeinticks", 40);
        ConfigurationSection huds = Util.sec(y, "huds");
        if (ticks <= 0 || huds == null) return;
        for (String key : huds.getKeys(false)) {
            if (!(huds.get(key) instanceof ConfigurationSection s)) continue;
            Content.Hud h = hud(key, "oraxen");
            h.text = Util.str(s, "display_text");
            if (h.text == null) continue;
            String font = Util.str(s, "text_font");
            if (font != null && !font.endsWith("default")) h.text = "<font:" + Util.ref(font, "minecraft") + ">" + h.text;
            String permission = Util.str(s, "permission");
            if (permission != null && !permission.isBlank()) h.permission = permission;
            h.enabledByDefault = isTrue(s, "enabled_by_default");
            h.inWater = !isTrue(s, "disabled_whilst_in_water");
            h.spectator = isTrue(s, "enable_for_spectator_mode");
            h.ticks = Math.max(2, Math.min(40, ticks));
            addHud(h);
        }
    }

    private void itemsAdderHuds(ConfigurationSection huds, String ns) {
        if (huds == null) return;
        for (String key : huds.getKeys(false)) {
            if (!(huds.get(key) instanceof ConfigurationSection s) || !notFalse(s, "enabled")) continue;
            Content.Hud h = hud(ns + ":" + key, "itemsadder");
            h.type = String.valueOf(Util.str(s, "type")).toUpperCase(Locale.ROOT);
            if (!h.type.equals("FRAMES") && !h.type.equals("STATUS")) {
                log.warning("HUD " + h.id + ": type " + h.type + " is not supported");
                continue;
            }
            h.x = number(s, "xpositionpixels", 0);
            h.leftward = "LEFT".equalsIgnoreCase(Util.str(s, "direction"));
            ConfigurationSection show = Util.sec(s, "show");
            h.enabledByDefault = notFalse(show, "auto");
            h.creative = notFalse(show, "creative");
            h.inWater = notFalse(show, "underwater");
            h.riding = notFalse(show, "riding");
            h.worlds.addAll(Util.list(Util.get(s, "worlds")));
            ConfigurationSection value = Util.sec(s, "value");
            String stat = Util.str(value, "player_stat_name");
            h.stat = stat == null ? key : stat;
            h.start = real(value, "start", 0);
            h.min = real(value, "min", 0);
            h.max = real(value, "max", 10);
            triggers(h, Util.sec(value, "triggers"));
            ConfigurationSection images = Util.sec(s, "images");
            for (String frame : Util.list(Util.get(images, "frames"))) h.frames.add(frame.contains(":") ? frame : ns + ":" + frame);
            h.positive = image(images, "positive", ns);
            h.half = image(images, "half", ns);
            h.negative = image(images, "negative", ns);
            addHud(h);
        }
    }

    private void triggers(Content.Hud h, ConfigurationSection all) {
        if (all == null) return;
        for (String group : all.getKeys(false)) {
            if (!(all.get(group) instanceof ConfigurationSection rules)) continue;
            for (String name : rules.getKeys(false)) {
                if (!(rules.get(name) instanceof ConfigurationSection rule)) continue;
                Content.Trigger t = trigger(group.toLowerCase(Locale.ROOT), name.toLowerCase(Locale.ROOT), rule);
                if (t == null) log.warning("HUD " + h.id + ": trigger " + group + "." + name + " is not supported or incomplete");
                else h.triggers.add(t);
            }
        }
    }

    /** ItemsAdder rule names may carry a suffix, such as generic_over_time_60_minutes_inside. */
    private static Content.Trigger trigger(String group, String name, ConfigurationSection rule) {
        String event = null;
        if (group.equals("decrement") || group.equals("increment")) {
            if (name.startsWith("generic_over_time") || name.startsWith("biome_over_time")) event = "time";
            else if (name.startsWith("food_level_change")) event = "food";
            else if (name.startsWith("player_respawn")) event = "respawn";
        } else if (group.equals("on_min_value")) {
            if (name.startsWith("damage_player")) event = "damage";
            else if (name.startsWith("potion_effect")) event = "effect";
        }
        if (event == null) return null;
        int every = number(rule, "everyticks", 0);
        if ((event.equals("time") || group.equals("on_min_value")) && every <= 0) return null;
        String biome = Util.str(rule, "biome");
        if (name.startsWith("biome_over_time") && biome == null) return null;
        String effect = null;
        if (event.equals("effect")) {
            effect = effectName(Util.str(rule, "type"));
            if (effect == null) return null;
        }
        return new Content.Trigger(group, event, every, number(rule, "minskylight", 0), number(rule, "maxskylight", 15),
                biome == null ? null : Util.norm(biome).replace("minecraft:", ""),
                real(rule, event.equals("damage") ? "damage" : "amount", 0),
                effect, number(rule, "amplifier", 0), number(rule, "duration", 100));
    }

    /** Accepts the old Bukkit effect names that ItemsAdder configs use. */
    private static String effectName(String type) {
        if (type == null) return null;
        String name = type.toLowerCase(Locale.ROOT).replace("minecraft:", "");
        name = switch (name) {
            case "slow" -> "slowness";
            case "fast_digging" -> "haste";
            case "slow_digging" -> "mining_fatigue";
            case "increase_damage" -> "strength";
            case "heal" -> "instant_health";
            case "harm" -> "instant_damage";
            case "jump" -> "jump_boost";
            case "confusion" -> "nausea";
            case "damage_resistance" -> "resistance";
            default -> name;
        };
        return name.matches("[a-z_]+") && Huds.effect(name) != null ? name : null;
    }

    private static String image(ConfigurationSection images, String key, String ns) {
        String id = Util.str(images, key);
        return id == null || id.contains(":") ? id : ns + ":" + id;
    }

    private void checkHuds() {
        content.huds.values().removeIf(h -> {
            if (h.type.equals("TEXT")) return false;
            boolean frames = h.type.equals("FRAMES");
            List<String> wanted = frames ? h.frames
                    : Stream.of(h.positive, h.half, h.negative).filter(Objects::nonNull).toList();
            List<String> missing = wanted.stream().filter(id -> content.glyph(id) == null).toList();
            if (missing.isEmpty() && (frames ? !h.frames.isEmpty() : h.positive != null)) return false;
            log.warning("HUD " + h.id + " skipped, missing font images " + missing);
            return true;
        });
    }

    private void menus(Path dir) {
        for (Path p : ymls(dir)) {
            YamlConfiguration y = read(p);
            if (y == null) continue;
            for (String key : y.getKeys(false)) {
                if (!(y.get(key) instanceof ConfigurationSection s)) continue;
                Content.Menu m = new Content.Menu();
                m.id = key.toLowerCase(Locale.ROOT);
                String title = Util.str(s, "title");
                m.title = title == null ? key : title;
                m.permission = Util.str(s, "permission");
                m.open = isTrue(s, "public");
                m.rows = Math.max(1, Math.min(6, number(s, "rows", 3)));
                ConfigurationSection items = Util.sec(s, "items");
                if (items != null) {
                    for (String slot : items.getKeys(false)) {
                        if (!(items.get(slot) instanceof ConfigurationSection b)) continue;
                        if (!slot.matches("\\d{1,2}") || Integer.parseInt(slot) >= m.rows * 9) {
                            log.warning("Menu " + key + ": " + slot + " is not a slot of this menu");
                            continue;
                        }
                        String item = Util.str(b, "item");
                        if (item != null && content.find(item) == null && Material.matchMaterial(item) == null) {
                            log.warning("Menu " + key + ": unknown item " + item);
                        }
                        m.buttons.put(Integer.parseInt(slot), new Content.Button(item, number(b, "amount", 1),
                                Util.str(b, "name"), Util.list(Util.get(b, "lore")),
                                Util.list(Util.get(b, "commands")), isTrue(b, "close")));
                    }
                }
                content.menus.put(m.id, m);
            }
        }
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
