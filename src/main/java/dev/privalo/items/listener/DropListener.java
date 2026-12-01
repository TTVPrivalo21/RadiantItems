package dev.privalo.items.listener;

import dev.privalo.items.RadiantItems;
import dev.privalo.items.item.CustomItem;
import dev.privalo.items.item.DropsDef;
import dev.privalo.items.item.ItemData;
import dev.privalo.items.util.Messages;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** Natural drops declared in items' "drops:" sections: mob kills, block breaks and fishing. */
public final class DropListener implements Listener {

    private record Candidate(String itemId, double chance) {
    }

    private final RadiantItems plugin;
    private Map<String, List<Candidate>> byEntity = Collections.emptyMap();
    private Map<String, List<Candidate>> byBlock = Collections.emptyMap();
    private List<Candidate> fishing = Collections.emptyList();

    public DropListener(RadiantItems plugin) {
        this.plugin = plugin;
    }

    /** Rebuilds the lookup tables after items are (re)loaded. Returns the number of drop entries. */
    public int rebuild() {
        Map<String, List<Candidate>> entities = new HashMap<>();
        Map<String, List<Candidate>> blocks = new HashMap<>();
        List<Candidate> fish = new ArrayList<>();
        int count = 0;
        for (CustomItem def : plugin.items().all()) {
            DropsDef d = def.drops;
            if (d == null) {
                continue;
            }
            for (Map.Entry<String, Double> e : d.entities.entrySet()) {
                entities.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(new Candidate(def.id, e.getValue()));
                count++;
            }
            for (Map.Entry<String, Double> e : d.blocks.entrySet()) {
                blocks.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(new Candidate(def.id, e.getValue()));
                count++;
            }
            if (d.fishing > 0) {
                fish.add(new Candidate(def.id, d.fishing));
                count++;
            }
        }
        byEntity = entities;
        byBlock = blocks;
        fishing = fish;
        return count;
    }

    private static int level(Player player, String enchantment) {
        if (player == null) {
            return 0;
        }
        Enchantment e = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(enchantment));
        return e == null ? 0 : player.getInventory().getItemInMainHand().getEnchantmentLevel(e);
    }

    /** Rolls every candidate and returns the stacks that dropped (several items may drop at once). */
    private List<ItemStack> roll(List<Candidate> candidates, Player player, int enchantLevel) {
        List<ItemStack> out = new ArrayList<>();
        if (candidates == null) {
            return out;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (Candidate c : candidates) {
            CustomItem def = plugin.items().get(c.itemId());
            if (def == null || def.drops == null) {
                continue;
            }
            double chance = def.drops.chance(c.chance(), enchantLevel);
            if (random.nextDouble(100) >= chance) {
                continue;
            }
            int amount = def.drops.min == def.drops.max ? def.drops.min : random.nextInt(def.drops.min, def.drops.max + 1);
            out.addAll(plugin.giveStacks(def, amount));
            if (player != null && def.drops.message != null && !def.drops.message.isEmpty()) {
                plugin.messages().sendRaw(player, Messages.apply(def.drops.message, "item", def.displayName(), "amount", String.valueOf(amount),
                        "chance", String.format(java.util.Locale.ROOT, "%.2f", chance)));
            }
        }
        return out;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onKill(EntityDeathEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity instanceof Player || entity.getPersistentDataContainer().has(ItemData.TEMPORARY, PersistentDataType.BYTE)) {
            return;
        }
        List<Candidate> candidates = byEntity.get(entity.getType().name());
        if (candidates == null) {
            return;
        }
        Player killer = entity.getKiller();
        List<Candidate> allowed = new ArrayList<>();
        for (Candidate c : candidates) {
            CustomItem def = plugin.items().get(c.itemId());
            if (def != null && def.drops != null && (killer != null || !def.drops.playerKillOnly)) {
                allowed.add(c);
            }
        }
        event.getDrops().addAll(roll(allowed, killer, level(killer, "looting")));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR || !event.isDropItems()) {
            return;
        }
        Block block = event.getBlock();
        List<ItemStack> drops = roll(byBlock.get(block.getType().name()), player, level(player, "fortune"));
        for (ItemStack stack : drops) {
            block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), stack);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        if (event.getState() != PlayerFishEvent.State.CAUGHT_FISH || !(event.getCaught() instanceof Item caught) || fishing.isEmpty()) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack rod = player.getInventory().getItemInMainHand();
        if (rod.getType() != org.bukkit.Material.FISHING_ROD) {
            rod = player.getInventory().getItemInOffHand();
        }
        Enchantment luck = Registry.ENCHANTMENT.get(NamespacedKey.minecraft("luck_of_the_sea"));
        int level = luck == null ? 0 : rod.getEnchantmentLevel(luck);
        List<ItemStack> drops = roll(fishing, player, level);
        if (drops.isEmpty()) {
            return;
        }
        caught.setItemStack(drops.get(0));
        for (int i = 1; i < drops.size(); i++) {
            player.getInventory().addItem(drops.get(i)).values()
                    .forEach(s -> player.getWorld().dropItemNaturally(player.getLocation(), s));
        }
        plugin.messages().actionBar(player, plugin.messages().raw("fishing-catch"));
    }
}
