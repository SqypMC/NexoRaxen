package com.tomaseu.nexoraxen;

import io.papermc.paper.event.player.PlayerStonecutterRecipeSelectEvent;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Crafter;
import org.bukkit.entity.HumanEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockCookEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.BlastingRecipe;
import org.bukkit.inventory.CampfireRecipe;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.SmithingTransformRecipe;
import org.bukkit.inventory.SmokingRecipe;
import org.bukkit.inventory.StonecuttingRecipe;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Registers the loaded recipes and keeps custom items out of vanilla ones. */
final class Recipes implements Listener {
    private final NexoRaxenPlugin plugin;
    private volatile Map<NamespacedKey, Content.RecipeDef> registered = Map.of();

    Recipes(NexoRaxenPlugin plugin) {
        this.plugin = plugin;
    }

    /** Builds the recipes now and returns the registration step, which must run on the global thread. */
    Runnable prepare(Content c) {
        Map<NamespacedKey, Recipe> built = new LinkedHashMap<>();
        Map<NamespacedKey, Content.RecipeDef> definitions = new LinkedHashMap<>();
        for (Content.RecipeDef def : c.recipes) {
            String name = Util.safe(def.format + "/" + def.type + "/" + def.id);
            NamespacedKey key = new NamespacedKey(plugin, name);
            for (int n = 2; built.containsKey(key); n++) key = new NamespacedKey(plugin, name + "_" + n);
            try {
                built.put(key, build(c, key, def));
                definitions.put(key, def);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Recipe " + def.id + " could not be built: " + e.getMessage());
            }
        }
        return () -> {
            for (NamespacedKey key : registered.keySet()) Bukkit.removeRecipe(key);
            Map<NamespacedKey, Content.RecipeDef> added = new LinkedHashMap<>();
            built.forEach((key, recipe) -> {
                try {
                    Bukkit.removeRecipe(key);
                    if (Bukkit.addRecipe(recipe)) added.put(key, definitions.get(key));
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("Recipe " + key.getKey() + " was rejected by the server: " + e.getMessage());
                }
            });
            registered = added;
            if (!Bukkit.getOnlinePlayers().isEmpty()) Bukkit.updateRecipes();
        };
    }

    private Recipe build(Content c, NamespacedKey key, Content.RecipeDef def) {
        ItemStack result = stack(c, def.result, def.amount);
        switch (def.type) {
            case "shaped" -> {
                ShapedRecipe recipe = new ShapedRecipe(key, result);
                recipe.shape(def.shape.toArray(String[]::new));
                def.key.forEach((symbol, ingredient) -> recipe.setIngredient(symbol, choice(c, ingredient)));
                return recipe;
            }
            case "shapeless" -> {
                ShapelessRecipe recipe = new ShapelessRecipe(key, result);
                def.shapeless.forEach(ingredient -> recipe.addIngredient(choice(c, ingredient)));
                return recipe;
            }
            case "furnace" -> {
                return new FurnaceRecipe(key, result, choice(c, def.input), def.experience, def.time);
            }
            case "blasting" -> {
                return new BlastingRecipe(key, result, choice(c, def.input), def.experience, def.time);
            }
            case "smoking" -> {
                return new SmokingRecipe(key, result, choice(c, def.input), def.experience, def.time);
            }
            case "campfire" -> {
                return new CampfireRecipe(key, result, choice(c, def.input), def.experience, def.time);
            }
            case "stonecutting" -> {
                return new StonecuttingRecipe(key, result, choice(c, def.input));
            }
            case "smithing" -> {
                boolean clashesWithVanilla = def.template.equals("material:NETHERITE_UPGRADE_SMITHING_TEMPLATE")
                        || def.template.endsWith("_ARMOR_TRIM_SMITHING_TEMPLATE");
                // Matching the base by material lets worn or enchanted gear be upgraded; the id is checked on use.
                RecipeChoice base = def.base.startsWith("item:") && !clashesWithVanilla
                        ? new RecipeChoice.MaterialChoice(c.items.get(def.base.substring(5)).material)
                        : choice(c, def.base);
                return new SmithingTransformRecipe(key, result, choice(c, def.template), base,
                        choice(c, def.addition), def.copy);
            }
            default -> throw new IllegalArgumentException("unknown type " + def.type);
        }
    }

    private static Tag<Material> tag(String ingredient) {
        NamespacedKey key = NamespacedKey.fromString(ingredient.substring(4));
        Tag<Material> tag = key == null ? null : Bukkit.getTag(Tag.REGISTRY_ITEMS, key, Material.class);
        if (tag == null) throw new IllegalArgumentException("unknown item tag " + ingredient.substring(4));
        return tag;
    }

    private ItemStack stack(Content c, String ingredient, int amount) {
        if (ingredient.startsWith("item:")) return plugin.create(c, c.items.get(ingredient.substring(5)), amount);
        if (ingredient.startsWith("material:")) return new ItemStack(Material.valueOf(ingredient.substring(9)), amount);
        return new ItemStack(tag(ingredient).getValues().iterator().next(), amount);
    }

    private RecipeChoice choice(Content c, String ingredient) {
        if (ingredient.startsWith("item:")) return new RecipeChoice.ExactChoice(stack(c, ingredient, 1));
        if (ingredient.startsWith("material:")) return new RecipeChoice.MaterialChoice(Material.valueOf(ingredient.substring(9)));
        return new RecipeChoice.MaterialChoice(tag(ingredient));
    }

