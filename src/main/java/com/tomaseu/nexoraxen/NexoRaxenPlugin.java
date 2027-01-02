package com.tomaseu.nexoraxen;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Instrument;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.meta.components.EquippableComponent;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.NoteBlock;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class NexoRaxenPlugin extends JavaPlugin implements TabExecutor {
    private static final UUID PACK_ID = UUID.nameUUIDFromBytes("nexoraxen".getBytes(StandardCharsets.UTF_8));
    private static final Pattern GLYPH_TAG = Pattern.compile("<(?:glyph|g):([^>]+)>");
    private static final Pattern SHIFT_TAG = Pattern.compile("<(?:shift|s):(-?\\d{1,4})>|:offset_(-?\\d{1,4}):");
    private static final Pattern INSTRUMENT = Pattern.compile("instrument=([a-z_]+)");
    /** Harp is left out: placed vanilla note blocks use it. Only append to this list, saved worlds depend on it. */
    private static final String[] SLOTS = {"basedrum", "snare", "hat", "bass", "flute", "bell", "guitar", "chime",
            "xylophone", "iron_xylophone", "cow_bell", "didgeridoo", "bit", "banjo", "pling"};

    volatile Content content = new Content();
    private volatile PackServer.Pack pack;
    private final PackServer server = new PackServer(() -> pack);
    private final Recipes recipes = new Recipes(this);
    final Huds huds = new Huds(this);
    final Menus menus = new Menus(this);
    boolean papi;
    NamespacedKey itemKey, furnitureKey, displayKey;
    boolean noteBlocksSafe;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        itemKey = new NamespacedKey(this, "item");
        furnitureKey = new NamespacedKey(this, "furniture");
        displayKey = new NamespacedKey(this, "display");
        for (String folder : new String[]{"guis", "huds"}) {
            if (!new File(getDataFolder(), folder).exists()) saveResource(folder + "/example.yml", false);
        }
        for (String dir : new String[]{"nexo/items", "nexo/glyphs", "nexo/pack/assets", "oraxen/items",
                "oraxen/glyphs", "oraxen/pack/textures", "itemsadder/contents", "external_packs"}) {
            new File(getDataFolder(), dir).mkdirs();
        }
        noteBlocksSafe = YamlConfiguration.loadConfiguration(new File("config/paper-global.yml"))
                .getBoolean("block-updates.disable-noteblock-updates");
        try {
            load();
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Could not build the resource pack", e);
        }
        int port = getConfig().getInt("pack.port", 8163);
        try {
            server.start(port);
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Could not open port " + port + " for the pack server", e);
        }
        Bukkit.getPluginManager().registerEvents(new Listeners(this), this);
        Bukkit.getPluginManager().registerEvents(recipes, this);
        papi = Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null;
        Bukkit.getPluginManager().registerEvents(huds, this);
        Bukkit.getPluginManager().registerEvents(menus, this);
        if (papi) Papi.register(this);
        Bukkit.getOnlinePlayers().forEach(huds::start);
        PluginCommand command = getCommand("nexoraxen");
        command.setExecutor(this);
        command.setTabCompleter(this);
        if (!noteBlocksSafe && !content.blocks.isEmpty()) {
            getLogger().warning("Custom blocks cannot be placed until you set block-updates.disable-noteblock-updates: true"
                    + " in config/paper-global.yml and restart.");
        }
    }

    @Override
    public void onDisable() {
        server.stop();
    }

    // ---------------------------------------------------------------- loading

    synchronized void load() throws Exception {
        reloadConfig();
        Path dir = getDataFolder().toPath();
        Content next = new Loader(getLogger()).load(dir, getConfig().getBoolean("import-existing-folders", true));

        File dataFile = new File(getDataFolder(), "data.yml");
        YamlConfiguration data = new YamlConfiguration();
        data.options().pathSeparator(Util.SEP);
        if (dataFile.exists()) data.load(dataFile);
        assignGlyphs(next, data);
        assignBlocks(next, data);
        data.save(dataFile);

        PackBuilder builder = new PackBuilder(next, getLogger(), instruments());
        byte[] bytes = builder.build(getConfig().getString("pack.description", "NexoRaxen"), dir.resolve("pack.png"));
        for (Content.CustomItem it : next.items.values()) {
            try {
                create(next, it, 1);
            } catch (RuntimeException e) {
                getLogger().warning("Item " + it.key + " cannot be created: " + e);
            }
        }
        Files.createDirectories(dir.resolve("output"));
        Files.write(dir.resolve("output/NexoRaxen.zip"), bytes);
        Runnable registerRecipes = recipes.prepare(next);
        content = next;
        pack = new PackServer.Pack(bytes, sha1(bytes));
        if (Bukkit.isGlobalTickThread()) registerRecipes.run();
        else Bukkit.getGlobalRegionScheduler().execute(this, registerRecipes);
        long furniture = next.items.values().stream().filter(i -> i.furniture).count();
        getLogger().info("Loaded " + next.items.size() + " items, " + next.blocks.size() + " blocks, " + furniture
                + " furniture, " + next.glyphs.size() + " glyphs, " + next.sounds.size() + " sounds, "
                + next.items.values().stream().filter(i -> i.equipSlot != null).count() + " armor, "
                + next.recipes.size() + " recipes, " + next.huds.size() + " huds, " + next.menus.size() + " menus");
        getLogger().info("Pack: " + builder.size() + " files, " + bytes.length / 1024 + " KB, sha1 " + pack.hash());
    }

    private static String sha1(byte[] data) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
    }

    private static List<String> instruments() {
        NoteBlock data = (NoteBlock) Bukkit.createBlockData(Material.NOTE_BLOCK);
        List<String> out = new ArrayList<>();
        for (Instrument instrument : Instrument.values()) {
            data.setInstrument(instrument);
            Matcher m = INSTRUMENT.matcher(data.getAsString());
            if (m.find() && !out.contains(m.group(1))) out.add(m.group(1));
        }
        return out;
    }

    private static void assignGlyphs(Content c, YamlConfiguration data) {
        Set<Integer> used = new HashSet<>();
        Shift.advances().keySet().forEach(s -> s.codePoints().forEach(used::add));
        for (Content.Glyph g : c.glyphs) {
            if (g.chars != null && g.chars.isEmpty()) g.chars = null;
            if (g.chars != null) g.chars.codePoints().forEach(used::add);
        }
        String prefix = "glyphs" + Util.SEP;
        if (data.getConfigurationSection("glyphs") != null) {
            for (Object value : data.getConfigurationSection("glyphs").getValues(false).values()) {
                String.valueOf(value).codePoints().forEach(used::add);
            }
        }
        int next = 0xE000;
        for (Content.Glyph g : c.glyphs) {
            if (g.chars != null) continue;
            int needed = g.rows * g.columns;
            String key = prefix + g.format + ":" + g.id;
            String saved = data.getString(key);
            if (saved != null && saved.codePointCount(0, saved.length()) == needed) {
                g.chars = saved;
                continue;
            }
            StringBuilder chars = new StringBuilder();
            for (int n = 0; n < needed; n++) {
                while (used.contains(next)) next++;
                used.add(next);
                chars.appendCodePoint(next);
            }
            g.chars = chars.toString();
            data.set(key, g.chars);
        }
    }

    private static String state(int variation) {
        if (variation < 1 || variation > SLOTS.length * 25) return null;
        return "instrument=" + SLOTS[(variation - 1) / 25] + ",note=" + (variation - 1) % 25;
    }

    /** Gives every custom block a note block state and remembers it, so placed blocks never change. */
    private void assignBlocks(Content c, YamlConfiguration data) {
        String prefix = "blocks" + Util.SEP;
        Set<String> taken = new HashSet<>();
        if (data.getConfigurationSection("blocks") != null) {
            data.getConfigurationSection("blocks").getValues(false).values().forEach(v -> taken.add(String.valueOf(v)));
        }
        List<Content.CustomItem> fresh = new ArrayList<>();
        for (Content.CustomItem it : c.items.values()) {
            if (!it.block) continue;
            it.blockState = data.getString(prefix + it.key);
            if (it.blockState == null) fresh.add(it);
        }
        for (Content.CustomItem it : fresh) {
            String wanted = it.variation == null ? null : state(it.variation);
            if (wanted != null && taken.add(wanted)) it.blockState = wanted;
        }
        int variation = 1;
        for (Content.CustomItem it : fresh) {
            while (it.blockState == null && state(variation) != null) {
                String candidate = state(variation++);
                if (taken.add(candidate)) it.blockState = candidate;
            }
            if (it.blockState == null) getLogger().warning(it.key + ": no free note block state left");
        }
        for (Content.CustomItem it : c.items.values()) {
            if (!it.block) continue;
            if (it.blockState == null) {
                it.block = false;
                continue;
            }
            c.blocks.put(it.blockState, it);
            data.set(prefix + it.key, it.blockState);
        }
    }

    // ---------------------------------------------------------------- items

    Component text(Content c, String raw) {
        String s = Util.legacy(raw);
        s = SHIFT_TAG.matcher(s).replaceAll(r -> Shift.of(Integer.parseInt(r.group(1) != null ? r.group(1) : r.group(2))));
        s = GLYPH_TAG.matcher(s).replaceAll(r -> {
            String id = r.group(1);
            Content.Glyph g = c.glyph(id);
            while (g == null && id.lastIndexOf(':') > 0) {
                id = id.substring(0, id.lastIndexOf(':'));
                g = c.glyph(id);
            }
            return Matcher.quoteReplacement(g == null ? r.group() : tag(g));
        });
        for (Content.Glyph g : c.glyphs) {
            for (String p : g.placeholders) {
                if (p.length() > 2 && p.startsWith(":") && p.endsWith(":")) s = s.replace(p, tag(g));
            }
        }
        return MiniMessage.miniMessage().deserialize(s);
    }

    private static String tag(Content.Glyph g) {
        String inner = g.font.equals("minecraft:default") ? g.chars : "<font:" + g.font + ">" + g.chars + "</font>";
        return "<white>" + inner + "</white>";
    }

    private Component plainStyle(Content c, String raw) {
        return text(c, raw).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    ItemStack create(Content c, Content.CustomItem it, int amount) {
        ItemStack stack = new ItemStack(it.material, amount);
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return stack;
        if (it.itemName != null) meta.itemName(text(c, it.itemName));
        if (it.customName != null) meta.displayName(plainStyle(c, it.customName));
        if (!it.lore.isEmpty()) meta.lore(it.lore.stream().map(l -> plainStyle(c, l)).toList());
        if (it.itemModel != null) meta.setItemModel(NamespacedKey.fromString(it.itemModel));
        if (it.customModelData != null) {
            CustomModelDataComponent data = meta.getCustomModelDataComponent();
            data.setFloats(List.of((float) it.customModelData));
            meta.setCustomModelDataComponent(data);
        }
        it.enchants.forEach((name, level) -> {
            NamespacedKey key = NamespacedKey.fromString(name.toLowerCase(Locale.ROOT));
            Enchantment e = key == null ? null
                    : RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT).get(key);
            if (e != null) meta.addEnchant(e, level, true);
        });
        for (String flag : it.flags) {
            try {
                meta.addItemFlags(ItemFlag.valueOf(flag.toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ignored) {
                // flag names differ between versions
            }
        }
        if (it.unbreakable) meta.setUnbreakable(true);
        if (it.maxStack != null) meta.setMaxStackSize(Math.max(1, Math.min(99, it.maxStack)));
        if (it.maxDamage != null && it.maxDamage > 0 && meta instanceof Damageable damageable) {
            damageable.setMaxDamage(it.maxDamage);
            meta.setMaxStackSize(1);
        }
        if (it.equipSlot != null) {
            EquippableComponent equippable = meta.getEquippable();
            equippable.setSlot(EquipmentSlot.valueOf(it.equipSlot));
            if (it.equipAsset != null) equippable.setModel(NamespacedKey.fromString(it.equipAsset));
            meta.setEquippable(equippable);
        }
        addModifiers(meta, it);
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, it.key);
        stack.setItemMeta(meta);
        return stack;
    }

    List<Entity> spawnFurniture(Block target, Content.CustomItem it, float yaw) {
        World world = target.getWorld();
        Location center = target.getLocation().add(0.5, 0.5, 0.5);
        center.setYaw(yaw);
        ItemStack stack = create(content, it, 1);
        ItemDisplay display = world.spawn(center, ItemDisplay.class, d -> {
            d.setItemStack(stack);
            if (it.transform != null) {
                try {
                    d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.valueOf(it.transform.toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException ignored) {
                    getLogger().warning(it.key + ": unknown display_transform " + it.transform);
                }
            }
            d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(),
                    new Vector3f(it.scale, it.scale, it.scale), new AxisAngle4f()));
            d.getPersistentDataContainer().set(furnitureKey, PersistentDataType.STRING, it.key);
        });
        Interaction hitbox = world.spawn(target.getLocation().add(0.5, 0, 0.5), Interaction.class, i -> {
            i.setInteractionWidth(1f);
            i.setInteractionHeight(1f);
            i.getPersistentDataContainer().set(furnitureKey, PersistentDataType.STRING, it.key);
            i.getPersistentDataContainer().set(displayKey, PersistentDataType.STRING, display.getUniqueId().toString());
        });
        return List.of(display, hitbox);
    }

    // ---------------------------------------------------------------- pack delivery

    void send(Player player) {
        PackServer.Pack current = pack;
        if (current == null) return;
        String base = getConfig().getString("pack.public-url", "");
        if (base == null || base.isBlank()) {
            InetSocketAddress joined = player.getVirtualHost();
            String host = joined == null ? "127.0.0.1" : joined.getHostString().replaceAll("\\.$", "");
            if (host.contains(":")) host = "[" + host + "]";
            base = "http://" + host + ":" + getConfig().getInt("pack.port", 8163);
        }
        try {
            URI uri = URI.create(base.replaceAll("/+$", "") + "/" + current.hash() + ".zip");
            player.sendResourcePacks(ResourcePackRequest.resourcePackRequest()
                    .packs(ResourcePackInfo.resourcePackInfo(PACK_ID, uri, current.hash()))
                    .required(getConfig().getBoolean("pack.required"))
                    .prompt(text(content, getConfig().getString("pack.prompt", "")))
                    .replace(false)
                    .build());
        } catch (IllegalArgumentException e) {
            getLogger().warning("Bad pack URL '" + base + "', set pack.public-url in config.yml");
        }
    }

    // ---------------------------------------------------------------- commands

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("menu") || sub.equals("gui")) {
            menuCommand(sender, args);
            return true;
        }
        if (sub.equals("hud")) {
            hudCommand(sender, args);
            return true;
        }
        if (!sender.hasPermission("nexoraxen.admin")) {
            sender.sendMessage(Component.text("You don't have permission to use this.", NamedTextColor.RED));
            return true;
        }
        switch (sub) {
            case "", "items", "browse" -> {
                if (sender instanceof Player p) menus.browser(p, "all", 0);
                else info(sender);
            }
            case "reload" -> {
                sender.sendMessage("Reloading...");
                Bukkit.getAsyncScheduler().runNow(this, task -> reload(sender));
            }
            case "give" -> give(sender, args);
            case "list" -> sender.sendMessage("Items (" + content.items.size() + "): " + String.join(", ", content.items.keySet()));
            case "pack" -> {
                Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1])
                        : sender instanceof Player p ? p : null;
                if (target == null) sender.sendMessage("Usage: /nr pack <player>");
                else target.getScheduler().run(this, task -> send(target), null);
            }
            case "stat" -> statCommand(sender, args);
            case "selftest" -> {
                if (args.length > 2 && args[1].equalsIgnoreCase("title")) titleTest(args[2]);
                else selftest(sender);
            }
            default -> info(sender);
        }
        return true;
    }

    private void info(CommandSender sender) {
        PackServer.Pack current = pack;
        sender.sendMessage("NexoRaxen " + getPluginMeta().getVersion() + ": " + content.items.size() + " items, "
                + content.glyphs.size() + " glyphs, " + content.huds.size() + " HUDs, " + content.menus.size()
                + " menus, pack " + (current == null ? "not built" : current.hash()));
        sender.sendMessage("/nr (item browser) | menu <name> | hud [name] [on|off] | give <player> <item> [amount]");
        sender.sendMessage("/nr list | pack [player] | stat <player> <name> <set|add|get> [value] | reload | selftest");
    }

    private void menuCommand(CommandSender sender, String[] args) {
        boolean admin = sender.hasPermission("nexoraxen.admin");
        if (args.length < 2) {
            sender.sendMessage(admin ? "Menus: " + String.join(", ", content.menus.keySet()) : "Usage: /nr menu <name>");
            return;
        }
        Content.Menu menu = content.menus.get(args[1].toLowerCase(Locale.ROOT));
        Player target = args.length > 2 && admin ? Bukkit.getPlayerExact(args[2])
                : sender instanceof Player p ? p : null;
        if (menu == null || target == null) {
            sender.sendMessage(menu == null ? "Unknown menu: " + args[1] : "Usage: /nr menu <name> <player>");
            return;
        }
        String needed = menu.permission != null ? menu.permission : "nexoraxen.menu." + menu.id;
        if (!admin && !menu.open && !sender.hasPermission(needed)) {
            sender.sendMessage(Component.text("You don't have permission to open that menu.", NamedTextColor.RED));
            return;
        }
        target.getScheduler().run(this, task -> menus.open(target, menu.id), null);
    }

    private void hudCommand(CommandSender sender, String[] args) {
        boolean admin = sender.hasPermission("nexoraxen.admin");
        Player target = args.length > 3 && admin ? Bukkit.getPlayerExact(args[3])
                : sender instanceof Player p ? p : null;
        if (target == null) {
            sender.sendMessage("Usage: /nr hud <name> <on|off> <player>");
            return;
        }
        if (args.length < 2) {
            target.getScheduler().run(this, task -> menus.hudList(target), null);
            return;
        }
        Content.Hud hud = content.huds.values().stream()
                .filter(h -> h.id.equalsIgnoreCase(args[1])).findFirst().orElse(null);
        if (hud == null) {
            sender.sendMessage("Unknown HUD: " + args[1]);
            return;
        }
        target.getScheduler().run(this, task -> {
            if (!admin && !huds.allowed(target, hud)) {
                sender.sendMessage("You don't have permission for that HUD.");
                return;
            }
            // Otherwise players could switch off thirst and similar mechanics.
            if (!admin && !hud.triggers.isEmpty()) {
                sender.sendMessage("That HUD is part of the gameplay, only an admin can turn it off.");
                return;
            }
            boolean on = args.length > 2 ? args[2].equalsIgnoreCase("on") : !huds.enabled(target, hud);
            huds.toggle(target, hud, on);
            sender.sendMessage("HUD " + hud.id + " is now " + (on ? "on" : "off"));
        }, null);
    }

    /** Sets the values that image HUDs show, like /iaplayerstat. */
    private void statCommand(CommandSender sender, String[] args) {
        String usage = "Usage: /nr stat <player> <name> <set|add|get> [value]";
        if (args.length < 4) {
            sender.sendMessage(usage);
            return;
        }
        String action = args[3].toLowerCase(Locale.ROOT);
        double amount = 0;
        if (!action.equals("get")) {
            try {
                amount = Double.parseDouble(args.length > 4 ? args[4] : "");
            } catch (NumberFormatException e) {
                sender.sendMessage(usage);
                return;
            }
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage("That player is not online.");
            return;
        }
        double value = amount;
        target.getScheduler().run(this, task -> {
            double current = huds.stat(target, args[2]);
            double result = action.equals("set") ? value : action.equals("add") ? current + value : current;
            if (!action.equals("get")) huds.setStat(target, args[2], result);
            sender.sendMessage(args[2] + " = " + Huds.number(result));
        }, null);
    }

    /** Diagnostic: opens a plain inventory whose title still has tags, as another plugin's menu would. */
    private void titleTest(String name) {
        Player target = Bukkit.getPlayerExact(name);
        if (target == null) return;
        String glyph = content.glyphs.isEmpty() ? "" : "<glyph:" + content.glyphs.get(0).id + ">";
        target.getScheduler().run(this, task -> target.openInventory(Bukkit.createInventory(null, 9,
                Component.text("<shift:-8>:offset_4:" + glyph + " title test"))), null);
    }

    private void reload(CommandSender sender) {
        PackServer.Pack old = pack;
        try {
            load();
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Reload failed", e);
            sender.sendMessage("Reload failed, the old pack is still active. See the console.");
            return;
        }
        if (old == null || !old.hash().equals(pack.hash())) {
            for (Player p : Bukkit.getOnlinePlayers()) p.getScheduler().run(this, task -> send(p), null);
        }
        sender.sendMessage("Reloaded: " + content.items.size() + " items, " + content.glyphs.size() + " glyphs.");
    }

    private void give(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage("Usage: /nr give <player> <item> [amount]");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        Content c = content;
        Content.CustomItem it = c.find(args[2]);
        if (target == null || it == null) {
            sender.sendMessage(target == null ? "That player is not online." : "Unknown item: " + args[2]);
            return;
        }
        int amount = 1;
        if (args.length > 3 && args[3].matches("\\d{1,4}")) amount = Math.max(1, Math.min(2304, Integer.parseInt(args[3])));
        int total = amount;
        target.getScheduler().run(this, task -> {
            int max = create(c, it, 1).getMaxStackSize();
            for (int left = total; left > 0; left -= max) {
                target.getInventory().addItem(create(c, it, Math.min(left, max))).values()
                        .forEach(rest -> target.getWorld().dropItem(target.getLocation(), rest));
            }
        }, null);
        sender.sendMessage("Gave " + amount + "x " + it.key + " to " + target.getName());
    }

    /** Checks items, block states, furniture, armor and recipes on the running server version. */
    private void selftest(CommandSender sender) {
        World world = Bukkit.getWorlds().get(0);
        Location spawn = world.getSpawnLocation();
        world.getChunkAtAsync(spawn).thenAccept(chunk -> Bukkit.getRegionScheduler().run(this, spawn, task -> {
            Content c = content;
            try {
                List<String> problems = new ArrayList<>();
                int armor = 0;
                for (Content.CustomItem it : c.items.values()) {
                    ItemStack stack = create(c, it, 1);
                    if (it.block) Bukkit.createBlockData("minecraft:note_block[" + it.blockState + ",powered=false]");
                    if (it.furniture) spawnFurniture(spawn.getBlock(), it, 0f).forEach(Entity::remove);
                    if (it.equipSlot != null) {
                        ItemMeta meta = stack.getItemMeta();
                        if (meta.hasEquippable() && meta.getEquippable().getSlot().name().equals(it.equipSlot)
                                && (it.equipAsset == null
                                || it.equipAsset.equals(String.valueOf(meta.getEquippable().getModel())))) {
                            armor++;
                        } else {
                            problems.add(it.key + " lost its equippable data");
                        }
                    }
                }
                problems.addAll(recipes.check(world));
                for (Content.Hud h : c.huds.values()) {
                    huds.render(c, h, null);
                    huds.check(h, spawn.getBlock());
                }
                for (Content.Menu m : c.menus.values()) menus.check(c, m);
                if (problems.isEmpty()) {
                    String result = "Selftest passed: " + c.items.size() + " items, " + armor + " armor, "
                            + c.recipes.size() + " recipes, " + c.huds.size() + " huds, " + c.menus.size() + " menus";
                    getLogger().info(result);
                    if (sender instanceof Player) sender.sendMessage(result);
                } else {
                    getLogger().warning("Selftest failed: " + String.join("; ", problems));
                    if (sender instanceof Player) sender.sendMessage("Selftest failed, see the console.");
                }
            } catch (Exception e) {
                getLogger().log(Level.SEVERE, "Selftest failed", e);
            }
        }));
    }

    private void addModifiers(ItemMeta meta, Content.CustomItem it) {
        int n = 0;
        for (Content.Modifier m : it.modifiers) {
            String name = m.attribute().replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT)
                    .replace("minecraft:", "").replaceFirst("^(generic|player)[_.]", "");
            NamespacedKey key = NamespacedKey.fromString("minecraft:" + name);
            Attribute attribute = key == null ? null : Registry.ATTRIBUTE.get(key);
            if (attribute == null) {
                getLogger().warning(it.key + ": unknown attribute " + m.attribute());
                continue;
            }
            AttributeModifier.Operation operation = switch (m.operation().toUpperCase(Locale.ROOT)) {
                case "1", "ADD_SCALAR" -> AttributeModifier.Operation.ADD_SCALAR;
                case "2", "MULTIPLY_SCALAR_1" -> AttributeModifier.Operation.MULTIPLY_SCALAR_1;
                default -> AttributeModifier.Operation.ADD_NUMBER;
            };
            String where = m.slot() != null ? m.slot() : it.equipSlot != null ? it.equipSlot : "any";
            where = where.toLowerCase(Locale.ROOT).replace("_", "");
            if (where.equals("hand")) where = "mainhand";
            EquipmentSlotGroup group = EquipmentSlotGroup.getByName(where);
            meta.addAttributeModifier(attribute, new AttributeModifier(
                    new NamespacedKey(this, Util.safe(it.key) + "_" + n++), m.amount(), operation,
                    group == null ? EquipmentSlotGroup.ANY : group));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return match(List.of("items", "menu", "hud", "info", "reload", "give", "list", "pack", "stat", "selftest"), args[0]);
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("menu") || args[0].equalsIgnoreCase("gui"))) {
            return match(content.menus.keySet(), args[1]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("hud")) return match(content.huds.keySet(), args[1]);
        if (args.length == 3 && args[0].equalsIgnoreCase("give")) return match(content.items.keySet(), args[2]);
        return args.length == 2 && !args[0].equalsIgnoreCase("reload") ? null : List.of();
    }

    private static List<String> match(java.util.Collection<String> options, String typed) {
        String t = typed.toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).contains(t)).toList();
    }
}
