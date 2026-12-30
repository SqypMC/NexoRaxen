package com.tomaseu.nexoraxen;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;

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

/** Shows HUDs on the action bar or a boss bar and remembers each player's choices. */
final class Huds implements Listener {
    private static final Pattern STAT = Pattern.compile("%(?:nexoraxen_stat|iaplayerstat)_([^%\\s]+)%");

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

    /** Runs on the player's own scheduler, so it works on Folia. */
    void start(Player player) {
        State state = new State();
        states.put(player.getUniqueId(), state);
        player.getScheduler().runAtFixedRate(plugin, task -> {
            if (states.get(player.getUniqueId()) != state) task.cancel();
            else tick(player, state);
        }, null, 10, 2);
    }

    private void tick(Player player, State state) {
        Content c = plugin.content;
        state.tick += 2;
        int interval = 40;
        for (Content.Hud h : c.huds.values()) interval = Math.min(interval, h.ticks);
        if (state.tick % Math.max(2, interval - interval % 2) != 0) return;

        List<Component> actionBar = new ArrayList<>();
        List<Component> images = new ArrayList<>();
        Map<String, Component> texts = new LinkedHashMap<>();
        Map<String, BossBar.Color> colors = new HashMap<>();
        for (Content.Hud h : c.huds.values()) {
            if (!visible(player, h)) continue;
            Component out = render(c, h, player);
            if (!h.bossbar) {
                actionBar.add(out);
            } else if (!h.type.equals("TEXT")) {
                images.add(out);
            } else {
                texts.put(h.id, out);
                colors.put(h.id, h.hideBar ? BossBar.Color.WHITE : color(h.color));
            }
        }

        if (!actionBar.isEmpty()) {
            player.sendActionBar(Component.join(JoinConfiguration.separator(Component.text("  ")), actionBar));
            state.actionBar = true;
        } else if (state.actionBar) {
            player.sendActionBar(Component.empty());
            state.actionBar = false;
        }

        // All image HUDs share one bar, so their height on screen does not depend on each other.
        Map<String, Component> bars = new LinkedHashMap<>();
        if (!images.isEmpty()) {
            bars.put("_images", Component.join(JoinConfiguration.noSeparators(), images));
            colors.put("_images", BossBar.Color.WHITE);
        }
        bars.putAll(texts);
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
        double value = player == null ? h.start : saved(player, h.stat, h.start);
        value = Math.max(h.min, Math.min(h.max, value));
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