    /** Used by /nr selftest: every recipe is registered and crafting grids find the right one. */
    List<String> check(World world) {
        List<String> problems = new ArrayList<>();
        registered.forEach((key, def) -> {
            if (Bukkit.getRecipe(key) == null) {
                problems.add(key + " is not registered");
                return;
            }
            boolean shaped = def.type.equals("shaped");
            if (!shaped && !def.type.equals("shapeless")) return;
            ItemStack[] grid = new ItemStack[9];
            if (shaped) {
                for (int row = 0; row < def.shape.size(); row++) {
                    for (int x = 0; x < def.shape.get(row).length(); x++) {
                        char symbol = def.shape.get(row).charAt(x);
                        if (symbol != ' ') grid[row * 3 + x] = stack(plugin.content, def.key.get(symbol), 1);
                    }
                }
            } else {
                for (int i = 0; i < def.shapeless.size(); i++) grid[i] = stack(plugin.content, def.shapeless.get(i), 1);
            }
            Recipe found = Bukkit.getCraftingRecipe(grid, world);
            if (!(found instanceof Keyed keyed && keyed.getKey().equals(key))) {
                problems.add(key + " does not match its ingredients, found "
                        + (found instanceof Keyed other ? other.getKey() : "nothing"));
            }
        });
        return problems;
    }

    // ---------------------------------------------------------------- guards

    private String custom(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) return null;
        return stack.getItemMeta().getPersistentDataContainer().get(plugin.itemKey, PersistentDataType.STRING);
    }

    private boolean anyCustom(ItemStack[] stacks) {
        for (ItemStack stack : stacks) if (custom(stack) != null) return true;
        return false;
    }

    private boolean expected(Content.RecipeDef def, ItemStack[] stacks) {
        Set<String> wanted = def.ingredients();
        for (ItemStack stack : stacks) {
            String id = custom(stack);
            if (id != null && !wanted.contains("item:" + id)) return false;
        }
        return true;
    }

    private static boolean permitted(Content.RecipeDef def, List<HumanEntity> viewers) {
        return def.permission == null || viewers.stream().anyMatch(v -> v.hasPermission(def.permission));
    }

    private Content.RecipeDef definition(Recipe recipe) {
        return recipe instanceof Keyed keyed ? registered.get(keyed.getKey()) : null;
    }

    private static boolean isVanilla(Recipe recipe) {
        return !(recipe instanceof Keyed keyed) || keyed.getKey().getNamespace().equals("minecraft");
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        e.getPlayer().discoverRecipes(registered.entrySet().stream()
                .filter(x -> x.getValue().permission == null || e.getPlayer().hasPermission(x.getValue().permission))
                .map(Map.Entry::getKey).toList());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onCraft(PrepareItemCraftEvent e) {
        ItemStack[] matrix = e.getInventory().getMatrix();
        Recipe recipe = e.getRecipe();
        Content.RecipeDef def = definition(recipe);
        if (def != null) {
            if (!expected(def, matrix) || !permitted(def, e.getViewers())) e.getInventory().setResult(null);
        } else if (anyCustom(matrix) && (e.isRepair() || isVanilla(recipe))) {
            e.getInventory().setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent e) {
        if (!(e.getBlock().getState() instanceof Crafter crafter)) return;
        ItemStack[] matrix = crafter.getInventory().getContents();
        Content.RecipeDef def = definition(e.getRecipe());
        // A crafter has no player, so recipes that need a permission never run in one.
        if (def != null ? def.permission != null || !expected(def, matrix) : anyCustom(matrix) && isVanilla(e.getRecipe())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSmith(PrepareSmithingEvent e) {
        ItemStack[] inputs = {e.getInventory().getItem(0), e.getInventory().getItem(1), e.getInventory().getItem(2)};
        Content.RecipeDef def = definition(e.getInventory().getRecipe());
        if (def != null) {
            boolean base = !def.base.startsWith("item:") || def.base.equals("item:" + custom(inputs[1]));
            if (!base || !expected(def, inputs) || !permitted(def, e.getViewers())) e.setResult(null);
        } else if (anyCustom(inputs)) {
            e.setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStonecut(PlayerStonecutterRecipeSelectEvent e) {
        String input = custom(e.getStonecutterInventory().getInputItem());
        Content.RecipeDef def = definition(e.getStonecuttingRecipe());
        if (def == null) {
            if (input != null) e.setCancelled(true);
        } else if (input != null && !def.input.equals("item:" + input)
                || def.permission != null && !e.getPlayer().hasPermission(def.permission)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCook(BlockCookEvent e) {
        String source = custom(e.getSource());
        if (source == null) return;
        String station = switch (e.getBlock().getType()) {
            case FURNACE -> "furnace";
            case BLAST_FURNACE -> "blasting";
            case SMOKER -> "smoking";
            case CAMPFIRE, SOUL_CAMPFIRE -> "campfire";
            default -> "";
        };
        for (Content.RecipeDef def : registered.values()) {
            if (def.type.equals(station) && def.input.equals("item:" + source)) {
                e.setResult(stack(plugin.content, def.result, def.amount));
                return;
            }
        }
        e.setCancelled(true); // a custom item is not the vanilla material it is built on
    }
}
