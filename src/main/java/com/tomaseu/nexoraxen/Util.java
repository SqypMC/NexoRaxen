package com.tomaseu.nexoraxen;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class Util {
    /** Path separator that never appears in config keys, so ids such as "my.sound" survive. */
    static final char SEP = '\u001f';
    private static final Pattern BUKKIT_HEX = Pattern.compile("[&\u00a7]x((?:[&\u00a7][0-9a-fA-F]){6})");
    private static final Pattern HEX = Pattern.compile("[&\u00a7]#([0-9a-fA-F]{6})");
    private static final Pattern CODE = Pattern.compile("[&\u00a7]([0-9a-fk-orA-FK-OR])");
    private static final String[] COLORS = {"black", "dark_blue", "dark_green", "dark_aqua", "dark_red",
            "dark_purple", "gold", "gray", "dark_gray", "blue", "green", "aqua", "red", "light_purple", "yellow", "white"};

    private Util() {}

    static YamlConfiguration yaml(File file) throws IOException, InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().pathSeparator(SEP);
        yaml.load(file);
        return yaml;
    }

    /** Turns legacy colour codes into MiniMessage tags so both styles work in one string. */
    static String legacy(String text) {
        text = BUKKIT_HEX.matcher(text).replaceAll(r -> "<reset><#" + r.group(1).replaceAll("[&\u00a7]", "") + ">");
        text = HEX.matcher(text).replaceAll("<reset><#$1>");
        return CODE.matcher(text).replaceAll(r -> {
            char c = Character.toLowerCase(r.group(1).charAt(0));
            int color = "0123456789abcdef".indexOf(c);
            if (color >= 0) return "<reset><" + COLORS[color] + ">";
            return switch (c) {
                case 'k' -> "<obfuscated>";
                case 'l' -> "<bold>";
                case 'm' -> "<strikethrough>";
                case 'n' -> "<underlined>";
                case 'o' -> "<italic>";
                default -> "<reset>";
            };
        });
    }

    static Object get(ConfigurationSection section, String... keys) {
        if (section == null) return null;
        for (String wanted : keys) {
            for (String key : section.getKeys(false)) {
                if (key.equalsIgnoreCase(wanted)) return section.get(key);
            }
        }
        return null;
    }

    /** Like get, but also ignores '_' and '-': "oraxen-item", "cookingTime" and "cooking_time" all match. */
    static Object loose(ConfigurationSection section, String... keys) {
        if (section == null) return null;
        for (String wanted : keys) {
            for (String key : section.getKeys(false)) {
                if (key.replace("_", "").replace("-", "").equalsIgnoreCase(wanted)) return section.get(key);
            }
        }
        return null;
    }

    static ConfigurationSection sec(ConfigurationSection section, String... keys) {
        return get(section, keys) instanceof ConfigurationSection child ? child : null;
    }

    static String str(ConfigurationSection section, String... keys) {
        Object o = get(section, keys);
        return o == null || o instanceof ConfigurationSection || o instanceof List ? null : String.valueOf(o);
    }

    static Integer num(ConfigurationSection section, String... keys) {
        Object o = get(section, keys);
        if (o instanceof Number n) return n.intValue();
        if (o instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    static List<String> list(Object o) {
        List<String> out = new ArrayList<>();
        if (o instanceof List<?> l) l.forEach(x -> out.add(String.valueOf(x)));
        else if (o != null && !(o instanceof ConfigurationSection)) out.add(String.valueOf(o));
        return out;
    }

    static String norm(String s) {
        return s.toLowerCase(Locale.ROOT).replace('\\', '/').replace(' ', '_');
    }

    /** "folder/name.png" becomes "namespace:folder/name". */
    static String ref(String s, String namespace) {
        if (s == null || s.isBlank()) return null;
        s = norm(s.trim());
        if (s.endsWith(".png") || s.endsWith(".ogg")) s = s.substring(0, s.length() - 4);
        else if (s.endsWith(".json")) s = s.substring(0, s.length() - 5);
        return s.indexOf(':') >= 0 ? s : namespace + ":" + s;
    }

    static String safe(String s) {
        return norm(s).replace(':', '/').replaceAll("[^a-z0-9_./-]", "_");
    }
}
