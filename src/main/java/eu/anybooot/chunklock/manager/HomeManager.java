package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import eu.anybooot.chunklock.database.DatabaseManager;
import eu.anybooot.chunklock.model.HomeData;
import eu.anybooot.chunklock.model.UnlockedChunkData;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class HomeManager {

    private final ChunkLockPlugin plugin;
    private final DatabaseManager databaseManager;
    private final Map<UUID, HomeData> playerHomes = new ConcurrentHashMap<>();
    private final Map<String, HomeData> chunkHomes = new ConcurrentHashMap<>();

    public HomeManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
        this.databaseManager = plugin.getDatabaseManager();
    }

    public void load() {
        loadAllHomes();
        plugin.getLogger().info("HomeManager loaded.");
    }

    public void saveAll() {
        saveAllHomes();
    }

    public void reload() {
        playerHomes.clear();
        chunkHomes.clear();
        loadAllHomes();
    }

    public void checkInactivity() {
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, HomeData> entry : new HashMap<>(playerHomes).entrySet()) {
            HomeData home = entry.getValue();
            if (home != null && home.getLastSeen() > 0) {
                long inactiveDays = (now - home.getLastSeen()) / (1000L * 60 * 60 * 24);
                int limit = plugin.getConfigManager().getChunksConfig().getInt("inactivity.days-limit", 30);
                if (inactiveDays >= limit) {
                    Player player = Bukkit.getPlayer(entry.getKey());
                    if (player != null) {
                        plugin.getMessageUtil().sendMessage(player,
                            "<red>Home-ul tău a fost șters din cauza inactivității!</red>");
                    }
                    removeHome(entry.getKey());
                }
            }
        }
    }

    private void loadAllHomes() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "SELECT uuid, player_name, world, chunk_x, chunk_z, biome, created_at, last_seen, " +
                    "spawn_x, spawn_y, spawn_z, friend_limit, warp_limit, nether_access FROM homes");
                ResultSet rs = ps.executeQuery();
                while (rs.next()) {
                    UUID uuid = UUID.fromString(rs.getString("uuid"));
                    String playerName = rs.getString("player_name");
                    String world = rs.getString("world");
                    int chunkX = rs.getInt("chunk_x");
                    int chunkZ = rs.getInt("chunk_z");
                    String biome = rs.getString("biome");
                    long createdAt = rs.getLong("created_at");
                    long lastSeen = rs.getLong("last_seen");
                    double spawnX = rs.getDouble("spawn_x");
                    double spawnY = rs.getDouble("spawn_y");
                    double spawnZ = rs.getDouble("spawn_z");
                    int friendLimit = rs.getInt("friend_limit");
                    int warpLimit = rs.getInt("warp_limit");
                    boolean netherAccess = rs.getBoolean("nether_access");

                    HomeData home = new HomeData(uuid, playerName, world, chunkX, chunkZ, biome);
                    home.setCreatedAt(createdAt);
                    home.setLastSeen(lastSeen);
                    if (spawnX != 0 || spawnY != 0 || spawnZ != 0) {
                        home.setSpawnLocation(new Location(Bukkit.getWorld(world), spawnX, spawnY, spawnZ));
                    }
                    home.setFriendLimit(friendLimit);
                    home.setWarpLimit(warpLimit);
                    home.setNetherAccess(netherAccess);

                    playerHomes.put(uuid, home);
                    chunkHomes.put(world + ":" + chunkX + ":" + chunkZ, home);
                }
                rs.close();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to load homes: " + e.getMessage());
            }
        });
    }

    private void saveAllHomes() {
        String sql = "INSERT INTO homes (uuid, player_name, world, chunk_x, chunk_z, biome, created_at, last_seen, " +
                "spawn_x, spawn_y, spawn_z, friend_limit, warp_limit, nether_access) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                databaseManager.upsertTail(
                        "ON CONFLICT(uuid, player_name) DO UPDATE SET player_name = excluded.player_name, world = excluded.world, " +
                        "chunk_x = excluded.chunk_x, chunk_z = excluded.chunk_z, biome = excluded.biome, " +
                        "last_seen = excluded.last_seen, spawn_x = excluded.spawn_x, spawn_y = excluded.spawn_y, " +
                        "spawn_z = excluded.spawn_z, friend_limit = excluded.friend_limit, " +
                        "warp_limit = excluded.warp_limit, nether_access = excluded.nether_access",
                        "ON DUPLICATE KEY UPDATE player_name = VALUES(player_name), world = VALUES(world), " +
                        "chunk_x = VALUES(chunk_x), chunk_z = VALUES(chunk_z), biome = VALUES(biome), " +
                        "last_seen = VALUES(last_seen), spawn_x = VALUES(spawn_x), spawn_y = VALUES(spawn_y), " +
                        "spawn_z = VALUES(spawn_z), friend_limit = VALUES(friend_limit), " +
                        "warp_limit = VALUES(warp_limit), nether_access = VALUES(nether_access)");
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(sql);
                for (HomeData home : playerHomes.values()) {
                    ps.setString(1, home.getUuid().toString());
                    ps.setString(2, home.getPlayerName());
                    ps.setString(3, home.getWorld());
                    ps.setInt(4, home.getChunkX());
                    ps.setInt(5, home.getChunkZ());
                    ps.setString(6, home.getBiome());
                    ps.setLong(7, home.getCreatedAt());
                    ps.setLong(8, home.getLastSeen());
                    Location spawn = home.getSpawnLocation();
                    if (spawn != null) {
                        ps.setDouble(9, spawn.getX());
                        ps.setDouble(10, spawn.getY());
                        ps.setDouble(11, spawn.getZ());
                    } else {
                        ps.setDouble(9, 0);
                        ps.setDouble(10, 0);
                        ps.setDouble(11, 0);
                    }
                    ps.setInt(12, home.getFriendLimit());
                    ps.setInt(13, home.getWarpLimit());
                    ps.setBoolean(14, home.isNetherAccess());
                    ps.addBatch();
                }
                ps.executeBatch();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to save homes: " + e.getMessage());
            }
        });
    }

    public HomeData getHome(UUID uuid) {
        return playerHomes.get(uuid);
    }

    public HomeData getHomeAt(String world, int chunkX, int chunkZ) {
        return chunkHomes.get(world + ":" + chunkX + ":" + chunkZ);
    }

    public boolean hasHome(UUID uuid) {
        return playerHomes.containsKey(uuid);
    }

    public java.util.Collection<HomeData> getAllHomes() {
        return java.util.Collections.unmodifiableCollection(playerHomes.values());
    }

    public void createHome(HomeData home) {
        playerHomes.put(home.getUuid(), home);
        chunkHomes.put(home.getWorld() + ":" + home.getChunkX() + ":" + home.getChunkZ(), home);
        saveAllHomes();
    }

    public void removeHome(UUID uuid) {
        HomeData home = playerHomes.remove(uuid);
        if (home != null) {
            chunkHomes.remove(home.getWorld() + ":" + home.getChunkX() + ":" + home.getChunkZ());
            databaseManager.runAsync(() -> {
                try (Connection conn = databaseManager.getConnection()) {
                    PreparedStatement ps = conn.prepareStatement("DELETE FROM homes WHERE uuid = ?");
                    ps.setString(1, uuid.toString());
                    ps.executeUpdate();
                    ps.close();
                } catch (SQLException e) {
                    plugin.getLogger().warning("Failed to remove home: " + e.getMessage());
                }
            });
        }
    }

    public void updateLastSeen(UUID uuid) {
        HomeData home = playerHomes.get(uuid);
        if (home != null) {
            home.setLastSeen(System.currentTimeMillis());
        }
    }

    public Location getResolvedSpawnLocation(HomeData home) {
        if (home == null) return null;
        World world = Bukkit.getWorld(home.getWorld());
        if (world == null) return null;
        Location spawn = home.getSpawnLocation();
        if (spawn != null) {
            Location resolved = spawn.clone();
            if (resolved.getWorld() == null) {
                resolved.setWorld(world);
            }
            return resolved;
        }
        int cx = (home.getChunkX() << 4) + 8;
        int cz = (home.getChunkZ() << 4) + 8;
        int y = world.getHighestBlockYAt(cx, cz) + 1;
        return new Location(world, cx + 0.5, y, cz + 0.5);
    }

    public void teleportToHome(Player player) {
        HomeData home = playerHomes.get(player.getUniqueId());
        if (home == null) {
            plugin.getMessageUtil().sendMessage(player, "<red>You don't have a chunk!</red>");
            return;
        }
        Location spawn = getResolvedSpawnLocation(home);
        if (spawn == null) {
            plugin.getMessageUtil().sendMessage(player, "<red>Chunk world not found!</red>");
            return;
        }
        player.teleport(spawn);
        plugin.getMessageUtil().sendMessage(player, "<green>Teleported to your chunk!</green>");
    }

    public void setHomeSpawn(Player player) {
        HomeData home = playerHomes.get(player.getUniqueId());
        if (home == null) {
            plugin.getMessageUtil().sendMessage(player, "<red>You don't have a chunk!</red>");
            return;
        }
        Location loc = player.getLocation();
        UUID owner = plugin.getChunkManager().getChunkOwner(loc.getWorld(), loc.getChunk().getX(), loc.getChunk().getZ());
        if (!player.getUniqueId().equals(owner)) {
            plugin.getMessageUtil().sendMessage(player, "<red>You can only set chunk spawn inside your own unlocked chunks!</red>");
            return;
        }
        home.setSpawnLocation(loc);
        saveAllHomes();
        plugin.getMessageUtil().sendMessage(player, "<green>Chunk spawn set to your current location!</green>");
    }

    public void deleteChunkAndHome(Player player) {
        UUID uuid = player.getUniqueId();
        HomeData home = playerHomes.get(uuid);
        if (home == null) {
            plugin.getMessageUtil().sendMessage(player, "<red>You don't have a chunk!</red>");
            return;
        }

        String spawnWorldName = plugin.getConfigManager().getConfig().getString("worlds.delete-spawn-world", "world");
        World spawnWorld = Bukkit.getWorld(spawnWorldName);
        if (spawnWorld == null && !Bukkit.getWorlds().isEmpty()) {
            spawnWorld = Bukkit.getWorlds().get(0);
        }
        Location targetSpawn = spawnWorld != null ? spawnWorld.getSpawnLocation() : null;

        List<UnlockedChunkData> ownedChunks = new ArrayList<>(plugin.getChunkManager().getPlayerChunks(uuid));
        Set<String> chunkKeys = new HashSet<>();
        for (UnlockedChunkData c : ownedChunks) {
            chunkKeys.add(c.getWorld() + ":" + c.getChunkX() + ":" + c.getChunkZ());
        }
        String baseKey = home.getWorld() + ":" + home.getChunkX() + ":" + home.getChunkZ();
        if (chunkKeys.add(baseKey)) {
            ownedChunks.add(new UnlockedChunkData(0, uuid, home.getWorld(), home.getChunkX(), home.getChunkZ(), 0, 0));
        }

        // Teleport owner and any players currently inside those chunks to target spawn world
        if (targetSpawn != null) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                Chunk pChunk = online.getLocation().getChunk();
                String pKey = online.getWorld().getName() + ":" + pChunk.getX() + ":" + pChunk.getZ();
                if (online.getUniqueId().equals(uuid) || chunkKeys.contains(pKey)) {
                    online.teleport(targetSpawn);
                }
            }
        }

        // Remove data from managers & DB
        plugin.getChunkManager().removeAllPlayerChunks(uuid);
        removeHome(uuid);
        if (plugin.getBorderManager() != null) {
            plugin.getBorderManager().removeAllDisplaysForPlayer(uuid);
        }

        // Group chunks by world and regenerate them back to original terrain
        Map<String, List<int[]>> byWorld = new HashMap<>();
        for (UnlockedChunkData c : ownedChunks) {
            byWorld.computeIfAbsent(c.getWorld(), k -> new ArrayList<>()).add(new int[]{c.getChunkX(), c.getChunkZ()});
        }
        for (Map.Entry<String, List<int[]>> entry : byWorld.entrySet()) {
            World world = Bukkit.getWorld(entry.getKey());
            if (world != null) {
                regenerateChunksFromSeed(world, entry.getValue());
            }
        }

        plugin.getMessageUtil().sendMessage(player, "<green>Your chunk has been deleted and reset!</green>");
    }

    private void regenerateChunksFromSeed(World world, List<int[]> coords) {
        if (coords.isEmpty()) return;
        String tempName = world.getName() + "_regen_tmp_" + System.currentTimeMillis();
        WorldCreator creator = new WorldCreator(tempName);
        creator.seed(world.getSeed());
        creator.environment(world.getEnvironment());
        creator.generateStructures(world.canGenerateStructures());
        if (world.getGenerator() != null) {
            creator.generator(world.getGenerator());
        }
        World tempWorld = Bukkit.createWorld(creator);
        if (tempWorld == null) return;

        try {
            int minY = world.getMinHeight();
            int maxY = world.getMaxHeight();
            for (int[] xz : coords) {
                int cx = xz[0];
                int cz = xz[1];
                Chunk targetChunk = world.getChunkAt(cx, cz);
                for (Entity entity : targetChunk.getEntities()) {
                    if (!(entity instanceof Player)) {
                        entity.remove();
                    }
                }
                ChunkSnapshot snap = tempWorld.getChunkAt(cx, cz).getChunkSnapshot(false, false, false);
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        for (int y = minY; y < maxY; y++) {
                            Block targetBlock = targetChunk.getBlock(x, y, z);
                            BlockData origData = snap.getBlockData(x, y, z);
                            if (!targetBlock.getBlockData().equals(origData)) {
                                targetBlock.setBlockData(origData, false);
                            }
                        }
                    }
                }
            }
        } finally {
            File folder = tempWorld.getWorldFolder();
            Bukkit.unloadWorld(tempWorld, false);
            deleteDirectory(folder);
        }
    }

    private void deleteDirectory(File dir) {
        if (dir == null || !dir.exists()) return;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isDirectory()) {
                    deleteDirectory(f);
                } else {
                    f.delete();
                }
            }
        }
        dir.delete();
    }

    public void showHomeInfo(Player player) {
        HomeData home = playerHomes.get(player.getUniqueId());
        if (home == null) {
            plugin.getMessageUtil().sendMessage(player, "<red>You don't have a home!</red>");
            return;
        }
        plugin.getMessageUtil().sendMessage(player, "<gradient:#00ff88:#00ccff>=== Home Info ===</gradient>");
        plugin.getMessageUtil().sendMessage(player, "<yellow>Biome: <green>" + home.getBiome() + "</green></yellow>");
        plugin.getMessageUtil().sendMessage(player, "<yellow>World: <green>" + home.getWorld() + "</green></yellow>");
        plugin.getMessageUtil().sendMessage(player, "<yellow>Chunk: <green>" + home.getChunkX() + ", " + home.getChunkZ() + "</green></yellow>");
        plugin.getMessageUtil().sendMessage(player, "<yellow>Friend Limit: <green>" + home.getFriendLimit() + "</green></yellow>");
        plugin.getMessageUtil().sendMessage(player, "<yellow>Warp Limit: <green>" + home.getWarpLimit() + "</green></yellow>");
        plugin.getMessageUtil().sendMessage(player, "<yellow>Nether Access: <green>" + (home.isNetherAccess() ? "Yes" : "No") + "</green></yellow>");
    }

    public void listHomes(Player player) {
        plugin.getMessageUtil().sendMessage(player, "<gradient:#00ff88:#00ccff>=== Homes List ===</gradient>");
        for (HomeData home : playerHomes.values()) {
            plugin.getMessageUtil().sendMessage(player, "<yellow>- <green>" + home.getPlayerName() + "</green> (" + home.getWorld() + ": " + home.getChunkX() + ", " + home.getChunkZ() + ")</yellow>");
        }
    }

    public void setGlobalSpawn(Location location) {
        // Store global spawn in config
        plugin.getConfig().set("global-spawn.world", location.getWorld().getName());
        plugin.getConfig().set("global-spawn.x", location.getX());
        plugin.getConfig().set("global-spawn.y", location.getY());
        plugin.getConfig().set("global-spawn.z", location.getZ());
        plugin.getConfig().set("global-spawn.yaw", location.getYaw());
        plugin.getConfig().set("global-spawn.pitch", location.getPitch());
        plugin.saveConfig();
    }
}
