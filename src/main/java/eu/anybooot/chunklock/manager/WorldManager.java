package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.World.Environment;
import org.bukkit.configuration.file.FileConfiguration;

public class WorldManager {

    private final ChunkLockPlugin plugin;
    private World overworld;
    private World netherWorld;
    private boolean netherEnabled;

    public WorldManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        loadWorlds();
    }

    public void loadWorlds() {
        FileConfiguration config = plugin.getConfigManager().getConfig();

        String overworldName = config.getString("worlds.main-world",
                config.getString("worlds.overworld", "ChunkLock-world"));
        this.overworld = Bukkit.getWorld(overworldName);
        if (this.overworld == null) {
            this.overworld = Bukkit.createWorld(new WorldCreator(overworldName));
            plugin.getLogger().info("Created overworld: " + overworldName);
        }

        this.netherEnabled = config.getBoolean("modules.nether", true);
        if (this.netherEnabled) {
            String netherName = config.getString("worlds.nether-world",
                    config.getString("nether.name", "ChunkLock-nether"));
            this.netherWorld = Bukkit.getWorld(netherName);
            if (this.netherWorld == null) {
                FileConfiguration netherConfig = plugin.getConfigManager().getConfig();
                WorldCreator creator = new WorldCreator(netherName);
                creator.environment(Environment.NETHER);
                String seed = netherConfig.getString("nether.seed", "");
                if (!seed.isEmpty()) {
                    try {
                        creator.seed(Long.parseLong(seed));
                    } catch (NumberFormatException ignored) {
                    }
                }
                // WorldCreator.difficulty() not available in Paper 1.20.4 API
                boolean generateStructures = netherConfig.getBoolean("nether.generate-structures", true);
                creator.generateStructures(generateStructures);
                this.netherWorld = Bukkit.createWorld(creator);
                plugin.getLogger().info("Created nether world: " + netherName);
            }
        }
    }

    public World getOverworld() {
        return overworld;
    }

    public World getNetherWorld() {
        return netherWorld;
    }

    public boolean isNetherEnabled() {
        return netherEnabled;
    }

    public boolean isChunkLockWorld(World world) {
        if (world == null) return false;
        if (world.equals(overworld) || world.equals(netherWorld)) {
            return true;
        }
        FileConfiguration config = plugin.getConfigManager().getConfig();
        String main = config.getString("worlds.main-world",
                config.getString("worlds.overworld", "ChunkLock-world"));
        String nether = config.getString("worlds.nether-world",
                config.getString("nether.name", "ChunkLock-nether"));
        return world.getName().equals(main) || world.getName().equals(nether);
    }

    public void reload() {
        loadWorlds();
    }
}
