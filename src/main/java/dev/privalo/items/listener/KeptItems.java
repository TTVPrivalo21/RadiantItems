package dev.privalo.items.listener;

import dev.privalo.items.RadiantItems;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Items kept on death, waiting for their owner to respawn (data/kept-items.yml, so a restart does not lose them). */
public final class KeptItems {

    private final RadiantItems plugin;
    private final Path file;
    private final Map<UUID, List<ItemStack>> items = new HashMap<>();
    /** Saved items that could not be read; written back untouched. */
    private final Map<String, List<String>> unreadable = new HashMap<>();
    private boolean changed;

    public KeptItems(RadiantItems plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data/kept-items.yml").toPath();
        load();
    }

    private void load() {
        if (!Files.isRegularFile(file)) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException ex) {
            plugin.getLogger().severe("No se pudo leer data/kept-items.yml: " + ex.getMessage());
            try {
                Files.copy(file, file.resolveSibling("kept-items-dañado.yml"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException copy) {
                plugin.getLogger().severe("No se pudo copiar data/kept-items.yml: " + copy.getMessage());
            }
            return;
        }
        for (String key : yaml.getKeys(false)) {
            for (String data : yaml.getStringList(key)) {
                try {
                    items.computeIfAbsent(UUID.fromString(key), k -> new ArrayList<>())
                            .add(ItemStack.deserializeBytes(Base64.getDecoder().decode(data)));
                } catch (RuntimeException ex) {
                    plugin.getLogger().warning("data/kept-items.yml: ítem ilegible de " + key + ": " + ex.getMessage());
                    unreadable.computeIfAbsent(key, k -> new ArrayList<>()).add(data);
                }
            }
        }
    }

    void add(UUID owner, List<ItemStack> stacks) {
        items.computeIfAbsent(owner, k -> new ArrayList<>()).addAll(stacks);
        changed = true;
    }

    boolean has(UUID owner) {
        return items.containsKey(owner);
    }

    /** Removes and returns what is waiting for a player (empty when nothing is). */
    List<ItemStack> take(UUID owner) {
        List<ItemStack> stacks = items.remove(owner);
        if (stacks == null) {
            return List.of();
        }
        changed = true;
        return stacks;
    }

    /** Writes the file when something changed. */
    public void save() {
        if (!changed) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        Map<String, List<String>> out = new HashMap<>();
        unreadable.forEach((key, list) -> out.put(key, new ArrayList<>(list)));
        items.forEach((owner, stacks) -> {
            List<String> encoded = out.computeIfAbsent(owner.toString(), k -> new ArrayList<>());
            for (ItemStack stack : stacks) {
                encoded.add(Base64.getEncoder().encodeToString(stack.serializeAsBytes()));
            }
        });
        out.forEach(yaml::set);
        Path temp = file.resolveSibling("kept-items.tmp");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(temp, yaml.saveToString(), StandardCharsets.UTF_8);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            changed = false;
        } catch (IOException ex) {
            plugin.getLogger().severe("No se pudo guardar data/kept-items.yml: " + ex.getMessage());
        }
    }
}
