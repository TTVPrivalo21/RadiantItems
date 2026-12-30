package dev.privalo.items.recipe;

import dev.privalo.items.RadiantItems;
import dev.privalo.items.item.CustomItem;
import dev.privalo.items.item.ItemData;
import dev.privalo.items.item.ItemFactory;
import dev.privalo.items.item.RecipeDef;
import io.papermc.paper.event.server.ServerResourcesReloadedEvent;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockCookEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.BlastingRecipe;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.SmokingRecipe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Registers the recipes declared in items' "recipes:" sections as real Bukkit recipes.
 * Custom ingredients ("ri:id") are matched by material and then verified here, so a vanilla item or a
 * different custom item of the same material never works as a substitute. Results are created fresh
 * for every craft/smelt (own UUID, uses and variables).
 */
public final class RecipeManager implements Listener {

    /** A registered recipe: which item it produces and its definition. */
    public record Entry(NamespacedKey key, String itemId, RecipeDef recipe) {
    }

    private final RadiantItems plugin;
    private Map<NamespacedKey, Entry> registered = Collections.emptyMap();

    public RecipeManager(RadiantItems plugin) {
        this.plugin = plugin;
    }

    public static NamespacedKey key(CustomItem def, RecipeDef recipe) {
        return new NamespacedKey(ItemData.NS, "r_" + def.id + "_" + recipe.key);
    }

    public boolean isOwn(Recipe recipe) {
        return recipe instanceof Keyed keyed && registered.containsKey(keyed.getKey());
    }

