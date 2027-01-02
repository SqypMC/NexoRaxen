package com.tomaseu.nexoraxen;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.BlockState;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** The item browser, custom menus from guis/, and GUI tags in other plugins' inventory titles. */
final class Menus implements Listener {
    private static final Pattern TAGS = Pattern.compile(
            "<(?:shift|s):(-?\\d{1,4})>|:offset_(-?\\d{1,4}):|<(?:glyph|g):([^>]+)>|:([a-z0-9_]{2,}):");

    private static final class View implements InventoryHolder {
        private final Map<Integer, Consumer<InventoryClickEvent>> actions = new HashMap<>();
        private Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final NexoRaxenPlugin plugin;

    Menus(NexoRaxenPlugin plugin) {
        this.plugin = plugin;
    }

    private static View view(int size, Component title) {
        View view = new View();
        view.inventory = Bukkit.createInventory(view, size, title);
        return view;
    }

    private static void button(View view, int slot, ItemStack icon, Consumer<InventoryClickEvent> action) {
        view.inventory.setItem(slot, icon);
        view.actions.put(slot, action);
    }

    private static Component grey(String text) {
        return Component.text(text, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false);
    }

    private static ItemStack icon(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.itemName(Component.text(name, NamedTextColor.YELLOW));
        meta.lore(Arrays.stream(lore).map(Menus::grey).toList());
        stack.setItemMeta(meta);
        return stack;
    }

    /** Inventories are opened and closed one tick after the click that asked for it. */
    private void later(Player p, Runnable action) {
        p.getScheduler().run(plugin, task -> action.run(), null);
    }

    private void command(Player p, String sub) {
        later(p, () -> {
            p.closeInventory();
            p.performCommand("nexoraxen " + sub);
        });
    }

    // ---------------------------------------------------------------- item browser

    void browser(Player p, String filter, int page) {
        Content c = plugin.content;
        List<Content.CustomItem> items = c.items.values().stream()
                .filter(i -> filter.equals("all") || i.format.equals(filter)).toList();
        int pages = Math.max(1, (items.size() + 44) / 45);
        int shown = Math.max(0, Math.min(page, pages - 1));
        View view = view(54, Component.text("NexoRaxen items " + (shown + 1) + "/" + pages));
        for (int slot = 0; slot < 45 && shown * 45 + slot < items.size(); slot++) {
            Content.CustomItem it = items.get(shown * 45 + slot);
            ItemStack stack = plugin.create(c, it, 1);
            ItemMeta meta = stack.getItemMeta();
            List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
            lore.add(grey(it.key + " (" + it.format + ")"));
            lore.add(grey("Click: 1, shift-click: a stack"));
            meta.lore(lore);
            stack.setItemMeta(meta);
            button(view, slot, stack, e -> give(p, it.key, e.isShiftClick()));
        }
        String next = switch (filter) {
            case "all" -> "nexo";
            case "nexo" -> "oraxen";
            case "oraxen" -> "itemsadder";
            default -> "all";
        };
        button(view, 45, icon(Material.ARROW, "Previous page"), e -> later(p, () -> browser(p, filter, shown - 1)));
        button(view, 46, icon(Material.HOPPER, "Showing: " + filter, "Click to show: " + next),
                e -> later(p, () -> browser(p, next, 0)));
        button(view, 47, icon(Material.CHEST, "Menus", c.menus.size() + " loaded"), e -> later(p, () -> menuList(p)));
        button(view, 48, icon(Material.CLOCK, "HUDs", c.huds.size() + " loaded"), e -> later(p, () -> hudList(p)));
        button(view, 49, icon(Material.BOOK, "Info", c.items.size() + " items", c.glyphs.size() + " glyphs",
                c.recipes.size() + " recipes"), e -> command(p, "info"));
        button(view, 50, icon(Material.REDSTONE, "Reload", "/nr reload"), e -> command(p, "reload"));
        button(view, 51, icon(Material.PAINTING, "Resend the pack", "/nr pack"), e -> command(p, "pack"));
        button(view, 52, icon(Material.SPYGLASS, "Self-test", "/nr selftest"), e -> command(p, "selftest"));
        button(view, 53, icon(Material.ARROW, "Next page"), e -> later(p, () -> browser(p, filter, shown + 1)));
        p.openInventory(view.inventory);
    }

    private void give(Player p, String key, boolean wholeStack) {
        Content c = plugin.content;
        Content.CustomItem it = c.items.get(key);
        if (it == null) return;
        ItemStack stack = plugin.create(c, it, 1);
        if (wholeStack) stack.setAmount(stack.getMaxStackSize());
        p.getInventory().addItem(stack);
    }

    private void menuList(Player p) {
        View view = view(54, Component.text("NexoRaxen menus"));
        int slot = 0;
        for (Content.Menu m : plugin.content.menus.values()) {
            if (slot >= 45) break;
            button(view, slot++, icon(Material.CHEST, m.id, "/nr menu " + m.id), e -> later(p, () -> open(p, m.id)));
        }
        button(view, 49, icon(Material.ARROW, "Back to items"), e -> later(p, () -> browser(p, "all", 0)));
        p.openInventory(view.inventory);
    }

