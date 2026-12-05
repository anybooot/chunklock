package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import eu.anybooot.chunklock.database.DatabaseManager;
import eu.anybooot.chunklock.model.UnlockedChunkData;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class UpgradeManager implements Listener {

    public record UpgradeCost(int chunkPoints, double money, int expLevels) {}

    private final ChunkLockPlugin plugin;
    private final DatabaseManager databaseManager;
    private final Map<UUID, Map<String, Integer>> playerUpgrades = new ConcurrentHashMap<>();

    public UpgradeManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
        this.databaseManager = plugin.getDatabaseManager();
    }

    public void load() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        loadAllUpgrades();
        plugin.getLogger().info("UpgradeManager loaded.");
    }

    public void saveAll() {
        saveAllUpgrades();
    }

    public void reload() {
        playerUpgrades.clear();
        loadAllUpgrades();
    }

    private void loadAllUpgrades() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                        "SELECT player_uuid, upgrade_key, level FROM player_upgrades");
                ResultSet rs = ps.executeQuery();
                while (rs.next()) {
                    UUID uuid = UUID.fromString(rs.getString("player_uuid"));
                    String key = rs.getString("upgrade_key");
                    int level = rs.getInt("level");
                    playerUpgrades.computeIfAbsent(uuid, k -> new HashMap<>()).put(key, level);
                }
                rs.close();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to load upgrades: " + e.getMessage());
            }
        });
    }

    private void saveAllUpgrades() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                String sql = "INSERT INTO player_upgrades (player_uuid, upgrade_key, level, purchased_at) VALUES (?, ?, ?, ?) " +
                        databaseManager.upsertTail(
                                "ON CONFLICT(player_uuid, upgrade_key) DO UPDATE SET level = excluded.level, purchased_at = excluded.purchased_at",
                                "ON DUPLICATE KEY UPDATE level = VALUES(level), purchased_at = VALUES(purchased_at)");
                PreparedStatement ps = conn.prepareStatement(sql);
                long now = System.currentTimeMillis();
                for (Map.Entry<UUID, Map<String, Integer>> entry : playerUpgrades.entrySet()) {
                    for (Map.Entry<String, Integer> upgrade : entry.getValue().entrySet()) {
                        ps.setString(1, entry.getKey().toString());
                        ps.setString(2, upgrade.getKey());
                        ps.setInt(3, upgrade.getValue());
                        ps.setLong(4, now);
                        ps.addBatch();
                    }
                }
                ps.executeBatch();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to save upgrades: " + e.getMessage());
            }
        });
    }

    public ConfigurationSection getDefinitionsSection() {
        FileConfiguration cfg = plugin.getConfigManager().getUpgradesConfig();
        if (cfg == null) return null;
        ConfigurationSection defs = cfg.getConfigurationSection("definitions");
        return defs != null ? defs : cfg.getConfigurationSection("upgrades");
    }

    public ConfigurationSection getDefinition(String upgradeKey) {
        ConfigurationSection defs = getDefinitionsSection();
        return defs != null ? defs.getConfigurationSection(upgradeKey) : null;
    }

    public int getMaxLevel(String upgradeKey) {
        ConfigurationSection def = getDefinition(upgradeKey);
        return def != null ? def.getInt("max-level", 5) : 5;
    }

    public int getDefaultValue(String upgradeKey, int fallback) {
        ConfigurationSection def = getDefinition(upgradeKey);
        return def != null ? def.getInt("default-value", fallback) : fallback;
    }

    public int getValuePerLevel(String upgradeKey, int fallback) {
        ConfigurationSection def = getDefinition(upgradeKey);
        return def != null ? def.getInt("effect.value-per-level", fallback) : fallback;
    }

    public int getEffectiveValue(UUID uuid, String upgradeKey, int fallbackDefault) {
        return getDefaultValue(upgradeKey, fallbackDefault)
                + (getLevel(uuid, upgradeKey) * getValuePerLevel(upgradeKey, 1));
    }

    public int getHopperLimit(UUID ownerUuid) {
        return getEffectiveValue(ownerUuid, "hopper_limit", 3);
    }

    public int countHoppersInOwnedChunks(UUID ownerUuid, Location excludeLoc) {
        List<UnlockedChunkData> chunks = plugin.getChunkManager().getPlayerChunks(ownerUuid);
        int count = 0;
        for (UnlockedChunkData data : chunks) {
            World world = Bukkit.getWorld(data.getWorld());
            if (world == null) continue;
            Chunk chunk = world.getChunkAt(data.getChunkX(), data.getChunkZ());
            for (BlockState state : chunk.getTileEntities()) {
                if (state.getType() == Material.HOPPER) {
                    if (excludeLoc != null && state.getLocation().equals(excludeLoc)) {
                        continue;
                    }
                    count++;
                }
            }
        }
        return count;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHopperPlace(BlockPlaceEvent event) {
        if (event.getBlockPlaced().getType() != Material.HOPPER) return;
        Player player = event.getPlayer();
        if (player.hasPermission("chunklock.bypass")) return;

        Location loc = event.getBlockPlaced().getLocation();
        UUID ownerUuid = plugin.getChunkManager().getChunkOwner(
                loc.getWorld(), loc.getChunk().getX(), loc.getChunk().getZ());
        if (ownerUuid == null) return;

        int limit = getHopperLimit(ownerUuid);
        int current = countHoppersInOwnedChunks(ownerUuid, loc);
        if (current >= limit) {
            event.setCancelled(true);
            plugin.getMessageUtil().sendMessage(player,
                    "<red>Hopper limit reached (<yellow>" + current + "/" + limit + "</yellow>)! Upgrade Hopper Limit in <yellow>/chunk upgrades</yellow>.</red>");
        }
    }

    public UpgradeCost getCostForNextLevel(String upgradeKey, int currentLevel) {
        ConfigurationSection def = getDefinition(upgradeKey);
        if (def == null) {
            return new UpgradeCost(50 + currentLevel * 50, 0, 0);
        }

        int nextLevel = currentLevel + 1;
        ConfigurationSection levelOverride = def.getConfigurationSection("levels." + nextLevel);
        if (levelOverride != null) {
            int pts = levelOverride.getInt("chunk-points", levelOverride.getInt("cost", 0));
            double money = levelOverride.getDouble("money", 0);
            int exp = levelOverride.getInt("exp-levels", 0);
            return new UpgradeCost(pts, money, exp);
        }

        int basePoints = def.isConfigurationSection("base-cost")
                ? def.getInt("base-cost.chunk-points", 50)
                : def.getInt("base-cost", 50);
        double baseMoney = def.isConfigurationSection("base-cost")
                ? def.getDouble("base-cost.money", 0)
                : 0;
        int baseExp = def.isConfigurationSection("base-cost")
                ? def.getInt("base-cost.exp-levels", 0)
                : 0;

        String scalingType = def.getString("cost-scaling.type", "LINEAR").toUpperCase();
        if ("EXPONENTIAL".equals(scalingType)) {
            double mult = def.getDouble("cost-scaling.multiplier", 1.5);
            double factor = Math.pow(mult, currentLevel);
            return new UpgradeCost(
                    (int) Math.round(basePoints * factor),
                    Math.round(baseMoney * factor),
                    (int) Math.round(baseExp * factor)
            );
        } else {
            int stepPoints = def.isConfigurationSection("cost-scaling.step")
                    ? def.getInt("cost-scaling.step.chunk-points", 0)
                    : def.getInt("cost-step", 50);
            double stepMoney = def.isConfigurationSection("cost-scaling.step")
                    ? def.getDouble("cost-scaling.step.money", 0)
                    : 0;
            int stepExp = def.isConfigurationSection("cost-scaling.step")
                    ? def.getInt("cost-scaling.step.exp-levels", 0)
                    : 0;
            return new UpgradeCost(
                    basePoints + (currentLevel * stepPoints),
                    baseMoney + (currentLevel * stepMoney),
                    baseExp + (currentLevel * stepExp)
            );
        }
    }

    public boolean purchaseUpgrade(Player player, String upgradeKey) {
        ConfigurationSection def = getDefinition(upgradeKey);
        if (def == null) return false;

        int currentLevel = getLevel(player.getUniqueId(), upgradeKey);
        int maxLevel = getMaxLevel(upgradeKey);
        if (currentLevel >= maxLevel) {
            plugin.getMessageUtil().sendMessage(player, "<red>This upgrade is already at max level!</red>");
            return false;
        }

        UpgradeCost cost = getCostForNextLevel(upgradeKey, currentLevel);
        if (cost.chunkPoints() > 0 && !plugin.getPlayerPointsManager().hasPoints(player.getUniqueId(), cost.chunkPoints())) {
            plugin.getMessageUtil().sendLang(player, "not-enough-points");
            return false;
        }
        if (cost.money() > 0 && plugin.getEconomy() != null && !plugin.getEconomy().has(player, cost.money())) {
            plugin.getMessageUtil().sendMessage(player, "<red>Not enough money! Need <gold>$" + (int) cost.money() + "</gold>.</red>");
            return false;
        }
        if (cost.expLevels() > 0 && player.getLevel() < cost.expLevels()) {
            plugin.getMessageUtil().sendMessage(player, "<red>Not enough XP levels! Need <green>" + cost.expLevels() + "</green>.</red>");
            return false;
        }

        if (cost.chunkPoints() > 0) {
            plugin.getPlayerPointsManager().removePoints(player.getUniqueId(), cost.chunkPoints());
        }
        if (cost.money() > 0 && plugin.getEconomy() != null) {
            plugin.getEconomy().withdrawPlayer(player, cost.money());
        }
        if (cost.expLevels() > 0) {
            player.setLevel(player.getLevel() - cost.expLevels());
        }

        buyUpgrade(player.getUniqueId(), upgradeKey);
        String name = def.getString("name", upgradeKey);
        plugin.getMessageUtil().sendMessage(player,
                "<green>Upgraded <yellow>" + name + "</yellow> to level <aqua>" + (currentLevel + 1) + "</aqua>!</green>");
        return true;
    }

    public int getLevel(UUID uuid, String upgradeKey) {
        Map<String, Integer> upgrades = playerUpgrades.get(uuid);
        if (upgrades == null) return 0;
        return upgrades.getOrDefault(upgradeKey, 0);
    }

    public void setLevel(UUID uuid, String upgradeKey, int level) {
        playerUpgrades.computeIfAbsent(uuid, k -> new HashMap<>()).put(upgradeKey, level);
    }

    public boolean hasNetherAccess(Player player) {
        return getLevel(player.getUniqueId(), "nether_access") > 0 || player.hasPermission("chunklock.bypass");
    }

    public void buyUpgrade(UUID uuid, String upgradeKey) {
        int currentLevel = getLevel(uuid, upgradeKey);
        int newLevel = currentLevel + 1;
        setLevel(uuid, upgradeKey, newLevel);
        saveUpgrade(uuid, upgradeKey, newLevel);
    }

    public void addUpgrade(String playerName, String upgradeKey, int level) {
        Player player = Bukkit.getPlayer(playerName);
        if (player == null) {
            plugin.getLogger().warning("Player not found: " + playerName);
            return;
        }
        setLevel(player.getUniqueId(), upgradeKey, level);
        saveUpgrade(player.getUniqueId(), upgradeKey, level);
    }

    public void removeUpgrade(String playerName, String upgradeKey) {
        Player player = Bukkit.getPlayer(playerName);
        if (player == null) {
            plugin.getLogger().warning("Player not found: " + playerName);
            return;
        }
        Map<String, Integer> upgrades = playerUpgrades.get(player.getUniqueId());
        if (upgrades != null) {
            upgrades.remove(upgradeKey);
            databaseManager.runAsync(() -> {
                try (Connection conn = databaseManager.getConnection()) {
                    PreparedStatement ps = conn.prepareStatement(
                            "DELETE FROM player_upgrades WHERE player_uuid = ? AND upgrade_key = ?");
                    ps.setString(1, player.getUniqueId().toString());
                    ps.setString(2, upgradeKey);
                    ps.executeUpdate();
                    ps.close();
                } catch (SQLException e) {
                    plugin.getLogger().warning("Failed to remove upgrade: " + e.getMessage());
                }
            });
        }
    }

    private void saveUpgrade(UUID uuid, String upgradeKey, int level) {
        String sql = "INSERT INTO player_upgrades (player_uuid, upgrade_key, level, purchased_at) VALUES (?, ?, ?, ?) " +
                databaseManager.upsertTail(
                        "ON CONFLICT(player_uuid, upgrade_key) DO UPDATE SET level = excluded.level, purchased_at = excluded.purchased_at",
                        "ON DUPLICATE KEY UPDATE level = VALUES(level), purchased_at = VALUES(purchased_at)");
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.setString(2, upgradeKey);
                ps.setInt(3, level);
                ps.setLong(4, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to save upgrade: " + e.getMessage());
            }
        });
    }
}
