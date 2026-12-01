package dev.privalo.items.item;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.EntityType;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Natural drops of a custom item. Chances are percentages (2.5 = 2.5 %).
 *
 * <pre>
 * drops:
 *   entities: { WITHER_SKELETON: 2.5 }   # mob kills (by a player unless player-kill-only: false)
 *   blocks: { DIAMOND_ORE: 0.4 }         # block breaks (never in creative)
 *   fishing: 1.0                         # caught fish replaced by the item
 *   amount: "1-2"
 *   looting: true                        # Looting / Fortune / Luck of the Sea raise the chance
 *   bonus-per-level: 0.5                 # +50 % chance per enchantment level
 *   message: "&lt;#F97316&gt;¡Has encontrado %item%!"
 * </pre>
 */
public final class DropsDef {

    public final Map<String, Double> entities = new LinkedHashMap<>();
    public final Map<String, Double> blocks = new LinkedHashMap<>();
    public double fishing;
    public int min = 1;
    public int max = 1;
    public boolean looting = true;
    public double bonusPerLevel = 0.5;
    public boolean playerKillOnly = true;
    public String message;

    public boolean empty() {
        return entities.isEmpty() && blocks.isEmpty() && fishing <= 0;
    }

    /** Chance (0-100) raised by an enchantment level when looting is on. */
    public double chance(double base, int level) {
        double c = looting && level > 0 ? base * (1 + level * bonusPerLevel) : base;
        return Math.min(100, c);
    }

    public static DropsDef read(ConfigurationSection s, List<String> errors) {
        DropsDef d = new DropsDef();
        ConfigurationSection ent = s.getConfigurationSection("entities");
        if (ent != null) {
            for (String k : ent.getKeys(false)) {
                String type = k.trim().toUpperCase(Locale.ROOT);
                try {
                    EntityType.valueOf(type);
                } catch (IllegalArgumentException ex) {
                    errors.add("drops.entities: entidad desconocida '" + k + "'");
                    continue;
                }
                double chance = ent.getDouble(k);
                if (chance <= 0 || chance > 100) {
                    errors.add("drops.entities." + k + ": la probabilidad debe estar entre 0 y 100 (%)");
                    continue;
                }
                d.entities.put(type, chance);
            }
        }
        ConfigurationSection blk = s.getConfigurationSection("blocks");
        if (blk != null) {
            for (String k : blk.getKeys(false)) {
                Material m = Material.matchMaterial(k);
                if (m == null) {
                    errors.add("drops.blocks: bloque desconocido '" + k + "'");
                    continue;
                }
                double chance = blk.getDouble(k);
                if (chance <= 0 || chance > 100) {
                    errors.add("drops.blocks." + k + ": la probabilidad debe estar entre 0 y 100 (%)");
                    continue;
                }
                d.blocks.put(m.name(), chance);
            }
        }
        d.fishing = s.getDouble("fishing", 0);
        if (d.fishing < 0 || d.fishing > 100) {
            errors.add("drops.fishing debe estar entre 0 y 100 (%)");
            d.fishing = 0;
        }
        String amount = String.valueOf(s.get("amount", 1)).trim();
        try {
            if (amount.contains("-")) {
                String[] p = amount.split("-", 2);
                d.min = Integer.parseInt(p[0].trim());
                d.max = Integer.parseInt(p[1].trim());
            } else {
                d.min = d.max = Integer.parseInt(amount);
            }
            if (d.min < 1 || d.max < d.min || d.max > 64) {
                throw new NumberFormatException(amount);
            }
        } catch (NumberFormatException ex) {
            errors.add("drops.amount inválido '" + amount + "' (usa 1 o 1-3, máximo 64)");
            d.min = d.max = 1;
        }
        d.looting = s.getBoolean("looting", true);
        d.bonusPerLevel = Math.max(0, s.getDouble("bonus-per-level", 0.5));
        d.playerKillOnly = s.getBoolean("player-kill-only", true);
        d.message = s.getString("message");
        if (d.empty()) {
            errors.add("drops: no define entities, blocks ni fishing");
        }
        return d;
    }

    public void write(ConfigurationSection s) {
        if (!entities.isEmpty()) {
            s.createSection("entities", new LinkedHashMap<>(entities));
        }
        if (!blocks.isEmpty()) {
            s.createSection("blocks", new LinkedHashMap<>(blocks));
        }
        if (fishing > 0) {
            s.set("fishing", fishing);
        }
        s.set("amount", min == max ? (Object) min : min + "-" + max);
        if (!looting) {
            s.set("looting", false);
        }
        if (bonusPerLevel != 0.5) {
            s.set("bonus-per-level", bonusPerLevel);
        }
        if (!playerKillOnly) {
            s.set("player-kill-only", false);
        }
        if (message != null) {
            s.set("message", message);
        }
    }
}
