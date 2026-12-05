package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import eu.anybooot.chunklock.database.DatabaseManager;
import org.bukkit.entity.Player;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class ProgressionManager {

    private final ChunkLockPlugin plugin;
    private final DatabaseManager databaseManager;
    private final Map<UUID, Long> lastPayout = new ConcurrentHashMap<>();

    public ProgressionManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
        this.databaseManager = plugin.getDatabaseManager();
    }

    public void load() {
        plugin.getLogger().info("ProgressionManager loaded.");
    }

    public void saveAll() {
    }

    public void reload() {
        lastPayout.clear();
    }

    public void distributePeriodicPoints() {
        long intervalMinutes = plugin.getConfigManager().getProgressionConfig().getLong("periodic.interval-minutes", 30);
        long intervalMillis = intervalMinutes * 60L * 1000L;
        long now = System.currentTimeMillis();

        for (Player player : plugin.getServer().getOnlinePlayers()) {
            UUID uuid = player.getUniqueId();
            Long last = lastPayout.get(uuid);
            if (last != null && now - last < intervalMillis) continue;

            int baseAmount = plugin.getConfigManager().getProgressionConfig().getInt("periodic.amount", 5);
            int amount = baseAmount;

            // Apply permission-based dynamic amount
            for (var pInfo : player.getEffectivePermissions()) {
                if (!pInfo.getValue()) continue;
                String perm = pInfo.getPermission();
                if (perm.startsWith("chunk.periodicpoints.")) {
                    try {
                        amount = Math.max(amount, Integer.parseInt(perm.substring("chunk.periodicpoints.".length())));
                    } catch (NumberFormatException ignored) {}
                }
            }

            // Apply upgrade boost
            int boost = plugin.getUpgradeManager().getLevel(uuid, "periodic_points_boost");
            amount += boost * 2;

            plugin.getPlayerPointsManager().addPoints(uuid, amount);
            lastPayout.put(uuid, now);
        }
    }

    public int getStartingPoints() {
        return plugin.getConfigManager().getProgressionConfig().getInt("starting-points", 100);
    }

    public void ensureStartingPoints(UUID uuid) {
        if (plugin.getPlayerPointsManager().getPoints(uuid) == 0 && !plugin.getHomeManager().hasHome(uuid)) {
            int start = getStartingPoints();
            if (start > 0) {
                plugin.getPlayerPointsManager().setPoints(uuid, start);
            }
        }
    }
}