    /** Registered recipes of one item, in YAML order. */
    public List<Entry> of(String itemId) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : registered.values()) {
            if (e.itemId().equals(itemId)) {
                out.add(e);
            }
        }
        return out;
    }

    public int count() {
        return registered.size();
    }

    /** Unregisters every recipe of the plugin (on disable). */
    public void clear() {
        for (NamespacedKey key : registered.keySet()) {
            Bukkit.removeRecipe(key, false);
        }
        registered = Collections.emptyMap();
    }

    /**
     * Removes the previous recipes and registers the current ones. Returns how many were registered.
     * <p>
     * Every key is removed right before being added again: a recipe left behind by a previous instance (crash,
     * plugin reloaders) would otherwise make {@code addRecipe} fail and stay registered with its old result and
     * without our ingredient checks. Keys that no longer exist are taken out of the recipe book of online players
     * so they are not saved as stale entries.
     */
    public int reload() {
        Map<NamespacedKey, Entry> previous = registered;
        for (NamespacedKey key : previous.keySet()) {
            Bukkit.removeRecipe(key, false);
        }
        Map<NamespacedKey, Entry> next = new LinkedHashMap<>();
        if (plugin.getConfig().getBoolean("recipes.enabled", true)) {
            for (CustomItem def : plugin.items().all()) {
                for (RecipeDef recipe : def.recipes) {
                    NamespacedKey key = key(def, recipe);
                    Recipe built = build(key, def, recipe);
                    if (built == null) {
                        continue;
                    }
                    try {
                        Bukkit.removeRecipe(key, false);
                        if (Bukkit.addRecipe(built, false)) {
                            next.put(key, new Entry(key, def.id, recipe));
                        } else {
                            plugin.getLogger().warning("[" + def.id + "] no se pudo registrar la receta '" + recipe.key + "' (¿clave repetida?)");
                        }
                    } catch (IllegalStateException | IllegalArgumentException ex) {
                        plugin.getLogger().warning("[" + def.id + "] receta '" + recipe.key + "' inválida: " + ex.getMessage());
                    }
                }
            }
        }
        registered = next;
        List<NamespacedKey> retired = new ArrayList<>();
        for (NamespacedKey key : previous.keySet()) {
            if (!next.containsKey(key)) {
                retired.add(key);
            }
        }
        if (!retired.isEmpty()) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                player.undiscoverRecipes(retired);
            }
        }
        Bukkit.updateRecipes();
        if (plugin.getConfig().getBoolean("recipes.discover-on-join", true)) {
            Bukkit.getOnlinePlayers().forEach(this::discover);
        }
        return next.size();
    }

    private RecipeChoice choice(CustomItem owner, String raw) {
        String token = RecipeDef.token(raw);
        if (token == null) {
            return null;
        }
        if (token.startsWith("ri:")) {
            CustomItem ingredient = plugin.items().get(token.substring(3));
            if (ingredient == null) {
                plugin.getLogger().warning("[" + owner.id + "] la receta usa " + raw + ", que no existe: receta omitida.");
                return null;
            }
            return new RecipeChoice.MaterialChoice(ItemFactory.material(ingredient));
        }
        Material material = Material.matchMaterial(token);
        return material == null || !material.isItem() ? null : new RecipeChoice.MaterialChoice(material);
    }

    private Recipe build(NamespacedKey key, CustomItem def, RecipeDef r) {
        ItemStack result = plugin.factory().create(def, r.amount);
        switch (r.type) {
            case SHAPED -> {
                ShapedRecipe recipe = new ShapedRecipe(key, result);
                recipe.shape(r.shape.toArray(new String[0]));
                for (Map.Entry<Character, String> e : r.keys.entrySet()) {
                    RecipeChoice choice = choice(def, e.getValue());
                    if (choice == null) {
                        return null;
                    }
                    recipe.setIngredient(e.getKey(), choice);
                }
                recipe.setGroup(ItemData.NS);
                return recipe;
            }
            case SHAPELESS -> {
                ShapelessRecipe recipe = new ShapelessRecipe(key, result);
                for (String ingredient : r.ingredients) {
                    RecipeChoice choice = choice(def, ingredient);
                    if (choice == null) {
                        return null;
                    }
                    recipe.addIngredient(choice);
                }
                recipe.setGroup(ItemData.NS);
                return recipe;
            }
            default -> {
                RecipeChoice input = choice(def, r.input);
                if (input == null) {
                    return null;
                }
                return switch (r.type) {
                    case BLASTING -> new BlastingRecipe(key, result, input, (float) r.experience, r.cookTime);
                    case SMOKING -> new SmokingRecipe(key, result, input, (float) r.experience, r.cookTime);
                    default -> new FurnaceRecipe(key, result, input, (float) r.experience, r.cookTime);
                };
            }
        }
    }

    /** "ri:id" for custom items, otherwise the material name; null for empty slots. */
    public static String tokenOf(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            return null;
        }
        String id = ItemData.id(stack);
        return id != null ? "ri:" + id : stack.getType().name();
    }

    private static boolean sameMultiset(List<String> expected, List<String> actual) {
        if (expected.size() != actual.size()) {
            return false;
        }
        Map<String, Integer> counts = new HashMap<>();
        expected.forEach(t -> counts.merge(t, 1, Integer::sum));
        for (String t : actual) {
            Integer left = counts.get(t);
            if (left == null || left == 0) {
                return false;
            }
            counts.put(t, left - 1);
        }
        return true;
    }

    // ───────────────────────── crafting ─────────────────────────

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepare(PrepareItemCraftEvent event) {
        Recipe recipe = event.getRecipe();
        if (!(recipe instanceof Keyed keyed)) {
            return;
        }
        Entry entry = registered.get(keyed.getKey());
        if (entry == null) {
            return;
        }
        CustomItem def = plugin.items().get(entry.itemId());
        HumanEntity viewer = event.getView().getPlayer();
        if (def == null || (entry.recipe().permission != null && !viewer.hasPermission(entry.recipe().permission))) {
            event.getInventory().setResult(null);
            return;
        }
        List<String> actual = new ArrayList<>();
        for (ItemStack stack : event.getInventory().getMatrix()) {
            String token = tokenOf(stack);
            if (token != null) {
                actual.add(token);
            }
        }
        if (!sameMultiset(entry.recipe().tokens(), actual)) {
            event.getInventory().setResult(null);
            return;
        }
        event.getInventory().setResult(plugin.factory().create(def, entry.recipe().amount));
    }

    /** 1.21 crafters cannot verify custom ingredients nor create unique results: they skip our recipes. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent event) {
        if (registered.containsKey(event.getRecipe().getKey())) {
            event.setCancelled(true);
        }
    }

    // ───────────────────────── smelting ─────────────────────────

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCook(BlockCookEvent event) {
        if (event.getRecipe() == null) {
            return;
        }
        Entry entry = registered.get(event.getRecipe().getKey());
        if (entry == null) {
            return;
        }
        CustomItem def = plugin.items().get(entry.itemId());
        String expected = RecipeDef.token(entry.recipe().input);
        if (def == null || expected == null || !expected.equals(tokenOf(event.getSource()))) {
            event.setCancelled(true);
            return;
        }
        event.setResult(plugin.factory().create(def, entry.recipe().amount));
    }

    // ───────────────────────── recipe book ─────────────────────────

    /** Unlocks our recipes in the vanilla recipe book (respecting per-recipe permissions); only missing ones are sent. */
    public void discover(Player player) {
        List<NamespacedKey> keys = new ArrayList<>();
        for (Entry e : registered.values()) {
            if (player.hasDiscoveredRecipe(e.key())) {
                continue;
            }
            if (e.recipe().permission == null || player.hasPermission(e.recipe().permission)) {
                keys.add(e.key());
            }
        }
        if (!keys.isEmpty()) {
            player.discoverRecipes(keys);
        }
    }

    /**
     * Datapack reloads ({@code /minecraft:reload}, {@code /datapack}, or plugins calling {@code Bukkit.reloadData()},
     * such as RadiantUI when it installs its quick-menu datapack) rebuild the server's recipe manager and drop
     * every plugin recipe. Without re-registering them, crafting stops working and every player who joins
     * afterwards gets "Tried to load unrecognized recipe: radiantitems:... removed now" in the console.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onResourcesReloaded(ServerResourcesReloadedEvent event) {
        int missing = 0;
        for (NamespacedKey key : registered.keySet()) {
            if (Bukkit.getRecipe(key) == null) {
                missing++;
            }
        }
        if (missing == 0) {
            return;
        }
        int count = reload();
        plugin.getLogger().info("Datos del servidor recargados (" + event.getCause() + "): " + missing
                + " recetas de RadiantItems habían desaparecido; " + count + " registradas de nuevo.");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        if (plugin.getConfig().getBoolean("recipes.discover-on-join", true)) {
            discover(event.getPlayer());
        }
    }
}
