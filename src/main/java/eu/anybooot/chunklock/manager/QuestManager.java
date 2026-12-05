package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import eu.anybooot.chunklock.database.DatabaseManager;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.player.PlayerFishEvent;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.IsoFields;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class QuestManager implements Listener {

    public static final List<String> CATEGORIES = List.of("daily", "weekly", "monthly");

    private final ChunkLockPlugin plugin;
    private final DatabaseManager databaseManager;
    private final Map<UUID, Map<String, Integer>> questProgress = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Boolean>> questCompleted = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Boolean>> questClaimed = new ConcurrentHashMap<>();

    private final Map<String, List<String>> activeQuests = new ConcurrentHashMap<>();
    private final Map<String, String> activePeriods = new ConcurrentHashMap<>();

    public QuestManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
        this.databaseManager = plugin.getDatabaseManager();
    }

    public void load() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        loadAllQuests();
        loadRotationState();
        plugin.getLogger().info("QuestManager loaded.");
    }

    public void saveAll() {
        saveAllQuests();
    }

    public void reload() {
        questProgress.clear();
        questCompleted.clear();
        questClaimed.clear();
        activeQuests.clear();
        activePeriods.clear();
        loadAllQuests();
        loadRotationState();
    }

    public boolean isSystemEnabled() {
        FileConfiguration cfg = plugin.getConfigManager().getQuestsConfig();
        return cfg == null || cfg.getBoolean("quests.enabled", true);
    }

    public boolean isCategoryEnabled(String category) {
        if (!isSystemEnabled()) return false;
        FileConfiguration cfg = plugin.getConfigManager().getQuestsConfig();
        if (cfg == null) return true;
        return cfg.getBoolean("quests.categories." + category.toLowerCase(Locale.ROOT) + ".enabled", true);
    }

    public int getMaxActive(String category) {
        FileConfiguration cfg = plugin.getConfigManager().getQuestsConfig();
        if (cfg == null) return 3;
        String cat = category.toLowerCase(Locale.ROOT);
        if (cfg.contains("quests.categories." + cat + ".max-active")) {
            return Math.max(1, cfg.getInt("quests.categories." + cat + ".max-active", 3));
        }
        return Math.max(1, cfg.getInt("quests.max-active-" + cat, 3));
    }

    public String getCurrentPeriodKey(String category) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        return switch (category.toLowerCase(Locale.ROOT)) {
            case "daily" -> today.toString();
            case "weekly" -> today.get(IsoFields.WEEK_BASED_YEAR) + "-W" + today.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
            case "monthly" -> YearMonth.from(today).toString();
            default -> today.toString();
        };
    }

    public List<String> getActiveQuests(String category) {
        String cat = category.toLowerCase(Locale.ROOT);
        if (!isCategoryEnabled(cat)) return Collections.emptyList();
        checkAndResetQuests();
        return activeQuests.getOrDefault(cat, Collections.emptyList());
    }

    public ConfigurationSection getQuestDefinition(String questKey) {
        FileConfiguration cfg = plugin.getConfigManager().getQuestsConfig();
        if (cfg == null) return null;
        ConfigurationSection defs = cfg.getConfigurationSection("definitions");
        if (defs != null && defs.isConfigurationSection(questKey)) {
            return defs.getConfigurationSection(questKey);
        }
        return null;
    }

    public List<String> getAllQuestKeysForCategory(String category) {
        FileConfiguration cfg = plugin.getConfigManager().getQuestsConfig();
        if (cfg == null) return Collections.emptyList();
        String cat = category.toLowerCase(Locale.ROOT);
        List<String> keys = new ArrayList<>();

        ConfigurationSection defs = cfg.getConfigurationSection("definitions");
        if (defs != null) {
            for (String key : defs.getKeys(false)) {
                ConfigurationSection q = defs.getConfigurationSection(key);
                if (q == null) continue;
                String scope = q.getString("scope", "daily").toLowerCase(Locale.ROOT);
                if (scope.equals("general")) scope = "monthly";
                if (scope.equals(cat)) {
                    keys.add(key);
                }
            }
        }
        return keys;
    }

    public void checkAndResetQuests() {
        for (String cat : CATEGORIES) {
            if (!isCategoryEnabled(cat)) {
                activeQuests.remove(cat);
                continue;
            }
            String currentPeriod = getCurrentPeriodKey(cat);
            String storedPeriod = activePeriods.get(cat);
            List<String> currentList = activeQuests.get(cat);

            if (!currentPeriod.equals(storedPeriod) || currentList == null || currentList.isEmpty()) {
                rotateCategory(cat, currentPeriod);
            }
        }
    }

    private void rotateCategory(String category, String periodKey) {
        List<String> pool = new ArrayList<>(getAllQuestKeysForCategory(category));
        Collections.shuffle(pool, new Random());
        int max = getMaxActive(category);
        List<String> picked = pool.size() > max ? new ArrayList<>(pool.subList(0, max)) : pool;

        activePeriods.put(category, periodKey);
        activeQuests.put(category, picked);

        // Reset player progress for quests in this category
        String prefix = category + ".";
        for (Map<String, Integer> map : questProgress.values()) {
            map.keySet().removeIf(k -> k.startsWith(prefix));
        }
        for (Map<String, Boolean> map : questCompleted.values()) {
            map.keySet().removeIf(k -> k.startsWith(prefix));
        }
        for (Map<String, Boolean> map : questClaimed.values()) {
            map.keySet().removeIf(k -> k.startsWith(prefix));
        }

        String joined = String.join(",", picked);
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                String sql = "INSERT INTO quest_rotation (category, period_key, quest_keys) VALUES (?, ?, ?) " +
                        databaseManager.upsertTail(
                                "ON CONFLICT(category) DO UPDATE SET period_key = excluded.period_key, quest_keys = excluded.quest_keys",
                                "ON DUPLICATE KEY UPDATE period_key = VALUES(period_key), quest_keys = VALUES(quest_keys)");
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setString(1, category);
                    ps.setString(2, periodKey);
                    ps.setString(3, joined);
                    ps.executeUpdate();
                }
                try (PreparedStatement del = conn.prepareStatement("DELETE FROM quest_progress WHERE quest_key LIKE ?")) {
                    del.setString(1, prefix + "%");
                    del.executeUpdate();
                }
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to save quest rotation: " + e.getMessage());
            }
        });
    }

    private void loadRotationState() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement("SELECT category, period_key, quest_keys FROM quest_rotation");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String cat = rs.getString("category");
                    String period = rs.getString("period_key");
                    String keysStr = rs.getString("quest_keys");
                    List<String> keys = new ArrayList<>();
                    if (keysStr != null && !keysStr.isBlank()) {
                        for (String k : keysStr.split(",")) {
                            if (!k.isBlank() && getQuestDefinition(k.trim()) != null) {
                                keys.add(k.trim());
                            }
                        }
                    }
                    activePeriods.put(cat, period);
                    activeQuests.put(cat, keys);
                }
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to load quest rotation: " + e.getMessage());
            }
            Bukkit.getScheduler().runTask(plugin, this::checkAndResetQuests);
        });
    }

    private void loadAllQuests() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "SELECT player_uuid, quest_key, progress, completed, claimed FROM quest_progress");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    UUID uuid = UUID.fromString(rs.getString("player_uuid"));
                    String questKey = rs.getString("quest_key");
                    int progress = rs.getInt("progress");
                    boolean completed = rs.getBoolean("completed");
                    boolean claimed = rs.getBoolean("claimed");

                    questProgress.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>()).put(questKey, progress);
                    questCompleted.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>()).put(questKey, completed);
                    questClaimed.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>()).put(questKey, claimed);
                }
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to load quests: " + e.getMessage());
            }
        });
    }

    private void saveAllQuests() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                String sql = "INSERT INTO quest_progress (player_uuid, quest_key, progress, completed, claimed) " +
                        "VALUES (?, ?, ?, ?, ?) " +
                        databaseManager.upsertTail(
                                "ON CONFLICT(player_uuid, quest_key) DO UPDATE SET progress = excluded.progress, completed = excluded.completed, claimed = excluded.claimed",
                                "ON DUPLICATE KEY UPDATE progress = VALUES(progress), completed = VALUES(completed), claimed = VALUES(claimed)");
                PreparedStatement ps = conn.prepareStatement(sql);
                for (Map.Entry<UUID, Map<String, Integer>> entry : questProgress.entrySet()) {
                    UUID uuid = entry.getKey();
                    for (Map.Entry<String, Integer> quest : entry.getValue().entrySet()) {
                        ps.setString(1, uuid.toString());
                        ps.setString(2, quest.getKey());
                        ps.setInt(3, quest.getValue());
                        ps.setBoolean(4, isCompleted(uuid, quest.getKey()));
                        ps.setBoolean(5, isClaimed(uuid, quest.getKey()));
                        ps.addBatch();
                    }
                }
                ps.executeBatch();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to save quests: " + e.getMessage());
            }
        });
    }

    public int getProgress(UUID uuid, String questKey) {
        Map<String, Integer> p = questProgress.get(uuid);
        return p == null ? 0 : p.getOrDefault(questKey, 0);
    }

    public void setProgress(UUID uuid, String questKey, int progress) {
        questProgress.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>()).put(questKey, progress);
    }

    public boolean isCompleted(UUID uuid, String questKey) {
        Map<String, Boolean> c = questCompleted.get(uuid);
        return c != null && c.getOrDefault(questKey, false);
    }

    public void setCompleted(UUID uuid, String questKey, boolean completed) {
        questCompleted.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>()).put(questKey, completed);
    }

    public boolean isClaimed(UUID uuid, String questKey) {
        Map<String, Boolean> cl = questClaimed.get(uuid);
        return cl != null && cl.getOrDefault(questKey, false);
    }

    public void setClaimed(UUID uuid, String questKey, boolean claimed) {
        questClaimed.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>()).put(questKey, claimed);
    }

    public void claimQuest(Player player, String category, String questKey) {
        String fullKey = category + "." + questKey;
        if (isClaimed(player.getUniqueId(), fullKey)) {
            plugin.getMessageUtil().sendMessage(player, "<gray>You already claimed this quest.</gray>");
            return;
        }
        ConfigurationSection def = getQuestDefinition(questKey);
        if (def == null) return;
        int required = def.getInt("required", def.getInt("target", 1));
        int progress = getProgress(player.getUniqueId(), fullKey);
        if (!isCompleted(player.getUniqueId(), fullKey) && progress < required) {
            plugin.getMessageUtil().sendMessage(player, "<red>Quest not completed yet (" + progress + "/" + required + ").</red>");
            return;
        }

        setCompleted(player.getUniqueId(), fullKey, true);
        setClaimed(player.getUniqueId(), fullKey, true);

        int rewardPoints = def.getInt("rewards.chunk-points", def.getInt("reward.points", 10));
        double rewardMoney = def.getDouble("rewards.money", 0);
        int rewardExp = def.getInt("rewards.exp", 0);
        List<String> commands = def.getStringList("rewards.commands");

        if (rewardPoints > 0) {
            plugin.getPlayerPointsManager().addPoints(player.getUniqueId(), rewardPoints);
        }
        if (rewardMoney > 0 && plugin.getEconomy() != null) {
            plugin.getEconomy().depositPlayer(player, rewardMoney);
        }
        if (rewardExp > 0) {
            player.giveExp(rewardExp);
        }
        for (String cmd : commands) {
            String parsed = cmd.replace("%player%", player.getName()).replace("{player}", player.getName());
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), parsed);
        }

        plugin.getMessageUtil().sendMessage(player,
                "<green>Quest claimed! Received <yellow>" + rewardPoints + "</yellow> Chunk Points"
                        + (rewardMoney > 0 ? " <gray>+</gray> <gold>$" + (int) rewardMoney + "</gold>" : "") + ".</green>");
    }

    public void incrementProgress(UUID uuid, String questType, int delta) {
        incrementProgress(uuid, questType, null, delta);
    }

    public void incrementProgress(UUID uuid, String questType, String targetName, int delta) {
        if (!isSystemEnabled()) return;
        checkAndResetQuests();

        for (String cat : CATEGORIES) {
            if (!isCategoryEnabled(cat)) continue;
            for (String key : getActiveQuests(cat)) {
                ConfigurationSection q = getQuestDefinition(key);
                if (q == null) continue;
                String type = q.getString("type", "");
                if (!matchesType(type, questType)) continue;
                if (targetName != null && !matchesTarget(q.getString("target", ""), targetName)) continue;

                String fullKey = cat + "." + key;
                if (isCompleted(uuid, fullKey)) continue;

                int required = q.getInt("required", q.getInt("target", 1));
                int next = getProgress(uuid, fullKey) + delta;
                setProgress(uuid, fullKey, next);
                if (next >= required) {
                    setCompleted(uuid, fullKey, true);
                    Player player = Bukkit.getPlayer(uuid);
                    if (player != null) {
                        plugin.getMessageUtil().sendMessage(player,
                                "<green>Quest completed: <yellow>" + q.getString("name", key) + "</yellow>! Open /chunk quests to claim.</green>");
                    }
                }
            }
        }
    }

    private boolean matchesType(String defType, String eventType) {
        if (defType.equalsIgnoreCase(eventType)) return true;
        if (defType.equalsIgnoreCase("UNLOCK_CHUNK") && eventType.equalsIgnoreCase("unlock_chunks")) return true;
        return false;
    }

    private boolean matchesTarget(String defTarget, String actual) {
        if (defTarget == null || defTarget.isEmpty() || defTarget.equalsIgnoreCase("any") || defTarget.equalsIgnoreCase("*")) {
            return true;
        }
        String cleanDef = defTarget.replace("minecraft:", "").toLowerCase(Locale.ROOT);
        String cleanActual = actual.replace("minecraft:", "").toLowerCase(Locale.ROOT);
        if (cleanDef.equals(cleanActual)) return true;
        if (cleanDef.equals("hostile") && cleanActual.equals("hostile")) return true;
        return false;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        incrementProgress(event.getPlayer().getUniqueId(), "BREAK_BLOCK", event.getBlock().getType().name(), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        incrementProgress(event.getPlayer().getUniqueId(), "PLACE_BLOCK", event.getBlock().getType().name(), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDeath(EntityDeathEvent event) {
        Player killer = event.getEntity().getKiller();
        if (killer == null) return;
        String mobType = event.getEntityType().name();
        incrementProgress(killer.getUniqueId(), "KILL_MOB", mobType, 1);
        if (event.getEntity() instanceof Monster) {
            incrementProgress(killer.getUniqueId(), "KILL_MOB", "hostile", 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        if (event.getWhoClicked() instanceof Player player && event.getRecipe() != null) {
            Material result = event.getRecipe().getResult().getType();
            incrementProgress(player.getUniqueId(), "CRAFT_ITEM", result.name(), 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        if (event.getState() == PlayerFishEvent.State.CAUGHT_FISH) {
            incrementProgress(event.getPlayer().getUniqueId(), "FISH", "fish", 1);
        }
    }
}
