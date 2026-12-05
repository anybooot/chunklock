package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public class BiomeResearchManager {

    private final ChunkLockPlugin plugin;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Map<Biome, Location> cachedBiomeLocations = new ConcurrentHashMap<>();
    private BukkitTask researchTask;

    public BiomeResearchManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        plugin.getLogger().info("BiomeResearchManager loaded.");
    }

    public void reload() {
        cachedBiomeLocations.clear();
    }

    public void shutdown() {
        stopResearch();
    }

    public void startResearch(int radiusChunks) {
        if (running.getAndSet(true)) {
            return;
        }
        World world = plugin.getWorldManager() != null ? plugin.getWorldManager().getOverworld() : null;
        if (world == null) {
            running.set(false);
            return;
        }
        final int maxRadius = Math.max(10, radiusChunks);
        final int step = 16;
        final int[] ring = {0};

        researchTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!running.get() || ring[0] > maxRadius) {
                stopResearch();
                return;
            }
            int r = ring[0];
            for (int cx = -r; cx <= r; cx += step) {
                for (int cz = -r; cz <= r; cz += step) {
                    if (Math.abs(cx) != r && Math.abs(cz) != r) continue;
                    int bx = (cx << 4) + 8;
                    int bz = (cz << 4) + 8;
                    Biome biome = world.getBiome(bx, 64, bz);
                    cachedBiomeLocations.putIfAbsent(biome, new Location(world, bx, 64, bz));
                }
            }
            ring[0] += step;
        }, 1L, 2L);

        plugin.getLogger().info("Biome research started with radius: " + maxRadius + " chunks.");
    }

    public void stopResearch() {
        running.set(false);
        if (researchTask != null) {
            researchTask.cancel();
            researchTask = null;
        }
        plugin.getLogger().info("Biome research stopped (" + cachedBiomeLocations.size() + " biomes cached).");
    }

    public boolean isRunning() {
        return running.get();
    }

    public Location getCachedLocation(Biome biome) {
        return cachedBiomeLocations.get(biome);
    }
}
