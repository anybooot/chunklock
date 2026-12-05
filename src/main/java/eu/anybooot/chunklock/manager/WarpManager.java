package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import eu.anybooot.chunklock.database.DatabaseManager;
import eu.anybooot.chunklock.model.WarpData;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class WarpManager {

    private final ChunkLockPlugin plugin;
    private final DatabaseManager databaseManager;
    private final Map<String, WarpData> warps = new ConcurrentHashMap<>();
    private final Map<UUID, List<String>> playerWarps = new ConcurrentHashMap<>();

    public WarpManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
        this.databaseManager = plugin.getDatabaseManager();
    }

    public void load() {
        loadAllWarps();
        plugin.getLogger().info("WarpManager loaded.");
    }

    public void saveAll() {
        saveAllWarps();
    }

    public void reload() {
        warps.clear();
        playerWarps.clear();
        loadAllWarps();
    }

    private void loadAllWarps() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "SELECT name, owner_uuid, owner_name, world, x, y, z, yaw, pitch, is_public, created_at, icon FROM warps");
                ResultSet rs = ps.executeQuery();
                while (rs.next()) {
                    String name = rs.getString("name");
                    UUID ownerUuid = UUID.fromString(rs.getString("owner_uuid"));
                    String ownerName = rs.getString("owner_name");
                    String world = rs.getString("world");
                    double x = rs.getDouble("x");
                    double y = rs.getDouble("y");
                    double z = rs.getDouble("z");
                    float yaw = rs.getFloat("yaw");
                    float pitch = rs.getFloat("pitch");
                    boolean isPublic = rs.getBoolean("is_public");
                    long createdAt = rs.getLong("created_at");
                    String icon = rs.getString("icon");

                    WarpData warp = new WarpData(name, ownerUuid, ownerName, world, x, y, z, yaw, pitch, isPublic);
                    warp.setCreatedAt(createdAt);
                    warp.setIcon(icon);
                    warps.put(name, warp);
                    playerWarps.computeIfAbsent(ownerUuid, k -> new ArrayList<>()).add(name);
                }
                rs.close();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to load warps: " + e.getMessage());
            }
        });
    }

    private void saveAllWarps() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                String sql = "INSERT INTO warps (name, owner_uuid, owner_name, world, x, y, z, yaw, pitch, is_public, created_at, icon) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                        databaseManager.upsertTail(
                                "ON CONFLICT(owner_uuid, name) DO UPDATE SET owner_name = excluded.owner_name, world = excluded.world, " +
                                "x = excluded.x, y = excluded.y, z = excluded.z, yaw = excluded.yaw, pitch = excluded.pitch, " +
                                "is_public = excluded.is_public, created_at = excluded.created_at, icon = excluded.icon",
                                "ON DUPLICATE KEY UPDATE owner_name = VALUES(owner_name), world = VALUES(world), " +
                                "x = VALUES(x), y = VALUES(y), z = VALUES(z), yaw = VALUES(yaw), pitch = VALUES(pitch), " +
                                "is_public = VALUES(is_public), created_at = VALUES(created_at), icon = VALUES(icon)");
                PreparedStatement ps = conn.prepareStatement(sql);
                for (WarpData warp : warps.values()) {
                    ps.setString(1, warp.getName());
                    ps.setString(2, warp.getOwnerUuid().toString());
                    ps.setString(3, warp.getOwnerName());
                    ps.setString(4, warp.getWorld());
                    ps.setDouble(5, warp.getX());
                    ps.setDouble(6, warp.getY());
                    ps.setDouble(7, warp.getZ());
                    ps.setFloat(8, warp.getYaw());
                    ps.setFloat(9, warp.getPitch());
                    ps.setBoolean(10, warp.isPublic());
                    ps.setLong(11, warp.getCreatedAt());
                    ps.setString(12, warp.getIcon());
                    ps.addBatch();
                }
                ps.executeBatch();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to save warps: " + e.getMessage());
            }
        });
    }

    public WarpData getWarp(String name) {
        return warps.get(name);
    }

    public boolean hasWarp(String name) {
        return warps.containsKey(name);
    }

    public void createWarp(WarpData warp) {
        warps.put(warp.getName(), warp);
        playerWarps.computeIfAbsent(warp.getOwnerUuid(), k -> new ArrayList<>()).add(warp.getName());
    }

    public void deleteWarp(String name) {
        WarpData warp = warps.remove(name);
        if (warp != null) {
            List<String> list = playerWarps.get(warp.getOwnerUuid());
            if (list != null) list.remove(name);
            databaseManager.runAsync(() -> {
                try (Connection conn = databaseManager.getConnection();
                     PreparedStatement ps = conn.prepareStatement("DELETE FROM warps WHERE name = ? AND owner_uuid = ?")) {
                    ps.setString(1, name);
                    ps.setString(2, warp.getOwnerUuid().toString());
                    ps.executeUpdate();
                } catch (SQLException e) {
                    plugin.getLogger().warning("Failed to delete warp: " + e.getMessage());
                }
            });
        }
    }

    public List<WarpData> getPlayerWarps(UUID ownerUuid) {
        List<String> names = playerWarps.get(ownerUuid);
        if (names == null) return new ArrayList<>();
        List<WarpData> result = new ArrayList<>();
        for (String name : names) {
            WarpData w = warps.get(name);
            if (w != null) result.add(w);
        }
        return result;
    }

    public List<WarpData> getPublicWarps() {
        List<WarpData> result = new ArrayList<>();
        for (WarpData w : warps.values()) {
            if (w.isPublic()) result.add(w);
        }
        return result;
    }

    public void teleportToWarp(Player player, String warpName) {
        WarpData warp = warps.get(warpName);
        if (warp == null) return;
        World world = Bukkit.getWorld(warp.getWorld());
        if (world == null) return;
        Location loc = new Location(world, warp.getX(), warp.getY(), warp.getZ(), warp.getYaw(), warp.getPitch());
        player.teleport(loc);
    }

    public void createWarp(Player player, String name) {
        createWarp(player, name, false);
    }

    public void createWarp(Player player, String name, boolean isPublic) {
        Location loc = player.getLocation();
        WarpData warp = new WarpData(name, player.getUniqueId(), player.getName(),
            loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ(), loc.getYaw(), loc.getPitch(), isPublic);
        warp.setCreatedAt(System.currentTimeMillis());
        createWarp(warp);
        saveWarp(warp);
    }

    public void deleteWarp(String name, UUID ownerUuid) {
        WarpData warp = warps.get(name);
        if (warp != null && warp.getOwnerUuid().equals(ownerUuid)) {
            warps.remove(name);
            List<String> list = playerWarps.get(ownerUuid);
            if (list != null) list.remove(name);
            databaseManager.runAsync(() -> {
                try (Connection conn = databaseManager.getConnection()) {
                    PreparedStatement ps = conn.prepareStatement("DELETE FROM warps WHERE name = ? AND owner_uuid = ?");
                    ps.setString(1, name);
                    ps.setString(2, ownerUuid.toString());
                    ps.executeUpdate();
                    ps.close();
                } catch (SQLException e) {
                    plugin.getLogger().warning("Failed to delete warp: " + e.getMessage());
                }
            });
        }
    }

    public boolean renameWarp(String oldName, String newName, UUID ownerUuid) {
        if (oldName == null || newName == null || newName.isBlank()) return false;
        String cleanNew = newName.trim();
        if (warps.containsKey(cleanNew)) return false;
        WarpData warp = warps.get(oldName);
        if (warp == null || !warp.getOwnerUuid().equals(ownerUuid)) return false;

        warps.remove(oldName);
        warp.setName(cleanNew);
        warps.put(cleanNew, warp);
        List<String> list = playerWarps.get(ownerUuid);
        if (list != null) {
            list.remove(oldName);
            list.add(cleanNew);
        }
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement("UPDATE warps SET name = ? WHERE name = ? AND owner_uuid = ?")) {
                ps.setString(1, cleanNew);
                ps.setString(2, oldName);
                ps.setString(3, ownerUuid.toString());
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to rename warp: " + e.getMessage());
            }
        });
        return true;
    }

    public void saveWarp(WarpData warp) {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                String sql = "INSERT INTO warps (name, owner_uuid, owner_name, world, x, y, z, yaw, pitch, is_public, created_at, icon) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                        databaseManager.upsertTail(
                                "ON CONFLICT(owner_uuid, name) DO UPDATE SET owner_name = excluded.owner_name, world = excluded.world, " +
                                "x = excluded.x, y = excluded.y, z = excluded.z, yaw = excluded.yaw, pitch = excluded.pitch, " +
                                "is_public = excluded.is_public, created_at = excluded.created_at, icon = excluded.icon",
                                "ON DUPLICATE KEY UPDATE owner_name = VALUES(owner_name), world = VALUES(world), " +
                                "x = VALUES(x), y = VALUES(y), z = VALUES(z), yaw = VALUES(yaw), pitch = VALUES(pitch), " +
                                "is_public = VALUES(is_public), created_at = VALUES(created_at), icon = VALUES(icon)");
                PreparedStatement ps = conn.prepareStatement(sql);
                ps.setString(1, warp.getName());
                ps.setString(2, warp.getOwnerUuid().toString());
                ps.setString(3, warp.getOwnerName());
                ps.setString(4, warp.getWorld());
                ps.setDouble(5, warp.getX());
                ps.setDouble(6, warp.getY());
                ps.setDouble(7, warp.getZ());
                ps.setFloat(8, warp.getYaw());
                ps.setFloat(9, warp.getPitch());
                ps.setBoolean(10, warp.isPublic());
                ps.setLong(11, warp.getCreatedAt());
                ps.setString(12, warp.getIcon());
                ps.executeUpdate();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to save warp: " + e.getMessage());
            }
        });
    }
}
