package dev.privalo.items.item;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.google.common.collect.Multimap;
import dev.privalo.items.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * /ri import: turns the item in the admin's hand into a new definition (material, name, lore, glint,
 * enchantments, flags, unbreakable, attributes, colour, head texture, model data). A RadiantItems item
 * in hand is copied as a whole definition (activators included).
 */
public final class ItemImporter {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private ItemImporter() {
        throw new AssertionError("Clase de utilidades: no se instancia");
    }

    public static CustomItem fromStack(String id, ItemStack stack, ItemRegistry registry, List<String> notes) {
        String sourceId = ItemData.id(stack);
        CustomItem source = sourceId == null ? null : registry.get(sourceId);
        if (source != null) {
            YamlConfiguration yml = new YamlConfiguration();
            ItemLoader.write(source, yml);
            CustomItem copy = ItemLoader.read(id, yml, notes);
            notes.add("copiada la definición completa de " + source.id + " (activadores incluidos)");
            return copy;
        }
        CustomItem def = new CustomItem(id);
        def.material = stack.getType().name();
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            def.revision = ItemLoader.revision(def);
            return def;
        }
        Component name = meta.displayName();
        def.name = name == null ? "<white>" + Text.pretty(def.material) : MM.serialize(name);
        List<Component> lore = meta.lore();
        if (lore != null) {
            for (Component line : lore) {
                def.lore.add(MM.serialize(line));
            }
        }
        def.glow = meta.hasEnchantmentGlintOverride() && Boolean.TRUE.equals(meta.getEnchantmentGlintOverride());
        for (Map.Entry<Enchantment, Integer> e : meta.getEnchants().entrySet()) {
            NamespacedKey key = Registry.ENCHANTMENT.getKey(e.getKey());
            if (key != null) {
                def.enchantments.put(key.getKey(), e.getValue());
            }
        }
        for (ItemFlag flag : meta.getItemFlags()) {
            def.flags.add(flag.name());
        }
        def.unbreakable = meta.isUnbreakable();
        Multimap<Attribute, AttributeModifier> modifiers = meta.getAttributeModifiers();
        if (modifiers != null) {
            for (Map.Entry<Attribute, AttributeModifier> e : modifiers.entries()) {
                NamespacedKey key = Registry.ATTRIBUTE.getKey(e.getKey());
                if (key == null) {
                    continue;
                }
                AttributeModifier mod = e.getValue();
                String op = switch (mod.getOperation()) {
                    case ADD_SCALAR -> "MULTIPLY";
                    case MULTIPLY_SCALAR_1 -> "MULTIPLY_SCALAR_1";
                    default -> "ADD";
                };
                String attribute = key.getKey().replace("generic.", "").replace("player.", "").toUpperCase(Locale.ROOT);
                def.attributes.add(attribute + ": " + mod.getAmount() + " " + mod.getSlotGroup().toString().toLowerCase(Locale.ROOT) + " " + op);
            }
        }
        if (meta instanceof LeatherArmorMeta leather) {
            Color color = leather.getColor();
            if (!color.equals(Bukkit.getItemFactory().getDefaultLeatherColor())) {
                def.color = Text.hex(color);
            }
        } else if (meta instanceof PotionMeta potion && potion.hasColor() && potion.getColor() != null) {
            def.color = Text.hex(potion.getColor());
        }
        if (meta instanceof SkullMeta skull && skull.getPlayerProfile() != null) {
            PlayerProfile profile = skull.getPlayerProfile();
            for (ProfileProperty property : profile.getProperties()) {
                if (property.getName().equals("textures")) {
                    def.skullTexture = property.getValue();
                }
            }
            if (def.skullTexture == null) {
                notes.add("la cabeza no tiene textura base64 (cabeza de un jugador sin cargar): se importa sin ella");
            }
        }
        if (meta.hasCustomModelData()) {
            def.customModelData = meta.getCustomModelData();
        }
        if (meta.hasItemModel() && meta.getItemModel() != null) {
            def.itemModel = meta.getItemModel().toString();
        }
        if (meta.hasMaxStackSize()) {
            def.maxStack = meta.getMaxStackSize();
        }
        if (def.lore.isEmpty()) {
            def.lore.add("<white>Importado con /ri import.");
        }
        def.revision = ItemLoader.revision(def);
        return def;
    }

    /** Attribute names found in a definition that the current server does not know (for warnings). */
    public static List<String> unknownAttributes(CustomItem def) {
        List<String> out = new ArrayList<>();
        for (String line : def.attributes) {
            String name = Attributes.parse(line).attribute();
            if (Attributes.resolve(name) == null) {
                out.add(name);
            }
        }
        return out;
    }
}
