package com.tomaseu.nexoraxen;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Merges raw assets and generated files into one resource pack zip (client 1.21.4 and newer). */
final class PackBuilder {
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final Pattern VALID = Pattern.compile("[a-z0-9_./-]+");
    private static final Pattern MODEL = Pattern.compile("assets/([^/]+)/models/(.+)\\.json");
    private static final Pattern TEXTURE = Pattern.compile("assets/([^/]+)/textures/(.+)\\.png");
    private static final List<String> VANILLA_TEXTURES = List.of("block/", "item/", "entity/", "particle/", "gui/",
            "font/", "painting/", "mob_effect/", "environment/", "misc/", "map/", "colormap/", "models/", "trims/");

    private final TreeMap<String, byte[]> files = new TreeMap<>();
    private final Content content;
    private final Logger log;
    private final List<String> instruments;

    PackBuilder(Content content, Logger log, List<String> instruments) {
        this.content = content;
        this.log = log;
        this.instruments = instruments;
    }

    int size() {
        return files.size();
    }

    byte[] build(String description, Path icon) throws IOException {
        for (Path zip : content.zips) addZip(zip);
        for (Content.AssetDir dir : content.assets) addDir(dir);
        Set<String> blockModels = items();
        models(blockModels);
        armor();
        fonts();
        sounds();
        noteBlocks();
        hideBossBarTracks();
        JsonObject meta = obj("description", description, "pack_format", 46);
        JsonArray supported = new JsonArray();
        supported.add(46);
        supported.add(64);
        meta.add("supported_formats", supported);
        meta.addProperty("min_format", 46);
        meta.addProperty("max_format", 999);
        files.put("pack.mcmeta", bytes(obj("pack", meta)));
        if (Files.isRegularFile(icon)) files.put("pack.png", Files.readAllBytes(icon));
        return zip();
    }

    // ---------------------------------------------------------------- raw assets

    private void addDir(Content.AssetDir source) throws IOException {
        List<Path> found;
        try (Stream<Path> walk = Files.walk(source.dir())) {
            found = walk.filter(Files::isRegularFile).sorted().toList();
        }
        for (Path p : found) {
            String name = p.getFileName().toString();
            if (name.startsWith(".") || name.equalsIgnoreCase("Thumbs.db")) continue;
            String target = Util.norm(source.prefix() + source.dir().relativize(p).toString().replace('\\', '/'));
            if (!VALID.matcher(target).matches()) {
                log.warning("Skipped " + p + ": file names may only use a-z 0-9 _ . -");
                continue;
            }
            put(target, Files.readAllBytes(p));
        }
    }

