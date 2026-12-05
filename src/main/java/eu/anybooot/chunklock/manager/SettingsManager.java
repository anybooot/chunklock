package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import eu.anybooot.chunklock.database.DatabaseManager;
import org.bukkit.Chunk;
import org.bukkit.World;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class SettingsManager {

    private final ChunkLockPlugin plugin;
    private final DatabaseManager databaseManager;
    private final Map<String, Map<String, Object>> chunkSettings = new ConcurrentHashMap<>();

    public SettingsManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
        this.databaseManager = plugin.getDatabaseManager();
    }

    public void load() {
        loadAllSettings();
        plugin.getLogger().info("SettingsManager loaded.");
    }

    public void saveAll() {
        saveAllSettings();
    }

    public void reload() {
        chunkSettings.clear();
        loadAllSettings();
    }

    private void loadAllSettings() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "SELECT world, chunk_x, chunk_z, setting_key, setting_value FROM chunk_settings");
                ResultSet rs = ps.executeQuery();
                while (rs.next()) {
                    String world = rs.getString("world");
                    int cx = rs.getInt("chunk_x");
                    int cz = rs.getInt("chunk_z");
                    String key = rs.getString("setting_key");
                    String value = rs.getString("setting_value");
                    String chunkKey = world + ":" + cx + ":" + cz;
                    chunkSettings.computeIfAbsent(chunkKey, k -> new HashMap<>()).put(key, value);
                }
                rs.close();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to load chunk settings: " + e.getMessage());
            }
        });
    }

    private void saveAllSettings() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO chunk_settings (world, chunk_x, chunk_z, setting_key, setting_value) " +
                    "VALUES (?, ?, ?, ?, ?) ON CONFLICT(world, chunk_x, chunk_z, setting_key) DO UPDATE SET setting_value = excluded.setting_value");
                for (Map.Entry<String, Map<String, Object>> entry : chunkSettings.entrySet()) {
                    String[] parts = entry.getKey().split(":");
                    String world = parts[0];
                    int cx = Integer.parseInt(parts[1]);
                    int cz = Integer.parseInt(parts[2]);
                    for (Map.Entry<String, Object> setting : entry.getValue().entrySet()) {
                        ps.setString(1, world);
                        ps.setInt(2, cx);
                        ps.setInt(3, cz);
                        ps.setString(4, setting.getKey());
                        ps.setString(5, String.valueOf(setting.getValue()));
                        ps.addBatch();
                    }
                }
                ps.executeBatch();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to save chunk settings: " + e.getMessage());
            }
        });
    }

    public Map<String, Object> getSettings(World world, int chunkX, int chunkZ) {
        String key = world.getName() + ":" + chunkX + ":" + chunkZ;
        return chunkSettings.getOrDefault(key, new HashMap<>());
    }

    public Object getSetting(World world, int chunkX, int chunkZ, String key) {
        Map<String, Object> settings = getSettings(world, chunkX, chunkZ);
        return settings.get(key);
    }

    public void setSetting(World world, int chunkX, int chunkZ, String key, Object value) {
        String chunkKey = world.getName() + ":" + chunkX + ":" + chunkZ;
        chunkSettings.computeIfAbsent(chunkKey, k -> new HashMap<>()).put(key, value);
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO chunk_settings (world, chunk_x, chunk_z, setting_key, setting_value) " +
                    "VALUES (?, ?, ?, ?, ?) ON CONFLICT(world, chunk_x, chunk_z, setting_key) DO UPDATE SET setting_value = excluded.setting_value");
                ps.setString(1, world.getName());
                ps.setInt(2, chunkX);
                ps.setInt(3, chunkZ);
                ps.setString(4, key);
                ps.setString(5, String.valueOf(value));
                ps.executeUpdate();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to save chunk setting: " + e.getMessage());
            }
        });
    }

    public boolean getBooleanSetting(World world, int chunkX, int chunkZ, String key, boolean defaultValue) {
        Object val = getSetting(world, chunkX, chunkZ, key);
        if (val == null) return defaultValue;
        return Boolean.parseBoolean(String.valueOf(val));
    }

    public void removeSettings(World world, int chunkX, int chunkZ) {
        String chunkKey = world.getName() + ":" + chunkX + ":" + chunkZ;
        chunkSettings.remove(chunkKey);
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "DELETE FROM chunk_settings WHERE world = ? AND chunk_x = ? AND chunk_z = ?");
                ps.setString(1, world.getName());
                ps.setInt(2, chunkX);
                ps.setInt(3, chunkZ);
                ps.executeUpdate();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to remove chunk settings: " + e.getMessage());
            }
        });
    }
}