    void hudList(Player p) {
        View view = view(54, Component.text("NexoRaxen HUDs"));
        int slot = 0;
        for (Content.Hud h : plugin.content.huds.values()) {
            if (slot >= 45) break;
            if (!plugin.huds.allowed(p, h)) continue;
            boolean on = plugin.huds.enabled(p, h);
            boolean locked = !h.triggers.isEmpty() && !p.hasPermission("nexoraxen.admin");
            button(view, slot++, icon(on ? Material.LIME_DYE : Material.GRAY_DYE, h.id,
                    locked ? "Part of the gameplay" : on ? "On, click to turn off" : "Off, click to turn on"), e -> {
                if (locked) return;
                plugin.huds.toggle(p, h, !on);
                later(p, () -> hudList(p));
            });
        }
        if (p.hasPermission("nexoraxen.admin")) {
            button(view, 49, icon(Material.ARROW, "Back to items"), e -> later(p, () -> browser(p, "all", 0)));
        }
        p.openInventory(view.inventory);
    }

    // ---------------------------------------------------------------- custom menus

    boolean open(Player p, String id) {
        Content c = plugin.content;
        Content.Menu menu = c.menus.get(id.toLowerCase(Locale.ROOT));
        if (menu == null) return false;
        View view = view(menu.rows * 9, plugin.text(c, plugin.huds.placeholders(p, menu.title)));
        menu.buttons.forEach((slot, b) -> button(view, slot, buttonIcon(c, b, p), e -> press(p, b)));
        p.openInventory(view.inventory);
        return true;
    }

    /** Builds a menu without showing it, for the self-test. */
    void check(Content c, Content.Menu menu) {
        View view = view(menu.rows * 9, plugin.text(c, menu.title));
        menu.buttons.forEach((slot, b) -> view.inventory.setItem(slot, buttonIcon(c, b, null)));
    }

    private ItemStack buttonIcon(Content c, Content.Button b, Player p) {
        Content.CustomItem it = b.item() == null ? null : c.find(b.item());
        ItemStack stack;
        if (it != null) {
            stack = plugin.create(c, it, 1);
        } else {
            Material material = b.item() == null ? Material.PAPER : Material.matchMaterial(b.item());
            stack = new ItemStack(material != null && material.isItem() ? material : Material.BARRIER);
        }
        stack.setAmount(Math.max(1, Math.min(stack.getMaxStackSize(), b.amount())));
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return stack;
        if (b.name() != null) meta.displayName(line(c, p, b.name()));
        if (!b.lore().isEmpty()) meta.lore(b.lore().stream().map(l -> line(c, p, l)).toList());
        stack.setItemMeta(meta);
        return stack;
    }

    private Component line(Content c, Player p, String raw) {
        return plugin.text(c, plugin.huds.placeholders(p, raw))
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private void press(Player p, Content.Button b) {
        if (b.close()) later(p, () -> p.closeInventory());
        for (String raw : b.commands()) {
            String line = plugin.huds.placeholders(p, raw).trim();
            int colon = line.indexOf(':');
            String kind = colon > 0 ? line.substring(0, colon).toLowerCase(Locale.ROOT) : "";
            String rest = colon > 0 ? line.substring(colon + 1).trim() : line;
            switch (kind) {
                case "console" -> Bukkit.getGlobalRegionScheduler().execute(plugin,
                        () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), rest));
                case "player" -> later(p, () -> p.performCommand(rest));
                case "message" -> p.sendMessage(plugin.text(plugin.content, rest));
                case "open" -> later(p, () -> open(p, rest));
                default -> later(p, () -> p.performCommand(line));
            }
        }
    }

    // ---------------------------------------------------------------- events

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof View view)) return;
        e.setCancelled(true);
        Consumer<InventoryClickEvent> action = view.actions.get(e.getRawSlot());
        if (action != null && (e.isLeftClick() || e.isRightClick())) action.accept(e);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof View) e.setCancelled(true);
    }

    /** Lets menu plugins use shift and glyph tags in titles. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent e) {
        InventoryHolder holder = e.getInventory().getHolder(false);
        // Blocks and entities can be renamed by players in an anvil, so their titles are left alone.
        if (holder instanceof View || holder instanceof BlockState || holder instanceof Entity
                || holder instanceof DoubleChest) return;
        Component title = e.titleOverride() != null ? e.titleOverride() : e.getView().title();
        Component changed = format(plugin.content, title);
        if (!changed.equals(title)) e.titleOverride(changed);
    }

    private Component format(Content c, Component input) {
        return input.replaceText(config -> config.match(TAGS).replacement((match, text) -> {
            if (match.group(1) != null) return Component.text(Shift.of(Integer.parseInt(match.group(1))));
            if (match.group(2) != null) return Component.text(Shift.of(Integer.parseInt(match.group(2))));
            Content.Glyph g = null;
            if (match.group(3) != null) {
                g = c.glyph(match.group(3));
            } else {
                for (Content.Glyph candidate : c.glyphs) {
                    if (candidate.placeholders.contains(match.group())) g = candidate;
                }
            }
            if (g == null) return text;
            return Component.text(g.chars).color(NamedTextColor.WHITE).font(Key.key(g.font));
        }));
    }

    /** Makes /NexoRaxen and /NR work, not only the lower case spelling. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerCommand(PlayerCommandPreprocessEvent e) {
        String fixed = lowerLabel(e.getMessage().substring(1));
        if (fixed != null) e.setMessage("/" + fixed);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onConsoleCommand(ServerCommandEvent e) {
        String fixed = lowerLabel(e.getCommand());
        if (fixed != null) e.setCommand(fixed);
    }

    private static String lowerLabel(String line) {
        int space = line.indexOf(' ');
        String label = space < 0 ? line : line.substring(0, space);
        String lower = label.toLowerCase(Locale.ROOT);
        boolean ours = lower.equals("nr") || lower.equals("nexoraxen") || lower.startsWith("nexoraxen:");
        if (!ours || label.equals(lower)) return null;
        return lower + (space < 0 ? "" : line.substring(space));
    }
}
