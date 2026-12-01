package dev.privalo.items.gui;

import dev.privalo.items.RadiantItems;
import dev.privalo.items.item.CustomItem;
import dev.privalo.items.item.RecipeDef;
import dev.privalo.items.recipe.RecipeManager;
import dev.privalo.items.util.Expr;
import dev.privalo.items.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Shows one recipe of an item: 3x3 grid (or furnace input), arrow and result. Display-only. */
public final class RecipeViewMenu extends ItemMenu {

    private static final int[] GRID = {10, 11, 12, 19, 20, 21, 28, 29, 30};

    private final Menu back;
    private int index;

    public RecipeViewMenu(RadiantItems plugin, Player viewer, String itemId, Menu back) {
        super(plugin, viewer, itemId);
        this.back = back;
    }

    @Override
    protected String title() {
        return "<dark_gray>Receta · <#F97316>" + Text.plain(def() == null ? itemId : def().displayName());
    }

    @Override
    protected int rows() {
        return 5;
    }

    /** Icon of an ingredient: vanilla material or a display copy of the custom item. */
    private ItemStack ingredient(String raw) {
        String token = RecipeDef.token(raw);
        if (token == null) {
            return icon(Material.BARRIER, "<red>Ingrediente inválido: " + escape(raw));
        }
        if (token.startsWith("ri:")) {
            CustomItem def = plugin.items().get(token.substring(3));
            return def == null ? icon(Material.BARRIER, "<red>Falta el ítem " + token) : plugin.factory().display(def, 1);
        }
        Material material = Material.matchMaterial(token);
        return material == null || !material.isItem() ? icon(Material.BARRIER, "<red>" + token) : new ItemStack(material);
    }

    @Override
    protected void draw() {
        CustomItem def = def();
        List<RecipeManager.Entry> recipes = plugin.recipes().of(def.id);
        if (recipes.isEmpty()) {
            button(22, icon(Material.BARRIER, "<gray>Este ítem no tiene recetas"), null);
            button(36, icon(Material.ARROW, "<yellow>Volver"), e -> back.open());
            return;
        }
        index = Math.floorMod(index, recipes.size());
        RecipeDef r = recipes.get(index).recipe();
        switch (r.type) {
            case SHAPED -> {
                for (int row = 0; row < r.shape.size(); row++) {
                    String line = r.shape.get(row);
                    for (int col = 0; col < line.length(); col++) {
                        char c = line.charAt(col);
                        if (c != ' ') {
                            button(GRID[row * 3 + col], ingredient(r.keys.get(c)), null);
                        }
                    }
                }
                button(23, icon(Material.CRAFTING_TABLE, "<#FB923C>Mesa de trabajo", "<gray>Receta con forma"), null);
            }
            case SHAPELESS -> {
                for (int i = 0; i < r.ingredients.size() && i < GRID.length; i++) {
                    button(GRID[i], ingredient(r.ingredients.get(i)), null);
                }
                button(23, icon(Material.CRAFTING_TABLE, "<#FB923C>Mesa de trabajo", "<gray>Sin forma: cualquier posición"), null);
            }
            default -> {
                button(20, ingredient(r.input), null);
                Material station = switch (r.type) {
                    case BLASTING -> Material.BLAST_FURNACE;
                    case SMOKING -> Material.SMOKER;
                    default -> Material.FURNACE;
                };
                button(23, icon(station, "<#FB923C>" + Text.pretty(station.name()),
                        "<gray>Tiempo: <white>" + Expr.format(r.cookTime / 20.0) + "s",
                        "<gray>Experiencia: <white>" + Expr.format(r.experience)), null);
                button(29, icon(Material.COAL, "<gray>Cualquier combustible"), null);
            }
        }
        button(24, icon(Material.ARROW, "<#F97316>→"), null);
        button(25, plugin.factory().display(def, r.amount), null);

        List<String> info = new ArrayList<>();
        info.add("<gray>Receta <white>" + (index + 1) + "/" + recipes.size() + "</white> <dark_gray>(" + r.key + ")");
        info.add("<gray>Produce: <white>" + r.amount + "x");
        if (r.permission != null) {
            info.add(viewer.hasPermission(r.permission) ? "<green>Tienes permiso para fabricarlo" : "<red>Requiere " + r.permission);
        }
        info.addAll(RecipeBookMenu.dropLines(def.drops));
        info.add("");
        info.add("<dark_gray>Los ítems de muestra no se pueden sacar.");
        button(4, icon(Material.KNOWLEDGE_BOOK, "<#F97316>" + Text.plain(def.displayName()), info), null);

        button(36, icon(Material.ARROW, "<yellow>Volver"), e -> back.open());
        if (recipes.size() > 1) {
            button(39, icon(Material.SPECTRAL_ARROW, "<yellow>Receta anterior"), e -> {
                index--;
                redraw();
            });
            button(41, icon(Material.SPECTRAL_ARROW, "<yellow>Receta siguiente"), e -> {
                index++;
                redraw();
            });
        }
        button(44, icon(Material.BARRIER, "<red>Cerrar"), e -> viewer.closeInventory());
    }
}
