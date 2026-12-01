package dev.privalo.items.item;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One crafting/smelting recipe that produces a custom item. Ingredients are vanilla materials
 * ("DIAMOND") or other custom items ("ri:soul_seal").
 *
 * <pre>
 * recipes:
 *   main:
 *     type: shaped            # shaped | shapeless | furnace | blasting | smoking
 *     shape: [" N ", " N ", " S "]
 *     ingredients: { N: NETHERITE_INGOT, S: "ri:soul_seal" }
 *     amount: 1
 *   smelt:
 *     type: furnace
 *     input: GOLDEN_APPLE
 *     experience: 1.0
 *     cook-time: 200
 * </pre>
 */
public final class RecipeDef {

    public enum Type { SHAPED, SHAPELESS, FURNACE, BLASTING, SMOKING }

    public final String key;
    public Type type = Type.SHAPED;
    public final List<String> shape = new ArrayList<>();
    public final Map<Character, String> keys = new LinkedHashMap<>();
    public final List<String> ingredients = new ArrayList<>();
    public String input;
    public int amount = 1;
    public double experience = 0.1;
    public int cookTime = 200;
    public String permission;

    public RecipeDef(String key) {
        this.key = key;
    }

    public boolean cooking() {
        return type == Type.FURNACE || type == Type.BLASTING || type == Type.SMOKING;
    }

    /** "ri:id" (lower case) or the canonical material name; null when the reference is malformed. */
    public static String token(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String clean = raw.trim();
        if (clean.toLowerCase(Locale.ROOT).startsWith("ri:")) {
            String id = clean.substring(3).toLowerCase(Locale.ROOT);
            return ItemLoader.ID.matcher(id).matches() ? "ri:" + id : null;
        }
        Material material = Material.matchMaterial(clean);
        return material == null || material.name().endsWith("AIR") ? null : material.name();
    }

    /** Every ingredient slot as a token (multiset) — used to check that custom ingredients are the right ones. */
    public List<String> tokens() {
        List<String> out = new ArrayList<>();
        switch (type) {
            case SHAPED -> {
                for (String row : shape) {
                    for (char c : row.toCharArray()) {
                        if (c != ' ' && keys.containsKey(c)) {
                            out.add(token(keys.get(c)));
                        }
                    }
                }
            }
            case SHAPELESS -> ingredients.forEach(i -> out.add(token(i)));
            default -> out.add(token(input));
        }
        return out;
    }

    /** Every referenced "ri:id" (for reference validation). */
    public List<String> customRefs() {
        List<String> out = new ArrayList<>();
        for (String t : tokens()) {
            if (t != null && t.startsWith("ri:")) {
                out.add(t.substring(3));
            }
        }
        return out;
    }

    public static RecipeDef read(String key, ConfigurationSection s, List<String> errors) {
        RecipeDef r = new RecipeDef(key);
        String rawType = s.getString("type", "shaped").trim().toUpperCase(Locale.ROOT);
        try {
            r.type = Type.valueOf(rawType);
        } catch (IllegalArgumentException ex) {
            errors.add("receta '" + key + "': tipo desconocido '" + rawType + "' (shaped, shapeless, furnace, blasting, smoking)");
            return null;
        }
        r.amount = Math.max(1, Math.min(64, s.getInt("amount", 1)));
        r.permission = s.getString("permission");
        if (r.permission != null && r.permission.isBlank()) {
            r.permission = null;
        }
        switch (r.type) {
            case SHAPED -> {
                r.shape.addAll(s.getStringList("shape"));
                if (r.shape.isEmpty() || r.shape.size() > 3) {
                    errors.add("receta '" + key + "': shape necesita de 1 a 3 filas");
                    return null;
                }
                int width = r.shape.get(0).length();
                for (String row : r.shape) {
                    if (row.isEmpty() || row.length() > 3 || row.length() != width) {
                        errors.add("receta '" + key + "': todas las filas de shape deben medir lo mismo (1-3 caracteres)");
                        return null;
                    }
                }
                ConfigurationSection ing = s.getConfigurationSection("ingredients");
                if (ing == null) {
                    errors.add("receta '" + key + "': falta ingredients: { LETRA: MATERIAL }");
                    return null;
                }
                for (String k : ing.getKeys(false)) {
                    if (k.length() != 1 || k.charAt(0) == ' ') {
                        errors.add("receta '" + key + "': la clave de ingrediente '" + k + "' debe ser un solo carácter");
                        return null;
                    }
                    r.keys.put(k.charAt(0), ing.getString(k));
                }
                boolean any = false;
                for (String row : r.shape) {
                    for (char c : row.toCharArray()) {
                        if (c == ' ') {
                            continue;
                        }
                        any = true;
                        if (!r.keys.containsKey(c)) {
                            errors.add("receta '" + key + "': la letra '" + c + "' del shape no está en ingredients");
                            return null;
                        }
                    }
                }
                if (!any) {
                    errors.add("receta '" + key + "': el shape está vacío");
                    return null;
                }
            }
            case SHAPELESS -> {
                r.ingredients.addAll(s.getStringList("ingredients"));
                if (r.ingredients.isEmpty() || r.ingredients.size() > 9) {
                    errors.add("receta '" + key + "': shapeless necesita de 1 a 9 ingredientes");
                    return null;
                }
            }
            default -> {
                r.input = s.getString("input");
                r.experience = Math.max(0, s.getDouble("experience", 0.1));
                r.cookTime = Math.max(1, s.getInt("cook-time", r.type == Type.FURNACE ? 200 : 100));
                if (r.input == null) {
                    errors.add("receta '" + key + "': los hornos necesitan input:");
                    return null;
                }
            }
        }
        for (String t : r.tokens()) {
            if (t == null) {
                errors.add("receta '" + key + "': ingrediente inválido (usa MATERIAL o ri:id)");
                return null;
            }
        }
        return r;
    }

    public void write(ConfigurationSection s) {
        s.set("type", type.name().toLowerCase(Locale.ROOT));
        switch (type) {
            case SHAPED -> {
                s.set("shape", new ArrayList<>(shape));
                Map<String, Object> ing = new LinkedHashMap<>();
                keys.forEach((c, v) -> ing.put(String.valueOf(c), v));
                s.createSection("ingredients", ing);
            }
            case SHAPELESS -> s.set("ingredients", new ArrayList<>(ingredients));
            default -> {
                s.set("input", input);
                s.set("experience", experience);
                s.set("cook-time", cookTime);
            }
        }
        if (amount != 1) {
            s.set("amount", amount);
        }
        if (permission != null) {
            s.set("permission", permission);
        }
    }
}
