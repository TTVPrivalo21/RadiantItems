package dev.privalo.items.activator;

import dev.privalo.items.RadiantItems;
import dev.privalo.items.action.Action;
import dev.privalo.items.item.CustomItem;
import dev.privalo.items.item.ItemData;
import dev.privalo.items.item.ItemRef;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Equipment sets: items sharing "set: name" count as pieces when worn (armour) or held (both hands).
 * Every "set-bonuses: { N: [actions] }" tier with N &lt;= equipped pieces runs every sets.interval-ticks.
 */
public final class SetManager implements Runnable {

    /** One set: its member item ids and the bonus actions per piece count. */
    public record SetDef(String name, List<String> members, TreeMap<Integer, List<Action>> bonuses) {
    }

    private static final EquipmentSlot[] SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.HAND, EquipmentSlot.OFF_HAND};

    private final RadiantItems plugin;
    private Map<String, SetDef> sets = Collections.emptyMap();
    private final Map<UUID, Map<String, Integer>> lastTier = new HashMap<>();
    private BukkitTask task;

    public SetManager(RadiantItems plugin) {
        this.plugin = plugin;
    }

    public Map<String, SetDef> sets() {
        return sets;
    }

    /** Groups items by set and merges their bonuses (the first item, by id, that defines a tier wins). */
    public int rebuild() {
        Map<String, List<CustomItem>> grouped = new TreeMap<>();
        for (CustomItem def : plugin.items().all()) {
            if (def.set != null) {
                grouped.computeIfAbsent(def.set, k -> new ArrayList<>()).add(def);
            }
        }
        Map<String, SetDef> next = new LinkedHashMap<>();
        for (Map.Entry<String, List<CustomItem>> e : grouped.entrySet()) {
            List<String> members = new ArrayList<>();
            TreeMap<Integer, List<Action>> bonuses = new TreeMap<>();
            for (CustomItem def : e.getValue()) {
                members.add(def.id);
                for (Map.Entry<Integer, List<String>> tier : def.setBonuses.entrySet()) {
                    if (bonuses.containsKey(tier.getKey())) {
                        continue;
                    }
                    List<Action> actions = new ArrayList<>();
                    for (String line : tier.getValue()) {
                        try {
                            actions.add(Action.parse(line));
                        } catch (IllegalArgumentException ex) {
                            plugin.getLogger().warning("[set " + e.getKey() + "] " + ex.getMessage());
                        }
                    }
                    bonuses.put(tier.getKey(), List.copyOf(actions));
                }
            }
            next.put(e.getKey(), new SetDef(e.getKey(), List.copyOf(members), bonuses));
        }
        sets = next;
        lastTier.clear();
        return next.size();
    }

    public void start() {
        stop();
        long period = Math.max(10, plugin.getConfig().getLong("sets.interval-ticks", 40));
        task = Bukkit.getScheduler().runTaskTimer(plugin, this, period, period);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    public void forget(UUID player) {
        lastTier.remove(player);
    }

    /** Distinct pieces of {@code set} the player wears/holds right now. */
    public int pieces(Player player, String set) {
        Set<String> ids = new LinkedHashSet<>();
        for (EquipmentSlot slot : SLOTS) {
            CustomItem def = plugin.items().get(ItemData.id(player.getInventory().getItem(slot)));
            if (def != null && set.equals(def.set)) {
                ids.add(def.id);
            }
        }
        return ids.size();
    }

    @Override
    public void run() {
        if (sets.isEmpty()) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            try {
                tick(player);
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("Error aplicando sets a " + player.getName() + ": " + ex.getMessage());
            }
        }
    }

    private void tick(Player player) {
        Map<String, Set<String>> worn = new HashMap<>();
        Map<String, EquipmentSlot> anchor = new HashMap<>();
        for (EquipmentSlot slot : SLOTS) {
            ItemStack stack = player.getInventory().getItem(slot);
            CustomItem def = plugin.items().get(ItemData.id(stack));
            if (def == null || def.set == null || !sets.containsKey(def.set)) {
                continue;
            }
            worn.computeIfAbsent(def.set, k -> new LinkedHashSet<>()).add(def.id);
            anchor.putIfAbsent(def.set, slot);
        }
        Map<String, Integer> previous = lastTier.computeIfAbsent(player.getUniqueId(), k -> new HashMap<>());
        for (String name : new ArrayList<>(previous.keySet())) {
            if (!worn.containsKey(name)) {
                previous.remove(name);
                plugin.messages().send(player, "set-bonus-lost", "set", name);
            }
        }
        for (Map.Entry<String, Set<String>> e : worn.entrySet()) {
            SetDef set = sets.get(e.getKey());
            int count = e.getValue().size();
            Integer tier = set.bonuses().floorKey(count);
            Integer before = previous.get(set.name());
            if (tier == null) {
                if (before != null) {
                    previous.remove(set.name());
                    plugin.messages().send(player, "set-bonus-lost", "set", set.name());
                }
                continue;
            }
            if (!tier.equals(before)) {
                previous.put(set.name(), tier);
                plugin.messages().send(player, "set-bonus", "set", set.name(), "pieces", String.valueOf(count),
                        "total", String.valueOf(set.members().size()));
            }
            EquipmentSlot slot = anchor.get(set.name());
            ItemStack stack = player.getInventory().getItem(slot);
            CustomItem def = plugin.items().get(ItemData.id(stack));
            if (def == null) {
                continue;
            }
            ItemRef ref = ItemRef.slot(player, slot, stack);
            for (Map.Entry<Integer, List<Action>> bonus : set.bonuses().headMap(count, true).entrySet()) {
                ActivationContext ctx = new ActivationContext(plugin, player, def, ref, ActivatorType.HOLD_LOOP)
                        .put("set", set.name()).put("pieces", String.valueOf(count)).put("tier", String.valueOf(bonus.getKey()));
                plugin.actions().run(bonus.getValue(), ctx);
            }
        }
    }
}
