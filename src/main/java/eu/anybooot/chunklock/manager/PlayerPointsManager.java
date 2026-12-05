package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import eu.anybooot.chunklock.database.DatabaseManager;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class PlayerPointsManager {

    private final ChunkLockPlugin plugin;
    private final DatabaseManager databaseManager;
    private final Map<UUID, Integer> playerPoints = new ConcurrentHashMap<>();

    public PlayerPointsManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
        this.databaseManager = plugin.getDatabaseManager();
    }

    public void load() {
        loadAllPoints();
        plugin.getLogger().info("PlayerPointsManager loaded.");
    }

    public void saveAll() {
        saveAllPoints();
    }

    public void reload() {
        playerPoints.clear();
        loadAllPoints();
    }

    private void loadAllPoints() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "SELECT player_uuid, points FROM player_points");
                ResultSet rs = ps.executeQuery();
                while (rs.next()) {
                    UUID uuid = UUID.fromString(rs.getString("player_uuid"));
                    int points = rs.getInt("points");
                    playerPoints.put(uuid, points);
                }
                rs.close();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to load player points: " + e.getMessage());
            }
        });
    }

    private void saveAllPoints() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO player_points (player_uuid, points) VALUES (?, ?) " +
                    "ON CONFLICT(player_uuid) DO UPDATE SET points = excluded.points");
                for (Map.Entry<UUID, Integer> entry : playerPoints.entrySet()) {
                    ps.setString(1, entry.getKey().toString());
                    ps.setInt(2, entry.getValue());
                    ps.addBatch();
                }
                ps.executeBatch();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to save player points: " + e.getMessage());
            }
        });
    }

    public int getPoints(UUID uuid) {
        return playerPoints.getOrDefault(uuid, 0);
    }

    public void setPoints(UUID uuid, int points) {
        playerPoints.put(uuid, points);
    }

    public void addPoints(UUID uuid, int amount) {
        int current = getPoints(uuid);
        setPoints(uuid, current + amount);
    }

    public void removePoints(UUID uuid, int amount) {
        int current = getPoints(uuid);
        setPoints(uuid, Math.max(0, current - amount));
    }

    public boolean hasPoints(UUID uuid, int amount) {
        return getPoints(uuid) >= amount;
    }

    public void sendPoints(UUID fromUuid, String toName, long amount) {
        Player to = Bukkit.getPlayer(toName);
        if (to == null) {
            plugin.getLogger().warning("Player not found: " + toName);
            return;
        }
        if (!hasPoints(fromUuid, (int) amount)) {
            plugin.getLogger().warning("Insufficient points for " + fromUuid);
            return;
        }
        removePoints(fromUuid, (int) amount);
        addPoints(to.getUniqueId(), (int) amount);
    }
}