    private void addZip(Path zip) throws IOException {
        int added = 0;
        try (InputStream in = Files.newInputStream(zip); ZipInputStream z = new ZipInputStream(in)) {
            for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
                String name = Util.norm(e.getName());
                if (e.isDirectory() || !VALID.matcher(name).matches() || name.contains("..")) continue;
                if (!name.startsWith("assets/") && !name.equals("pack.png")) continue;
                put(name, z.readAllBytes());
                added++;
            }
        }
        if (added == 0) log.warning(zip + " has no assets/ folder at its top level, nothing was taken from it.");
    }

    private void put(String path, byte[] data) {
        byte[] old = files.get(path);
        if (old != null && path.endsWith(".json")) {
            JsonObject a = parse(old), b = parse(data);
            if (a != null && b != null) {
                if (path.matches("assets/[^/]+/font/.*")) {
                    concat(a, b, "providers");
                    data = bytes(a);
                } else if (path.matches("assets/[^/]+/atlases/.*")) {
                    concat(a, b, "sources");
                    data = bytes(a);
                } else if (path.matches("assets/[^/]+/(lang/.*|sounds\\.json)")) {
                    for (Map.Entry<String, JsonElement> e : b.entrySet()) a.add(e.getKey(), e.getValue());
                    data = bytes(a);
                }
            }
        }
        files.put(path, data);
    }

    // ---------------------------------------------------------------- items

    private static String path(String ref, String folder, String extension) {
        int i = ref.indexOf(':');
        return "assets/" + ref.substring(0, i) + "/" + folder + "/" + ref.substring(i + 1) + extension;
    }

    private boolean hasModel(String ref) {
        return files.containsKey(path(ref, "models", ".json"));
    }

    private String variant(String safe, String suffix, String parent, String texture) {
        String ref = "nexoraxen:item/" + safe + "_" + suffix;
        Map<String, String> textures = new LinkedHashMap<>();
        textures.put("layer0", texture);
        writeModel(ref, parent == null ? "minecraft:item/generated" : parent, textures);
        return ref;
    }

    private void writeModel(String ref, String parent, Map<String, String> textures) {
        JsonObject model = new JsonObject();
        if (parent != null) model.addProperty("parent", parent);
        JsonObject t = new JsonObject();
        textures.forEach(t::addProperty);
        if (parent != null && parent.endsWith("block/cube") && !textures.containsKey("particle")) {
            t.addProperty("particle", textures.values().iterator().next());
        }
        model.add("textures", t);
        files.put(path(ref, "models", ".json"), bytes(model));
    }

    private Set<String> items() {
        Set<String> blockModels = new HashSet<>();
        for (Content.CustomItem it : content.items.values()) {
            String safe = Util.safe(it.key);
            String model = it.model;
            if (!it.textures.isEmpty() && (model == null || !hasModel(model))) {
                if (model == null) model = "nexoraxen:" + (it.block ? "block/" : "item/") + safe;
                writeModel(model, it.parent, it.textures);
            }
            if (model == null && it.blockModel != null && hasModel(it.blockModel)) model = it.blockModel;
            if (model == null) continue;
            if (!hasModel(model) && !model.startsWith("minecraft:item/") && !model.startsWith("minecraft:block/")) {
                log.warning(it.key + ": model " + model + " was not found");
            }
            if (it.block) {
                if (it.blockModel == null || !hasModel(it.blockModel)) it.blockModel = model;
                blockModels.add(it.blockModel);
            }
            List<String> pulling = new ArrayList<>(it.pulling);
            if (pulling.isEmpty()) {
                for (String t : it.pullingTextures) pulling.add(variant(safe, "pulling_" + pulling.size(), it.parent, t));
            }
            String blocking = it.blocking != null || it.blockingTexture == null ? it.blocking
                    : variant(safe, "blocking", it.parent, it.blockingTexture);
            String cast = it.cast != null || it.castTexture == null ? it.cast
                    : variant(safe, "cast", it.parent, it.castTexture);

            // A vanilla item_model given in the config must never be overwritten.
            if (it.itemModel != null && it.itemModel.startsWith("minecraft:")) continue;
            if (it.itemModel == null) it.itemModel = "nexoraxen:" + safe;
            String definition = path(it.itemModel, "items", ".json");
            if (!files.containsKey(definition)) {
                files.put(definition, bytes(definition(it, model, pulling, blocking, cast)));
            }
        }
        return blockModels;
    }

    private static JsonObject plain(String model) {
        return obj("type", "minecraft:model", "model", model);
    }

    private static JsonObject condition(String property, JsonObject onTrue, JsonObject onFalse) {
        return obj("type", "minecraft:condition", "property", property, "on_true", onTrue, "on_false", onFalse);
    }

    private JsonObject definition(Content.CustomItem it, String model, List<String> pulling, String blocking, String cast) {
        JsonObject result = plain(model);
        boolean crossbow = it.material.name().equals("CROSSBOW");
        if (!pulling.isEmpty()) {
            JsonObject range = obj("type", "minecraft:range_dispatch",
                    "property", crossbow ? "minecraft:crossbow/pull" : "minecraft:use_duration");
            if (!crossbow) range.addProperty("scale", 0.05);
            range.add("fallback", plain(pulling.get(0)));
            JsonArray entries = new JsonArray();
            double[] thresholds = crossbow ? new double[]{0.58, 1.0} : new double[]{0.65, 0.9};
            for (int i = 1; i < Math.min(pulling.size(), 3); i++) {
                entries.add(obj("threshold", thresholds[i - 1], "model", plain(pulling.get(i))));
            }
            range.add("entries", entries);
            result = condition("minecraft:using_item", range, result);
            if (crossbow && it.charged != null) {
                JsonArray cases = new JsonArray();
                cases.add(obj("when", "arrow", "model", plain(it.charged)));
                cases.add(obj("when", "rocket", "model", plain(it.firework != null ? it.firework : it.charged)));
                result = obj("type", "minecraft:select", "property", "minecraft:charge_type",
                        "cases", cases, "fallback", result);
            }
        } else if (blocking != null) {
            result = condition("minecraft:using_item", plain(blocking), result);
        } else if (cast != null) {
            result = condition("minecraft:fishing_rod/cast", plain(cast), result);
        }
        return obj("model", result);
    }

    // ---------------------------------------------------------------- model textures

    private static boolean vanilla(String ref) {
        if (!ref.startsWith("minecraft:")) return false;
        String p = ref.substring("minecraft:".length());
        return VANILLA_TEXTURES.stream().anyMatch(p::startsWith);
    }

    /**
     * Since 1.21.11 item/ and block/ textures live in different atlases and one model may not mix them.
     * Textures in other folders are in no atlas at all, so they are copied to where the client looks.
     */
    private void models(Set<String> blockModels) {
        Deque<String> queue = new ArrayDeque<>(blockModels);
        while (!queue.isEmpty()) {
            JsonObject model = parse(files.get(path(queue.pop(), "models", ".json")));
            if (model != null && model.has("parent")) {
                String parent = Util.ref(model.get("parent").getAsString(), "minecraft");
                if (hasModel(parent) && blockModels.add(parent)) queue.add(parent);
            }
        }
        for (String file : new ArrayList<>(files.keySet())) {
            Matcher m = MODEL.matcher(file);
            if (!m.matches()) continue;
            String namespace = m.group(1), ref = namespace + ":" + m.group(2);
            JsonObject model = parse(files.get(file));
            if (model == null) {
                log.warning(file + " is not valid JSON");
                continue;
            }
            boolean changed = false;
            if (model.has("parent")) {
                String parent = model.get("parent").getAsString();
                if (!parent.contains(":") && !hasModel("minecraft:" + parent) && hasModel(namespace + ":" + parent)) {
                    model.addProperty("parent", namespace + ":" + parent);
                    changed = true;
                }
            }
            if (model.has("textures") && model.get("textures").isJsonObject()) {
                JsonObject textures = model.getAsJsonObject("textures");
                Map<String, String> resolved = new LinkedHashMap<>();
                boolean block = blockModels.contains(ref);
                for (Map.Entry<String, JsonElement> e : textures.entrySet()) {
                    String value = sprite(e.getValue());
                    if (value == null || value.startsWith("#")) continue;
                    String texture = resolve(value, namespace);
                    resolved.put(e.getKey(), texture);
                    if (texture.substring(texture.indexOf(':') + 1).startsWith("block/")) block = true;
                }
                String folder = block ? "block/" : "item/";
                for (Map.Entry<String, String> e : resolved.entrySet()) {
                    String texture = e.getValue(), out = texture;
                    String png = path(texture, "textures", ".png");
                    if (files.containsKey(png)) {
                        String p = texture.substring(texture.indexOf(':') + 1);
                        if (!p.startsWith(folder)) {
                            out = "nexoraxen:" + folder + "gen/" + texture.substring(0, texture.indexOf(':')) + "/" + p;
                            String target = path(out, "textures", ".png");
                            files.put(target, files.get(png));
                            byte[] animation = files.get(png + ".mcmeta");
                            if (animation != null) files.put(target + ".mcmeta", animation);
                        }
                    } else if (!vanilla(texture)) {
                        log.warning("Model " + ref + ": missing texture " + texture);
                    }
                    JsonElement current = textures.get(e.getKey());
                    if (!out.equals(sprite(current))) {
                        if (current.isJsonObject()) current.getAsJsonObject().addProperty("sprite", out);
                        else textures.addProperty(e.getKey(), out);
                        changed = true;
                    }
                }
            }
            if (changed) files.put(file, bytes(model));
        }
    }

    private static String sprite(JsonElement e) {
        if (e.isJsonPrimitive()) return e.getAsString();
        if (e.isJsonObject() && e.getAsJsonObject().has("sprite")) return e.getAsJsonObject().get("sprite").getAsString();
        return null;
    }

    private String resolve(String value, String namespace) {
        String s = Util.norm(value);
        if (s.endsWith(".png")) s = s.substring(0, s.length() - 4);
        if (s.contains(":")) return s;
        if (files.containsKey("assets/minecraft/textures/" + s + ".png")) return "minecraft:" + s;
        if (files.containsKey("assets/" + namespace + "/textures/" + s + ".png")) return namespace + ":" + s;
        return "minecraft:" + s;
    }

    // ---------------------------------------------------------------- armor

    /** Finds textures/.../name.png in any namespace, preferring the given one. */
    private String findTexture(String namespace, String... names) {
        for (String name : names) {
            String best = null;
            for (String file : files.keySet()) {
                Matcher m = TEXTURE.matcher(file);
                if (!m.matches() || m.group(2).startsWith("entity/equipment/")) continue;
                if (!("/" + m.group(2)).endsWith("/" + name)) continue;
                String ref = m.group(1) + ":" + m.group(2);
                if (m.group(1).equals(namespace)) return ref;
                if (best == null) best = ref;
            }
            if (best != null) return best;
        }
        return null;
    }

    private void armor() {
        Map<String, Map<String, String>> assets = new LinkedHashMap<>();
        for (Content.CustomItem it : content.items.values()) {
            // Nexo and Oraxen convention: items named set_helmet etc. with set_armor_layer_1.png and _2.png
            String set = Loader.armorSet(it.id);
            boolean model3d = it.model != null && it.textures.isEmpty() && "HEAD".equals(Loader.slotFor(it));
            if (it.equipAsset == null && set != null && !model3d && !it.format.equals("itemsadder")
                    && findTexture("minecraft", set + "_armor_layer_1", set + "_armor_layer_2") != null) {
                it.equipAsset = "nexoraxen:" + Util.safe(set);
                if (it.equipSlot == null) it.equipSlot = Loader.slotFor(it);
            }
            if (it.equipAsset != null) {
                assets.computeIfAbsent(it.equipAsset, k -> new LinkedHashMap<>()).putAll(it.armorLayers);
            }
        }
        assets.forEach(this::equipment);
    }

    private void equipment(String asset, Map<String, String> explicit) {
        String json = path(asset, "equipment", ".json");
        if (files.containsKey(json)) return; // supplied by a pack
        String namespace = asset.substring(0, asset.indexOf(':')), name = asset.substring(asset.indexOf(':') + 1);
        Map<String, String> layers = new LinkedHashMap<>(explicit);
        if (layers.isEmpty()) {
            if (namespace.equals("minecraft")) return; // a vanilla look
            String last = name.substring(name.lastIndexOf('/') + 1);
            String body = findTexture(namespace, last + "_armor_layer_1", last + "_layer_1");
            String legs = findTexture(namespace, last + "_armor_layer_2", last + "_layer_2");
            String wings = findTexture(namespace, last.endsWith("_elytra") ? last : last + "_elytra");
            if (body != null) layers.put("humanoid", body);
            if (legs != null) layers.put("humanoid_leggings", legs);
            if (wings != null) layers.put("wings", wings);
        }
        JsonObject out = new JsonObject();
        layers.forEach((layer, texture) -> {
            byte[] png = files.get(path(texture, "textures", ".png"));
            if (png == null) {
                log.warning("Armor " + asset + ": missing texture " + texture);
                return;
            }
            files.put("assets/" + namespace + "/textures/entity/equipment/" + layer + "/" + name + ".png", png);
            JsonArray list = new JsonArray();
            list.add(obj("texture", asset));
            out.add(layer, list);
        });
        if (out.size() == 0) log.warning("Armor " + asset + ": no wear textures found, it will be invisible when worn");
        else files.put(json, bytes(obj("layers", out)));
    }

    // ---------------------------------------------------------------- fonts, sounds, blocks

    private void fonts() {
        Map<String, JsonArray> fonts = new TreeMap<>();
        for (Content.Glyph g : content.glyphs) {
            byte[] image = files.get(path(g.texture, "textures", ".png"));
            if (image == null && !vanilla(g.texture)) {
                log.warning("Glyph " + g.id + ": missing texture " + g.texture);
                continue;
            }
            int ascent = g.ascent;
            if (ascent > g.height) {
                log.warning("Glyph " + g.id + ": ascent is larger than height, using " + g.height);
                ascent = g.height;
            }
            if (image != null && image.length > 24) {
                int width = ByteBuffer.wrap(image, 16, 4).getInt(), height = ByteBuffer.wrap(image, 20, 4).getInt();
                if (width / g.columns > 256 || height / g.rows > 256) {
                    log.warning("Glyph " + g.id + ": a character may be at most 256x256 pixels, skipped");
                    continue;
                }
            }
            g.advance = advance(image, g);
            int[] points = g.chars.codePoints().toArray();
            if (points.length < g.rows * g.columns) {
                log.warning("Glyph " + g.id + ": needs " + g.rows * g.columns + " characters, skipped");
                continue;
            }
            JsonArray rows = new JsonArray();
            for (int r = 0; r < g.rows; r++) rows.add(new String(points, r * g.columns, g.columns));
            fonts.computeIfAbsent(g.font, k -> new JsonArray()).add(obj("type", "bitmap",
                    "file", g.texture + ".png", "ascent", ascent, "height", g.height, "chars", rows));
        }
        // Every font also gets the spacing characters used to position GUI and HUD images.
        JsonObject advances = new JsonObject();
        Shift.advances().forEach(advances::addProperty);
        fonts.computeIfAbsent("minecraft:default", k -> new JsonArray());
        fonts.forEach((font, providers) -> {
            providers.add(obj("type", "space", "advances", advances));
            put(path(font, "font", ".json"), bytes(obj("providers", providers)));
        });
    }

    private void sounds() {
        Map<String, JsonObject> namespaces = new TreeMap<>();
        for (Content.SoundDef s : content.sounds) {
            JsonArray list = new JsonArray();
            for (String file : s.files()) {
                if (!file.startsWith("minecraft:") && !files.containsKey(path(file, "sounds", ".ogg"))) {
                    log.warning("Sound " + s.namespace() + ":" + s.name() + ": missing file " + file + ".ogg");
                }
                JsonObject entry = obj("name", file);
                if (s.stream()) entry.addProperty("stream", true);
                if (s.volume() != 1f) entry.addProperty("volume", s.volume());
                if (s.pitch() != 1f) entry.addProperty("pitch", s.pitch());
                list.add(entry);
            }
            JsonObject definition = obj("sounds", list);
            if (s.subtitle() != null) definition.addProperty("subtitle", s.subtitle());
            namespaces.computeIfAbsent(s.namespace(), k -> new JsonObject()).add(s.name(), definition);
        }
        namespaces.forEach((ns, json) -> put("assets/" + ns + "/sounds.json", bytes(json)));
    }

    private void noteBlocks() {
        if (content.blocks.isEmpty()) return;
        Set<String> used = new HashSet<>();
        for (String state : content.blocks.keySet()) used.add(state.substring("instrument=".length(), state.indexOf(',')));
        JsonObject variants = new JsonObject();
        JsonObject normal = obj("model", "minecraft:block/note_block");
        for (String instrument : instruments) {
            if (!used.contains(instrument)) {
                variants.add("instrument=" + instrument, normal);
                continue;
            }
            for (int note = 0; note < 25; note++) {
                String state = "instrument=" + instrument + ",note=" + note;
                Content.CustomItem it = content.blocks.get(state);
                variants.add(state, it != null && it.blockModel != null ? obj("model", it.blockModel) : normal);
            }
        }
        files.put("assets/minecraft/blockstates/note_block.json", bytes(obj("variants", variants)));
    }

    // ---------------------------------------------------------------- HUD support

    /** How far the client moves the cursor after this glyph, worked out like its bitmap font does. */
    private static int advance(byte[] png, Content.Glyph g) {
        if (png == null) return g.height + 1; // vanilla textures are square
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
            if (image == null) return g.height + 1;
            int cellWidth = image.getWidth() / g.columns, cellHeight = image.getHeight() / g.rows;
            int used = cellWidth;
            scan:
            while (used > 0) {
                for (int y = 0; y < cellHeight; y++) {
                    if ((image.getRGB(used - 1, y) >>> 24) != 0) break scan;
                }
                used--;
            }
            return (int) (0.5 + used * ((float) g.height / cellHeight)) + 1;
        } catch (IOException | RuntimeException e) {
            return g.height + 1;
        }
    }

    /**
     * For text HUDs with hide_bar: only the empty track of their colour is made invisible. Their bar is
     * never filled, while other plugins' bars of that colour still show their filled part.
     */
    private void hideBossBarTracks() throws IOException {
        Set<String> colors = new HashSet<>();
        for (Content.Hud h : content.huds.values()) {
            if (h.bossbar && h.hideBar) colors.add(h.color.toLowerCase(Locale.ROOT));
        }
        colors.retainAll(List.of("pink", "blue", "red", "green", "yellow", "purple", "white"));
        if (colors.isEmpty()) return;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(182, 5, BufferedImage.TYPE_INT_ARGB), "png", out);
        for (String color : colors) {
            files.put("assets/minecraft/textures/gui/sprites/boss_bar/" + color + "_background.png", out.toByteArray());
        }
    }

    // ---------------------------------------------------------------- helpers

    private byte[] zip() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                ZipEntry entry = new ZipEntry(e.getKey());
                entry.setTime(315705600000L); // fixed, so an unchanged pack keeps the same hash
                z.putNextEntry(entry);
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static JsonObject parse(byte[] data) {
        if (data == null) return null;
        try {
            String s = new String(data, StandardCharsets.UTF_8);
            if (s.startsWith("\uFEFF")) s = s.substring(1);
            return JsonParser.parseString(s).getAsJsonObject();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static byte[] bytes(JsonElement json) {
        return GSON.toJson(json).getBytes(StandardCharsets.UTF_8);
    }

    private static void concat(JsonObject a, JsonObject b, String field) {
        JsonArray array = a.has(field) ? a.getAsJsonArray(field) : new JsonArray();
        if (b.has(field)) array.addAll(b.getAsJsonArray(field));
        a.add(field, array);
    }

    private static JsonObject obj(Object... pairs) {
        JsonObject o = new JsonObject();
        for (int i = 0; i < pairs.length; i += 2) {
            String key = (String) pairs[i];
            Object value = pairs[i + 1];
            if (value instanceof JsonElement e) o.add(key, e);
            else if (value instanceof Number n) o.addProperty(key, n);
            else if (value instanceof Boolean b) o.addProperty(key, b);
            else o.addProperty(key, String.valueOf(value));
        }
        return o;
    }
}
