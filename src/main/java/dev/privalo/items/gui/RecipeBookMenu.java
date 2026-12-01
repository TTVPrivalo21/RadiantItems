package dev.privalo.items.gui;

import dev.privalo.items.RadiantItems;
import dev.privalo.items.item.CustomItem;
import dev.privalo.items.item.DropsDef;
import dev.privalo.items.recipe.RecipeManager;
import dev.privalo.items.util.Expr;
import dev.privalo.items.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * /ri recipes: every craftable item (and the natural drops of each one). Samples are display-only
 * copies and every click is cancelled, so nothing can be taken out.
 */
public final class RecipeBookMenu extends Menu {

    private static final int PAGE = 45;
    private int page;

    public RecipeBookMenu(RadiantItems plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<dark_gray>Libro de recetas · <#F97316>RadiantItems";
    }

    @Override
    protected int rows() {
        return 6;
    }

    private List<CustomItem> entries() {
        List<CustomItem> out = new ArrayList<>();
        for (CustomItem def : plugin.items().all()) {
            if (!plugin.recipes().of(def.id).isEmpty() || def.drops != null) {
                out.add(def);
            }
        }
        out.sort(Comparator.comparing((CustomItem d) -> d.category).thenComparing(d -> d.id));
        return out;
    }

    /** "Zombie 1.5%, Skeleton 1%" style summary of a drop table. */
    static List<String> dropLines(DropsDef drops) {
        List<String> out = new ArrayList<>();
        if (drops == null) {
            return out;
        }
        for (Map.Entry<String, Double> e : drops.entities.entrySet()) {
            out.add("<gray>Cae de <white>" + Text.pretty(e.getKey()) + "</white>: <#F97316>" + Expr.format(e.getValue()) + "%");
        }
        for (Map.Entry<String, Double> e : drops.blocks.entrySet()) {
            out.add("<gray>Al picar <white>" + Text.pretty(e.getKey()) + "</white>: <#F97316>" + Expr.format(e.getValue()) + "%");
        }
        if (drops.fishing > 0) {
            out.add("<gray>Pescando: <#F97316>" + Expr.format(drops.fishing) + "%");
        }
        if (drops.looting && !out.isEmpty()) {
            out.add("<dark_gray>Botín / Fortuna / Suerte marina aumentan la probabilidad");
        }
        return out;
    }

    @Override
    protected void draw() {
        List<CustomItem> list = entries();
        int pages = Math.max(1, (list.size() + PAGE - 1) / PAGE);
        page = Math.min(page, pages - 1);
        for (int i = 0; i < PAGE; i++) {
            int index = page * PAGE + i;
            if (index >= list.size()) {
                break;
            }
            CustomItem def = list.get(index);
            List<RecipeManager.Entry> recipes = plugin.recipes().of(def.id);
            ItemStack icon = plugin.factory().display(def, 1);
            ItemMeta meta = icon.getItemMeta();
            List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
            lore.add(Text.item(""));
            if (!recipes.isEmpty()) {
                lore.add(Text.item("<#FB923C>⚒ " + recipes.size() + (recipes.size() == 1 ? " receta" : " recetas") + " <gray>· clic para ver"));
            }
            for (String line : dropLines(def.drops)) {
                lore.add(Text.item(line));
            }
            meta.lore(lore);
            icon.setItemMeta(meta);
            String id = def.id;
            button(i, icon, e -> {
                if (!plugin.recipes().of(id).isEmpty()) {
                    new RecipeViewMenu(plugin, viewer, id, this).open();
                }
            });
        }
        if (list.isEmpty()) {
            button(22, icon(Material.BOOK, "<gray>Todavía no hay recetas", "<dark_gray>Añade recipes: o drops: a un ítem."), null);
        }
        if (page > 0) {
            button(48, icon(Material.SPECTRAL_ARROW, "<yellow>Página anterior"), e -> {
                page--;
                redraw();
            });
        }
        button(49, icon(Material.KNOWLEDGE_BOOK, "<#F97316>Libro de recetas", "<white>" + list.size() + " ítems",
                "<gray>Página " + (page + 1) + "/" + pages), null);
        if (page < pages - 1) {
            button(50, icon(Material.SPECTRAL_ARROW, "<yellow>Página siguiente"), e -> {
                page++;
                redraw();
            });
        }
        button(53, icon(Material.BARRIER, "<red>Cerrar"), e -> viewer.closeInventory());
    }
}
