package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import org.bukkit.plugin.Plugin;

public class IntegrationManager {

    private final ChunkLockPlugin plugin;

    public IntegrationManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        plugin.getLogger().info("IntegrationManager loaded.");
    }

    public void reload() {
    }

    public boolean isPluginEnabled(String pluginName) {
        Plugin p = plugin.getServer().getPluginManager().getPlugin(pluginName);
        return p != null && p.isEnabled();
    }

    public boolean isVaultEnabled() {
        return isPluginEnabled("Vault");
    }

    public boolean isPlaceholderAPIEnabled() {
        return isPluginEnabled("PlaceholderAPI");
    }

    public boolean isItemsAdderEnabled() {
        return isPluginEnabled("ItemsAdder");
    }

    public boolean isOraxenEnabled() {
        return isPluginEnabled("Oraxen");
    }

    public boolean isNexoEnabled() {
        return isPluginEnabled("Nexo");
    }

    public boolean isMythicMobsEnabled() {
        return isPluginEnabled("MythicMobs");
    }

    public boolean isMythicCrucibleEnabled() {
        return isPluginEnabled("MythicCrucible");
    }

    public boolean isModelEngineEnabled() {
        return isPluginEnabled("ModelEngine");
    }

    public boolean isExecutableItemsEnabled() {
        return isPluginEnabled("ExecutableItems");
    }

    public boolean isAdvancedItemsEnabled() {
        return isPluginEnabled("AdvancedItems");
    }

    public boolean isEcoItemsEnabled() {
        return isPluginEnabled("EcoItems");
    }
}
