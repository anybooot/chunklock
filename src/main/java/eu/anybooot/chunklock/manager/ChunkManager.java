package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import eu.anybooot.chunklock.database.DatabaseManager;
import eu.anybooot.chunklock.model.UnlockedChunkData;
import org.bukkit.Bukkit;
import org.bukkit.World;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class ChunkManager {

    private final ChunkLockPlugin plugin;
    private final DatabaseManager databaseManager;
    private final Map<String, UnlockedChunkData> unlockedChunks = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> chunkCounts = new ConcurrentHashMap<>();

    public ChunkManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
        this.databaseManager = plugin.getDatabaseManager();
    }

    public void load() {
        loadAllUnlockedChunks();
        plugin.getLogger().info("ChunkManager loaded.");
    }

    public void saveAll() {
        saveAllUnlockedChunks();
    }

    public void reload() {
        unlockedChunks.clear();
        chunkCounts.clear();
        loadAllUnlockedChunks();
    }

    private void loadAllUnlockedChunks() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "SELECT id, player_uuid, world, chunk_x, chunk_z, unlocked_at, cost FROM unlocked_chunks");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    UUID uuid = UUID.fromString(rs.getString("player_uuid"));
                    String world = rs.getString("world");
                    int cx = rs.getInt("chunk_x");
                    int cz = rs.getInt("chunk_z");
                    long unlockedAt = rs.getLong("unlocked_at");
                    int cost = rs.getInt("cost");

                    UnlockedChunkData data = new UnlockedChunkData(rs.getInt("id"), uuid, world, cx, cz, unlockedAt, cost);
                    unlockedChunks.put(key(world, cx, cz), data);
                    chunkCounts.merge(uuid, 1, Integer::sum);
                }
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to load unlocked chunks: " + e.getMessage());
            }
        });
    }

    private void saveAllUnlockedChunks() {
        if (unlockedChunks.isEmpty()) return;
        String sql = "INSERT INTO unlocked_chunks (player_uuid, world, chunk_x, chunk_z, unlocked_at, cost) VALUES (?, ?, ?, ?, ?, ?) "
                + databaseManager.upsertTail(
                "ON CONFLICT(world, chunk_x, chunk_z) DO UPDATE SET cost = excluded.cost",
                "ON DUPLICATE KEY UPDATE cost = VALUES(cost)");
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                for (UnlockedChunkData data : unlockedChunks.values()) {
                    ps.setString(1, data.getUuid().toString());
                    ps.setString(2, data.getWorld());
                    ps.setInt(3, data.getChunkX());
                    ps.setInt(4, data.getChunkZ());
                    ps.setLong(5, data.getUnlockedAt());
                    ps.setInt(6, data.getCost());
                    ps.addBatch();
                }
                ps.executeBatch();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to save unlocked chunks: " + e.getMessage());
            }
        });
    }

    public static String key(String world, int chunkX, int chunkZ) {
        return world + ":" + chunkX + ":" + chunkZ;
    }

    public boolean isUnlocked(World world, int chunkX, int chunkZ) {
        return world != null && isUnlocked(world.getName(), chunkX, chunkZ);
    }

    public boolean isUnlocked(String worldName, int chunkX, int chunkZ) {
        return worldName != null && unlockedChunks.containsKey(key(worldName, chunkX, chunkZ));
    }

    public UnlockedChunkData getUnlockedChunk(World world, int chunkX, int chunkZ) {
        if (world == null) return null;
        return unlockedChunks.get(key(world.getName(), chunkX, chunkZ));
    }

    public UnlockedChunkData getUnlockedChunk(String worldName, int chunkX, int chunkZ) {
        return unlockedChunks.get(key(worldName, chunkX, chunkZ));
    }

    public UUID getChunkOwner(World world, int chunkX, int chunkZ) {
        UnlockedChunkData data = getUnlockedChunk(world, chunkX, chunkZ);
        return data != null ? data.getUuid() : null;
    }

    public UUID getAdjacentOwner(World world, int chunkX, int chunkZ) {
        if (world == null) return null;
        String w = world.getName();
        int[][] cardinal = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : cardinal) {
            UnlockedChunkData adj = getUnlockedChunk(w, chunkX + d[0], chunkZ + d[1]);
            if (adj != null) return adj.getUuid();
        }
        boolean allowDiagonal = plugin.getConfigManager().getChunksConfig().getBoolean("unlock.allow-diagonal", true);
        if (allowDiagonal) {
            int minForDiag = plugin.getConfigManager().getChunksConfig().getInt("unlock.min-for-diagonal", 4);
            int[][] diag = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
            for (int[] d : diag) {
                UnlockedChunkData adj = getUnlockedChunk(w, chunkX + d[0], chunkZ + d[1]);
                if (adj != null && getUnlockedCount(adj.getUuid()) >= minForDiag) {
                    return adj.getUuid();
                }
            }
        }
        return null;
    }

    public void unlockChunk(UUID playerUuid, String world, int chunkX, int chunkZ, int cost) {
        String k = key(world, chunkX, chunkZ);
        long now = System.currentTimeMillis();
        boolean isNew = !unlockedChunks.containsKey(k);
        UnlockedChunkData data = new UnlockedChunkData(0, playerUuid, world, chunkX, chunkZ, now, cost);
        unlockedChunks.put(k, data);
        if (isNew) {
            chunkCounts.merge(playerUuid, 1, Integer::sum);
        }

        String sql = "INSERT INTO unlocked_chunks (player_uuid, world, chunk_x, chunk_z, unlocked_at, cost) VALUES (?, ?, ?, ?, ?, ?) "
                + databaseManager.upsertTail(
                "ON CONFLICT(world, chunk_x, chunk_z) DO UPDATE SET cost = excluded.cost",
                "ON DUPLICATE KEY UPDATE cost = VALUES(cost)");
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, playerUuid.toString());
                ps.setString(2, world);
                ps.setInt(3, chunkX);
                ps.setInt(4, chunkZ);
                ps.setLong(5, now);
                ps.setInt(6, cost);
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to persist unlocked chunk: " + e.getMessage());
            }
        });
    }

    public void lockChunk(World world, int chunkX, int chunkZ) {
        if (world == null) return;
        String k = key(world.getName(), chunkX, chunkZ);
        UnlockedChunkData data = unlockedChunks.remove(k);
        if (data != null) {
            chunkCounts.computeIfPresent(data.getUuid(), (u, count) -> Math.max(0, count - 1));
        }
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "DELETE FROM unlocked_chunks WHERE world = ? AND chunk_x = ? AND chunk_z = ?")) {
                ps.setString(1, world.getName());
                ps.setInt(2, chunkX);
                ps.setInt(3, chunkZ);
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to delete locked chunk: " + e.getMessage());
            }
        });
    }

    public int getUnlockedCount(UUID playerUuid) {
        return chunkCounts.getOrDefault(playerUuid, 0);
    }

    public java.util.List<UnlockedChunkData> getPlayerChunks(UUID playerUuid) {
        java.util.List<UnlockedChunkData> list = new java.util.ArrayList<>();
        for (UnlockedChunkData data : unlockedChunks.values()) {
            if (data.getUuid().equals(playerUuid)) {
                list.add(data);
            }
        }
        return list;
    }

    public void removeAllPlayerChunks(UUID playerUuid) {
        unlockedChunks.entrySet().removeIf(e -> e.getValue().getUuid().equals(playerUuid));
        chunkCounts.remove(playerUuid);
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement("DELETE FROM unlocked_chunks WHERE player_uuid = ?")) {
                ps.setString(1, playerUuid.toString());
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to remove player chunks: " + e.getMessage());
            }
        });
    }

    public int getChunkLimit(UUID playerUuid) {
        var player = Bukkit.getPlayer(playerUuid);
        if (player != null && player.hasPermission("chunklock.limit.unlimited")) {
            return Integer.MAX_VALUE;
        }
        var limitsSec = plugin.getConfigManager().getChunksConfig().getConfigurationSection("limits");
        int best = plugin.getConfigManager().getChunksConfig().getInt("limits.default", 0);
        if (player != null && limitsSec != null) {
            for (String key : limitsSec.getKeys(false)) {
                if (player.hasPermission("chunklock.limit." + key)) {
                    int val = limitsSec.getInt(key, best);
                    if (val <= 0) return Integer.MAX_VALUE;
                    best = Math.max(best, val);
                }
            }
        }
        if (best <= 0) {
            return Integer.MAX_VALUE;
        }
        int upgradeBonus = plugin.getUpgradeManager().getLevel(playerUuid, "chunk_limit") * 4;
        return best + upgradeBonus;
    }

    public int getMaxRadiusPerSide(UUID ownerUuid) {
        var player = Bukkit.getPlayer(ownerUuid);
        if (player != null && (player.hasPermission("chunklock.limit.unlimited") || player.hasPermission("chunklock.bypass"))) {
            return 0;
        }
        int fromConfig = plugin.getConfigManager().getConfig().getInt("chunk-unlock.max-chunks-per-side", -1);
        if (fromConfig >= 0) {
            return fromConfig;
        }
        return plugin.getConfigManager().getChunksConfig().getInt("unlock.max-chunks-per-side", 25);
    }

    public boolean isWithinRadiusLimit(UUID ownerUuid, int chunkX, int chunkZ) {
        int maxRadius = getMaxRadiusPerSide(ownerUuid);
        if (maxRadius <= 0) return true;
        var home = plugin.getHomeManager().getHome(ownerUuid);
        if (home == null) return true;
        return Math.abs(chunkX - home.getChunkX()) <= maxRadius
                && Math.abs(chunkZ - home.getChunkZ()) <= maxRadius;
    }

    public boolean canCreateHome(UUID playerUuid) {
        return !plugin.getHomeManager().hasHome(playerUuid);
    }
}
