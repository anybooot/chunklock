package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;

public class ModuleManager {

    private final ChunkLockPlugin plugin;

    public ModuleManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        plugin.getLogger().info("ModuleManager loaded.");
    }

    public boolean isEnabled(String module) {
        if (module == null || plugin.getConfigManager() == null || plugin.getConfigManager().getConfig() == null) {
            return true;
        }
        return plugin.getConfigManager().getConfig().getBoolean("modules." + module, true);
    }

    public void reload() {
    }
}
