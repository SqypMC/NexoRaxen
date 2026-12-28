package com.tomaseu.nexoraxen;

import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.ExplosionResult;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.NotePlayEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Listeners implements Listener {
    private static final Pattern STATE = Pattern.compile("instrument=[a-z_]+,note=\\d+");
    private final NexoRaxenPlugin plugin;
    /** Players whose BlockPlaceEvent we are firing ourselves. */
    private final Set<UUID> placing = ConcurrentHashMap.newKeySet();

    Listeners(NexoRaxenPlugin plugin) {
        this.plugin = plugin;
    }

    private Content.CustomItem blockAt(Block block) {
        if (block.getType() != Material.NOTE_BLOCK) return null;
        Matcher m = STATE.matcher(block.getBlockData().getAsString());
        return m.find() ? plugin.content.blocks.get(m.group()) : null;
    }

    private Content.CustomItem of(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) return null;
        String key = stack.getItemMeta().getPersistentDataContainer().get(plugin.itemKey, PersistentDataType.STRING);
        return key == null ? null : plugin.content.items.get(key);
    }

    private void drop(Block block, Content.CustomItem it) {
        block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.25, 0.5), plugin.create(plugin.content, it, 1));
    }

    private static boolean usable(Block b) {
        Material m = b.getType();
        return Tag.DOORS.isTagged(m) || Tag.TRAPDOORS.isTagged(m) || Tag.FENCE_GATES.isTagged(m) || Tag.BUTTONS.isTagged(m)
                || Tag.BEDS.isTagged(m) || Tag.ANVIL.isTagged(m) || m == Material.LEVER || m == Material.CRAFTING_TABLE
                || m == Material.ENCHANTING_TABLE || m == Material.ENDER_CHEST || b.getState(false) instanceof InventoryHolder;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (plugin.getConfig().getBoolean("pack.send-on-join", true)) plugin.send(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        Block clicked = e.getClickedBlock();
        EquipmentSlot hand = e.getHand();
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || clicked == null || hand == null) return;
        if (e.useItemInHand() == Event.Result.DENY) return;
        Player player = e.getPlayer();
        boolean onCustom = blockAt(clicked) != null;
        if (onCustom) e.setUseInteractedBlock(Event.Result.DENY); // no tuning
        Content.CustomItem it = of(e.getItem());
        if (it == null || !(it.block || it.furniture)) return;
        if (player.getGameMode() == GameMode.ADVENTURE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (!player.isSneaking() && !onCustom && usable(clicked)) return;
        e.setCancelled(true);

        Block target = clicked.isReplaceable() ? clicked : clicked.getRelative(e.getBlockFace());
        if (!target.isReplaceable() || target.getY() >= target.getWorld().getMaxHeight()
                || target.getY() < target.getWorld().getMinHeight()) return;
        if (it.block && !plugin.noteBlocksSafe) {
            player.sendMessage(Component.text("Custom blocks are disabled, ask an admin to check the console.", NamedTextColor.RED));
            return;
        }
        BoundingBox box = BoundingBox.of(target);
        if (it.block && !target.getWorld().getNearbyEntities(box, x -> x instanceof LivingEntity).isEmpty()) return;
        if (!target.getWorld().getNearbyEntities(box, x -> x instanceof Interaction
                && x.getPersistentDataContainer().has(plugin.furnitureKey)).isEmpty()) return;

        BlockState before = target.getState();
        if (it.block) {
            target.setBlockData(Bukkit.createBlockData("minecraft:note_block[" + it.blockState + ",powered=false]"), false);
        }
        BlockPlaceEvent event = new BlockPlaceEvent(target, before, clicked, e.getItem(), player, true, hand);
        placing.add(player.getUniqueId());
        try {
            Bukkit.getPluginManager().callEvent(event);
        } finally {
            placing.remove(player.getUniqueId());
        }
        if (event.isCancelled() || !event.canBuild()) {
            before.update(true, false);
            return;
        }
        if (!it.block) {
            plugin.spawnFurniture(target, it, Math.round((player.getLocation().getYaw() + 180f) / 45f) * 45f);
        }
        if (player.getGameMode() != GameMode.CREATIVE) {
            ItemStack held = player.getInventory().getItem(hand);
            held.setAmount(held.getAmount() - 1);
            player.getInventory().setItem(hand, held);
        }
        player.swingHand(hand);
        target.getWorld().playSound(target.getLocation().add(0.5, 0.5, 0.5), "minecraft:block.wood.place", 1f, 0.8f);
    }

    /** Custom items must not be placed as their vanilla block. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (!placing.contains(e.getPlayer().getUniqueId()) && of(e.getItemInHand()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Content.CustomItem it = blockAt(e.getBlock());
        if (it == null) return;
        e.setDropItems(false);
        e.setExpToDrop(0);
        if (e.getPlayer().getGameMode() != GameMode.CREATIVE) drop(e.getBlock(), it);
    }

    @EventHandler(ignoreCancelled = true)
    public void onNote(NotePlayEvent e) {
        if (blockAt(e.getBlock()) != null) e.setCancelled(true);
    }

    private void explode(ExplosionResult result, List<Block> blocks) {
        if (result != ExplosionResult.DESTROY && result != ExplosionResult.DESTROY_WITH_DECAY) return;
        blocks.removeIf(block -> {
            Content.CustomItem it = blockAt(block);
            if (it == null) return false;
            block.setType(Material.AIR);
            drop(block, it);
            return true;
        });
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        explode(e.getExplosionResult(), e.blockList());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(BlockExplodeEvent e) {
        explode(e.getExplosionResult(), e.blockList());
    }

    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        for (ItemStack stack : e.getInventory().getMatrix()) {
            if (of(stack) != null) {
                e.getInventory().setResult(null);
                return;
            }
        }
    }

    // Not ignoreCancelled: Paper reports attacks on Interaction entities as already cancelled.
    @EventHandler
    public void onAttack(PrePlayerAttackEntityEvent e) {
        if (!(e.getAttacked() instanceof Interaction hitbox)) return;
        String key = hitbox.getPersistentDataContainer().get(plugin.furnitureKey, PersistentDataType.STRING);
        if (key == null) return;
        e.setCancelled(true);
        Player player = e.getPlayer();
        if (player.getGameMode() == GameMode.ADVENTURE || player.getGameMode() == GameMode.SPECTATOR) return;
        BlockBreakEvent check = new BlockBreakEvent(hitbox.getLocation().getBlock(), player);
        Bukkit.getPluginManager().callEvent(check); // lets protection plugins say no
        if (check.isCancelled()) return;
        String display = hitbox.getPersistentDataContainer().get(plugin.displayKey, PersistentDataType.STRING);
        for (Entity near : hitbox.getNearbyEntities(1, 1.5, 1)) {
            if (near.getUniqueId().toString().equals(display)) near.remove();
        }
        hitbox.remove();
        Content.CustomItem it = plugin.content.items.get(key);
        if (it != null && player.getGameMode() != GameMode.CREATIVE) drop(hitbox.getLocation().getBlock(), it);
    }

    @EventHandler(ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        Component message = e.message();
        for (Content.Glyph g : plugin.content.glyphs) {
            if (g.placeholders.isEmpty()) continue;
            if (g.permission != null && !e.getPlayer().hasPermission(g.permission)) continue;
            Component image = Component.text(g.chars).color(NamedTextColor.WHITE).font(Key.key(g.font));
            for (String placeholder : g.placeholders) {
                message = message.replaceText(b -> b.matchLiteral(placeholder).replacement(image));
            }
        }
        e.message(message);
    }
}
