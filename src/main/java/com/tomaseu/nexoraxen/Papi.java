package com.tomaseu.nexoraxen;

import me.clip.placeholderapi.PlaceholderAPI;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * Placeholders for menu, tab and scoreboard plugins. The Nexo, Oraxen and ItemsAdder names are
 * also answered when that plugin is not installed, so existing menus keep working.
 * This class is only loaded when PlaceholderAPI is present.
 */
final class Papi extends PlaceholderExpansion {
    private final NexoRaxenPlugin plugin;
    private final String identifier;

    private Papi(NexoRaxenPlugin plugin, String identifier) {
        this.plugin = plugin;
        this.identifier = identifier;
    }

    static void register(NexoRaxenPlugin plugin) {
        new Papi(plugin, "nexoraxen").register();
        String[][] aliases = {{"nexo", "Nexo"}, {"oraxen", "Oraxen"}, {"img", "ItemsAdder"}, {"iaplayerstat", "ItemsAdder"}};
        for (String[] alias : aliases) {
            if (Bukkit.getPluginManager().getPlugin(alias[1]) == null) new Papi(plugin, alias[0]).register();
        }
    }

    static String apply(Player player, String text) {
        return PlaceholderAPI.setPlaceholders(player, text);
    }

    @Override
    public String getIdentifier() {
        return identifier;
    }

    @Override
    public String getAuthor() {
        return "TomasEU";
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (identifier.equals("iaplayerstat")) return stat(player, params);
        if (identifier.equals("nexoraxen") && params.startsWith("stat_")) return stat(player, params.substring(5));
        if (params.matches("(shift|offset)_-?\\d{1,4}")) {
            return Shift.of(Integer.parseInt(params.substring(params.indexOf('_') + 1)));
        }
        Content.Glyph g = plugin.content.glyph(params);
        if (g == null) return null;
        String out = g.font.equals("minecraft:default") ? g.chars : "<font:" + g.font + ">" + g.chars + "</font>";
        return identifier.equals("img") ? "\u00a7f" + out + "\u00a7r" : out;
    }

    private String stat(OfflinePlayer player, String name) {
        Player online = player == null ? null : player.getPlayer();
        return online == null ? "" : Huds.number(plugin.huds.stat(online, name));
    }
}
