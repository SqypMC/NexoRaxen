package com.tomaseu.nexoraxen;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Shows HUDs, remembers each player's choices and values, and runs ItemsAdder's HUD triggers. */
final class Huds implements Listener {
    private static final Pattern STAT = Pattern.compile("%(?:nexoraxen_stat|iaplayerstat)_([^%\\s]+)%");
    private static final Map<String, Integer> SPACING = Shift.advances();

    private static final class State {
        int tick;
        boolean actionBar;
        final Map<String, BossBar> bars = new HashMap<>();
    }

    private final NexoRaxenPlugin plugin;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();

    Huds(NexoRaxenPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        start(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        states.remove(e.getPlayer().getUniqueId());
    }

    /** Runs every 2 ticks on the player's own scheduler, so it works on Folia. */
    void start(Player player) {
        State state = new State();
        states.put(player.getUniqueId(), state);
        player.getScheduler().runAtFixedRate(plugin, task -> {
            if (states.get(player.getUniqueId()) != state) {
                task.cancel();
            } else {
                triggers(player);
                show(player, state);
            }
        }, null, 10, 2);
    }

    // ---------------------------------------------------------------- display

    private void show(Player player, State state) {
        Content c = plugin.content;
        state.tick += 2;
        int interval = 40;
        for (Content.Hud h : c.huds.values()) interval = Math.min(interval, h.ticks);
        if (state.tick % Math.max(2, interval - interval % 2) != 0) return;

        List<Component> texts = new ArrayList<>();
        List<Component> images = new ArrayList<>();
        Map<String, Component> bars = new LinkedHashMap<>();
        Map<String, BossBar.Color> colors = new HashMap<>();
        for (Content.Hud h : c.huds.values()) {
            if (!visible(player, h)) continue;
            Component out = render(c, h, player);
            if (!h.type.equals("TEXT")) {
                images.add(out);
            } else if (!h.bossbar) {
                texts.add(out);
            } else {
                bars.put(h.id, out);
                colors.put(h.id, color(h.color));
            }
        }

        Component line = line(c, texts, images);
        if (line != null) {
            player.sendActionBar(line);
            state.actionBar = true;
        } else if (state.actionBar) {
            player.sendActionBar(Component.empty());
            state.actionBar = false;
        }

        state.bars.entrySet().removeIf(e -> {
            if (bars.containsKey(e.getKey())) return false;
            player.hideBossBar(e.getValue());
            return true;
        });
        bars.forEach((key, name) -> {
            BossBar bar = state.bars.get(key);
            if (bar == null) {
                bar = BossBar.bossBar(name, 0f, colors.get(key), BossBar.Overlay.PROGRESS);
                state.bars.put(key, bar);
                player.showBossBar(bar);
            } else {
                bar.name(name);
                bar.color(colors.get(key));
            }
        });
    }

    /** One action bar line holding the text HUDs and the image HUDs. */
    private static Component line(Content c, List<Component> texts, List<Component> images) {
        Component text = texts.isEmpty() ? null
                : Component.join(JoinConfiguration.separator(Component.text("  ")), texts);
        if (images.isEmpty()) return text;
        List<Component> parts = new ArrayList<>(images);
        if (text != null) {
            // Images are measured from the screen centre, so the text beside them must not widen the line.
            int width = width(c, text, Key.key("minecraft:default"), false);
            parts.add(Component.text(Shift.of(-(width / 2))));
            parts.add(text);
            parts.add(Component.text(Shift.of(-(width - width / 2))));
        }
        return Component.join(JoinConfiguration.noSeparators(), parts);
    }

    private static int width(Content c, Component part, Key font, boolean bold) {
        Key used = part.style().font() == null ? font : part.style().font();
        TextDecoration.State decoration = part.style().decoration(TextDecoration.BOLD);
        boolean heavy = decoration == TextDecoration.State.NOT_SET ? bold : decoration == TextDecoration.State.TRUE;
        int total = 0;
        if (part instanceof TextComponent text) {
            for (int point : text.content().codePoints().toArray()) {
                total += advance(c, point, used.asString()) + (heavy ? 1 : 0);
            }
        }
        for (Component child : part.children()) total += width(c, child, used, heavy);
        return total;
    }

    /** Character widths of Minecraft's default font; glyphs and spacing characters are known exactly. */
    private static int advance(Content c, int point, String font) {
        Integer spacing = SPACING.get(Character.toString(point));
        if (spacing != null) return spacing;
        if (point >= 128) {
            for (Content.Glyph g : c.glyphs) {
                if (g.font.equals(font) && g.chars.indexOf(point) >= 0) return g.advance;
            }
            return 6;
        }
        if ("!',.:;i|".indexOf(point) >= 0) return 2;
        if ("`l".indexOf(point) >= 0) return 3;
        if (" \"()*I[]t{}".indexOf(point) >= 0) return 4;
        if ("<>fk".indexOf(point) >= 0) return 5;
        if ("@~".indexOf(point) >= 0) return 7;
        return 6;
    }

    private static BossBar.Color color(String name) {
        try {
            return BossBar.Color.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return BossBar.Color.PURPLE;
        }
    }

    // ---------------------------------------------------------------- choices and stats

    private NamespacedKey key(String prefix, String id) {
        return new NamespacedKey(plugin, prefix + "_" + Util.safe(id));
    }

    boolean allowed(Player player, Content.Hud h) {
        return h.permission == null || player.hasPermission(h.permission);
    }

    boolean enabled(Player player, Content.Hud h) {
        Byte choice = player.getPersistentDataContainer().get(key("hud", h.id), PersistentDataType.BYTE);
        return choice == null ? h.enabledByDefault : choice == 1;
    }

    void toggle(Player player, Content.Hud h, boolean on) {
        player.getPersistentDataContainer().set(key("hud", h.id), PersistentDataType.BYTE, (byte) (on ? 1 : 0));
    }

    private boolean visible(Player player, Content.Hud h) {
        if (!enabled(player, h) || !allowed(player, h)) return false;
        if (player.getGameMode() == GameMode.SPECTATOR && !h.spectator) return false;
        if (player.getGameMode() == GameMode.CREATIVE && !h.creative) return false;
        if (!h.inWater && player.isUnderWater()) return false;
        if (!h.riding && player.isInsideVehicle()) return false;
        return worldAllowed(h.worlds, player.getWorld().getName());
    }

    /** ItemsAdder world lists: "name", "prefix*" and "!excluded". */
    private static boolean worldAllowed(List<String> rules, String world) {
        boolean listed = false, matched = false;
        for (String rule : rules) {
            boolean exclude = rule.startsWith("!");
            String name = exclude ? rule.substring(1) : rule;
            boolean hit = name.endsWith("*") ? world.startsWith(name.substring(0, name.length() - 1)) : world.equals(name);
            if (exclude && hit) return false;
            if (!exclude) {
                listed = true;
                matched |= hit;
            }
        }
        return !listed || matched;
    }

    private double saved(Player player, String name, double fallback) {
        Double value = player.getPersistentDataContainer().get(key("stat", name), PersistentDataType.DOUBLE);
        return value == null ? fallback : value;
    }

    /** A stat nobody has set yet starts at the value of the HUD that shows it. */
    double stat(Player player, String name) {
        for (Content.Hud h : plugin.content.huds.values()) {
            if (name.equalsIgnoreCase(h.stat)) return saved(player, name, h.start);
        }
        return saved(player, name, 0);
    }

    void setStat(Player player, String name, double value) {
        player.getPersistentDataContainer().set(key("stat", name), PersistentDataType.DOUBLE, value);
    }

    static String number(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    // ---------------------------------------------------------------- triggers

    private NamespacedKey diedKey() {
        return new NamespacedKey(plugin, "died");
    }

    private double value(Player player, Content.Hud h) {
        return Math.max(h.min, Math.min(h.max, saved(player, h.stat, h.start)));
    }

    /** Triggers ignore whether the HUD is hidden by water or a mount, which only affects drawing. */
    private boolean applies(Player player, Content.Hud h) {
        GameMode mode = player.getGameMode();
        return !player.isDead() && (mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE)
                && enabled(player, h) && allowed(player, h) && worldAllowed(h.worlds, player.getWorld().getName());
    }

    private void change(Player player, Content.Hud h, Content.Trigger t) {
        double delta = t.group().equals("decrement") ? -t.amount() : t.amount();
        double next = Math.max(h.min, Math.min(h.max, value(player, h) + delta));
        setStat(player, h.stat, Math.round(next * 10000) / 10000.0);
    }

    /** Counts the ticks a rule has been active, saved on the player so relogging does not reset it. */
    private boolean due(Player player, Content.Hud h, int rule, int every) {
        NamespacedKey key = key("timer", h.id + "_" + rule);
        PersistentDataContainer data = player.getPersistentDataContainer();
        int passed = data.getOrDefault(key, PersistentDataType.INTEGER, 0) + 2;
        data.set(key, PersistentDataType.INTEGER, passed >= every ? 0 : passed);
        return passed >= every;
    }

    private static boolean conditions(Player player, Content.Trigger t) {
        int light = player.getEyeLocation().getBlock().getLightFromSky();
        return light >= t.minSky() && light <= t.maxSky()
                && (t.biome() == null || player.getLocation().getBlock().getBiome().getKey().getKey().equals(t.biome()));
    }

    static PotionEffectType effect(String name) {
        return RegistryAccess.registryAccess().getRegistry(RegistryKey.MOB_EFFECT).get(NamespacedKey.minecraft(name));
    }

    private static void punish(Player player, Content.Trigger t) {
        if (t.event().equals("damage")) {
            player.damage(t.amount());
            return;
        }
        PotionEffectType type = effect(t.effect());
        if (type != null) player.addPotionEffect(new PotionEffect(type, t.duration(), t.amplifier()));
    }

    private void triggers(Player player) {
        if (player.isDead()) return;
        // A death flag instead of the respawn event, which Folia does not fire.
        boolean respawned = player.getPersistentDataContainer().has(diedKey());
        if (respawned) player.getPersistentDataContainer().remove(diedKey());
        for (Content.Hud h : plugin.content.huds.values()) {
            if (h.triggers.isEmpty() || !applies(player, h)) continue;
            for (int i = 0; i < h.triggers.size(); i++) {
                Content.Trigger t = h.triggers.get(i);
                if (t.group().equals("on_min_value")) {
                    if (value(player, h) <= h.min && due(player, h, i, t.every())) punish(player, t);
                } else if (t.event().equals("respawn")) {
                    if (respawned) change(player, h, t);
                } else if (t.event().equals("time") && conditions(player, t) && due(player, h, i, t.every())) {
                    change(player, h, t);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent e) {
        if (!(e.getEntity() instanceof Player player)) return;
        int delta = e.getFoodLevel() - player.getFoodLevel();
        if (delta == 0) return;
        String group = delta < 0 ? "decrement" : "increment";
        for (Content.Hud h : plugin.content.huds.values()) {
            if (h.triggers.isEmpty() || !applies(player, h)) continue;
            for (Content.Trigger t : h.triggers) {
                if (t.event().equals("food") && t.group().equals(group)) change(player, h, t);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent e) {
        e.getEntity().getPersistentDataContainer().set(diedKey(), PersistentDataType.BYTE, (byte) 1);
    }

    /** For the self-test: the world and registry calls the triggers make work on this server. */
    void check(Content.Hud h, Block block) {
        for (Content.Trigger t : h.triggers) {
            if (t.biome() != null) block.getBiome().getKey();
            if (t.effect() != null && effect(t.effect()) == null) throw new IllegalStateException("effect " + t.effect());
        }
        block.getLightFromSky();
    }

    // ---------------------------------------------------------------- rendering

    String placeholders(Player p, String text) {
        if (p == null || text.indexOf('%') < 0) return text;
        Location at = p.getLocation();
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        text = text.replace("%player%", p.getName())
                .replace("%health%", String.valueOf((int) Math.ceil(p.getHealth())))
                .replace("%max_health%", String.valueOf(max == null ? 20 : (int) Math.ceil(max.getValue())))
                .replace("%food%", String.valueOf(p.getFoodLevel()))
                .replace("%level%", String.valueOf(p.getLevel()))
                .replace("%ping%", String.valueOf(p.getPing()))
                .replace("%world%", p.getWorld().getName())
                .replace("%x%", String.valueOf(at.getBlockX()))
                .replace("%y%", String.valueOf(at.getBlockY()))
                .replace("%z%", String.valueOf(at.getBlockZ()))
                .replace("%online%", String.valueOf(Bukkit.getOnlinePlayers().size()));
        text = STAT.matcher(text).replaceAll(r -> Matcher.quoteReplacement(number(stat(p, r.group(1)))));
        return plugin.papi ? Papi.apply(p, text) : text;
    }

    Component render(Content c, Content.Hud h, Player player) {
        if (h.type.equals("TEXT")) return plugin.text(c, placeholders(player, h.text));
        double value = player == null ? h.start : value(player, h);
        List<Content.Glyph> icons = new ArrayList<>();
        if (h.type.equals("FRAMES")) {
            int index = (int) Math.max(0, Math.min(h.frames.size() - 1, Math.floor(value - h.min)));
            Content.Glyph frame = c.glyph(h.frames.get(index));
            if (frame != null) icons.add(frame);
        } else {
            int count = (int) Math.max(1, Math.min(40, Math.round(h.max - h.min)));
            for (int i = 0; i < count; i++) {
                double left = value - h.min - i;
                String id = left >= 1 ? h.positive : left >= 0.5 && h.half != null ? h.half : h.negative;
                Content.Glyph icon = id == null ? null : c.glyph(id);
                if (icon != null) icons.add(icon);
            }
            if (h.leftward) Collections.reverse(icons);
        }
        return place(icons, h.x);
    }

    /** The result is zero pixels wide, so the image starts exactly x pixels right of the screen centre. */
    private static Component place(List<Content.Glyph> icons, int x) {
        List<Component> parts = new ArrayList<>();
        parts.add(Component.text(Shift.of(x)));
        int width = 0;
        for (int i = 0; i < icons.size(); i++) {
            Content.Glyph g = icons.get(i);
            if (i > 0) {
                parts.add(Component.text(Shift.of(-1)));
                width--;
            }
            parts.add(Component.text(g.chars).color(NamedTextColor.WHITE).font(Key.key(g.font)));
            width += g.advance;
        }
        parts.add(Component.text(Shift.of(-(x + width))));
        return Component.join(JoinConfiguration.noSeparators(), parts);
    }
}
