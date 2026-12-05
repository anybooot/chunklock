package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import eu.anybooot.chunklock.model.HomeData;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class HomeCreationManager {

    private final ChunkLockPlugin plugin;
    private final Map<UUID, BukkitRunnable> activeSearches = new ConcurrentHashMap<>();

    public HomeCreationManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        plugin.getLogger().info("HomeCreationManager loaded.");
    }

    public void reload() {
        activeSearches.values().forEach(BukkitRunnable::cancel);
        activeSearches.clear();
    }

    public void startSearch(UUID playerUuid, String biomeName) {
        if (activeSearches.containsKey(playerUuid)) {
            return;
        }

        Player player = Bukkit.getPlayer(playerUuid);
        if (player == null) return;

        if (!plugin.getChunkManager().canCreateHome(playerUuid)) {
            plugin.getMessageUtil().sendLang(player, "already-have-home");
            return;
        }

        World world = plugin.getWorldManager().getOverworld();
        if (world == null) {
            plugin.getMessageUtil().sendMessage(player, "<red>ChunkLock world is not loaded!</red>");
            return;
        }

        Biome targetBiome = parseBiome(biomeName);
        int minDistanceChunks = plugin.getConfigManager().getConfig().getInt("home-creation.min-distance-chunks", 10);
        int maxRadiusChunks = plugin.getConfigManager().getConfig().getInt("home-creation.max-search-radius-chunks", 500);

        // If BiomeResearchManager already cached a free location for this biome, check it first
        Location cached = plugin.getBiomeResearchManager().getCachedLocation(targetBiome);
        if (cached != null && isChunkFreeForHome(world, cached.getChunk().getX(), cached.getChunk().getZ(), minDistanceChunks)) {
            createHomeAt(player, world, cached.getChunk().getX(), cached.getChunk().getZ(), targetBiome.name());
            return;
        }

        // Incremental sync spiral search (4 chunks per tick so TPS stays 20)
        BukkitRunnable searchTask = new BukkitRunnable() {
            int radius = 0;
            int angleStep = 0;
            int checks = 0;
            final int maxChecks = Math.min(2000, maxRadiusChunks * 4);

            @Override
            public void run() {
                Player p = Bukkit.getPlayer(playerUuid);
                if (p == null || !p.isOnline()) {
                    activeSearches.remove(playerUuid);
                    cancel();
                    return;
                }

                for (int i = 0; i < 4; i++) {
                    if (checks++ > maxChecks || radius > maxRadiusChunks) {
                        activeSearches.remove(playerUuid);
                        cancel();
                        plugin.getMessageUtil().sendLang(p, "create-failed",
                                Map.of("reason", "Could not find biome " + targetBiome.name() + " within radius."));
                        return;
                    }

                    double angle = angleStep * 0.5;
                    int cx = (int) Math.round(radius * Math.cos(angle));
                    int cz = (int) Math.round(radius * Math.sin(angle));
                    angleStep++;
                    if (angleStep >= 12) {
                        angleStep = 0;
                        radius += Math.max(4, minDistanceChunks);
                    }

                    int bx = (cx << 4) + 8;
                    int bz = (cz << 4) + 8;
                    Biome found = world.getBiome(bx, 64, bz);
                    if (found == targetBiome && isChunkFreeForHome(world, cx, cz, minDistanceChunks)) {
                        activeSearches.remove(playerUuid);
                        cancel();
                        createHomeAt(p, world, cx, cz, targetBiome.name());
                        return;
                    }
                }
            }
        };

        activeSearches.put(playerUuid, searchTask);
        searchTask.runTaskTimer(plugin, 1L, 1L);
    }

    private boolean isChunkFreeForHome(World world, int cx, int cz, int minDistanceChunks) {
        if (plugin.getChunkManager().isUnlocked(world, cx, cz)) {
            return false;
        }
        for (HomeData home : plugin.getHomeManager().getAllHomes()) {
            if (!home.getWorld().equals(world.getName())) continue;
            int dx = Math.abs(home.getChunkX() - cx);
            int dz = Math.abs(home.getChunkZ() - cz);
            if (dx < minDistanceChunks && dz < minDistanceChunks) {
                return false;
            }
        }
        return true;
    }

    private void createHomeAt(Player player, World world, int cx, int cz, String biomeName) {
        UUID uuid = player.getUniqueId();
        int bx = (cx << 4) + 8;
        int bz = (cz << 4) + 8;
        Chunk chunk = world.getChunkAt(cx, cz);
        chunk.load(true);
        int by = world.getHighestBlockYAt(bx, bz) + 1;

        Location spawnLoc = new Location(world, bx + 0.5, by, bz + 0.5);
        HomeData home = new HomeData(uuid, player.getName(), world.getName(), cx, cz, biomeName);
        home.setSpawnLocation(spawnLoc);
        plugin.getHomeManager().createHome(home);
        plugin.getChunkManager().unlockChunk(uuid, world.getName(), cx, cz, 0);

        int startingPoints = plugin.getConfigManager().getConfig().getInt("home-creation.starting-points", 100);
        if (startingPoints > 0) {
            plugin.getPlayerPointsManager().addPoints(uuid, startingPoints);
        }

        player.teleport(spawnLoc);
        plugin.getBorderManager().refreshBordersForPlayer(player);
        plugin.getMessageUtil().sendLang(player, "home-created", Map.of("points", String.valueOf(startingPoints)));
    }

    private Biome parseBiome(String name) {
        if (name == null || name.isEmpty()) return Biome.PLAINS;
        try {
            return Biome.valueOf(name.toUpperCase());
        } catch (IllegalArgumentException e) {
            return Biome.PLAINS;
        }
    }

    public boolean isSearching(UUID playerUuid) {
        return activeSearches.containsKey(playerUuid);
    }

    public void cancelSearch(UUID playerUuid) {
        BukkitRunnable task = activeSearches.remove(playerUuid);
        if (task != null) {
            task.cancel();
        }
    }

    public void completeSearch(UUID playerUuid) {
        cancelSearch(playerUuid);
    }
}
