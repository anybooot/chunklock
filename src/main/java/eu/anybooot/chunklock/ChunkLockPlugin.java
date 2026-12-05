package eu.anybooot.chunklock;

import eu.anybooot.chunklock.command.CommandManager;
import eu.anybooot.chunklock.config.ConfigManager;
import eu.anybooot.chunklock.database.DatabaseManager;
import eu.anybooot.chunklock.gui.GUIManager;
import eu.anybooot.chunklock.manager.*;
import eu.anybooot.chunklock.model.HomeData;
import eu.anybooot.chunklock.model.UnlockedChunkData;
import eu.anybooot.chunklock.model.TeamMember;
import eu.anybooot.chunklock.model.WarpData;
import eu.anybooot.chunklock.placeholder.ChunkLockExpansion;
import eu.anybooot.chunklock.util.MessageUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bstats.bukkit.Metrics;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.logging.Level;

public final class ChunkLockPlugin extends JavaPlugin {

    private static ChunkLockPlugin instance;
    private ConfigManager configManager;
    private DatabaseManager databaseManager;
    private ModuleManager moduleManager;
    private HomeManager homeManager;
    private ChunkManager chunkManager;
    private ChunkUnlockManager chunkUnlockManager;
    private BorderManager borderManager;
    private FriendManager friendManager;
    private WarpManager warpManager;
    private VisitManager visitManager;
    private ReviewManager reviewManager;
    private QuestManager questManager;
    private UpgradeManager upgradeManager;
    private ProgressionManager progressionManager;
    private NetherManager netherManager;
    private SettingsManager settingsManager;
    private WorldManager worldManager;
    private BiomeResearchManager biomeResearchManager;
    private HomeCreationManager homeCreationManager;
    private ProtectionManager protectionManager;
    private IntegrationManager integrationManager;
    private PlayerPointsManager playerPointsManager;
    private CommandManager commandManager;
    private GUIManager guiManager;
    private MessageUtil messageUtil;
    private MiniMessage miniMessage;
    private net.milkbowl.vault.economy.Economy economy;

    @Override
    public void onEnable() {
        instance = this;
        this.miniMessage = MiniMessage.miniMessage();

        // Require Vault and PlaceholderAPI to be installed and enabled
        if (!Bukkit.getPluginManager().isPluginEnabled("Vault")
                || !Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            getLogger().severe("ChunkLock requires both Vault and PlaceholderAPI to be installed and enabled! Disabling plugin.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        // Save default configs
        saveDefaultConfig();

        // Initialize message utility first
        this.messageUtil = new MessageUtil(this);

        // Load configurations
        this.configManager = new ConfigManager(this);
        this.configManager.loadAll();

        // Initialize database
        this.databaseManager = new DatabaseManager(this);
        this.databaseManager.initialize();

        // Initialize managers in dependency order
        this.moduleManager = new ModuleManager(this);
        this.moduleManager.load();

        this.worldManager = new WorldManager(this);
        // Defer world creation to after startup (Paper 26.3 blocks world creation on STARTUP)
        Bukkit.getScheduler().runTaskLater(this, () -> worldManager.loadWorlds(), 1L);

        this.homeManager = new HomeManager(this);
        this.homeManager.load();

        this.chunkManager = new ChunkManager(this);
        this.chunkManager.load();

        this.chunkUnlockManager = new ChunkUnlockManager(this);
        this.chunkUnlockManager.load();

        this.borderManager = new BorderManager(this);
        this.borderManager.load();

        this.friendManager = new FriendManager(this);
        this.friendManager.load();

        this.warpManager = new WarpManager(this);
        this.warpManager.load();

        this.visitManager = new VisitManager(this);
        this.visitManager.load();

        this.reviewManager = new ReviewManager(this);
        this.reviewManager.load();

        this.questManager = new QuestManager(this);
        this.questManager.load();

        this.upgradeManager = new UpgradeManager(this);
        this.upgradeManager.load();

        this.progressionManager = new ProgressionManager(this);
        this.progressionManager.load();

        this.netherManager = new NetherManager(this);
        this.netherManager.load();

        this.settingsManager = new SettingsManager(this);
        this.settingsManager.load();

        this.biomeResearchManager = new BiomeResearchManager(this);
        this.biomeResearchManager.load();

        this.homeCreationManager = new HomeCreationManager(this);
        this.homeCreationManager.load();

        this.protectionManager = new ProtectionManager(this);
        this.protectionManager.load();

        this.integrationManager = new IntegrationManager(this);
        this.integrationManager.load();

        this.playerPointsManager = new PlayerPointsManager(this);
        this.playerPointsManager.load();

        this.commandManager = new CommandManager(this);

        this.guiManager = new GUIManager(this);
        this.guiManager.load();

        setupVaultEconomy();

        // Register PlaceholderAPI expansion
        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new ChunkLockExpansion(this).register();
            getLogger().info("PlaceholderAPI expansion registered");
        }

        // Register bStats metrics
        new Metrics(this, 12345);

        // Register event listeners
        registerListeners();

        // Register commands
        this.commandManager.registerCommands();

        // Start periodic tasks
        startPeriodicTasks();

        getLogger().info("ChunkLock has been enabled successfully!");
    }

    @Override
    public void onDisable() {
        stopPeriodicTasks();
        if (borderManager != null) borderManager.removeAllDisplays();
        saveAllData();
        if (databaseManager != null) databaseManager.close();
        if (biomeResearchManager != null) biomeResearchManager.shutdown();
        getLogger().info("ChunkLock has been disabled!");
    }

    private void setupVaultEconomy() {
        if (!Bukkit.getPluginManager().isPluginEnabled("Vault")) {
            return;
        }
        var rsp = Bukkit.getServicesManager().getRegistration(net.milkbowl.vault.economy.Economy.class);
        if (rsp != null) {
            this.economy = rsp.getProvider();
            getLogger().info("Hooked into Vault Economy: " + economy.getName());
        } else {
            getLogger().warning("Vault is installed, but no Economy provider (e.g., EssentialsX/CMI) was found! Money costs will be disabled until an economy provider registers.");
        }
    }

    private void registerListeners() {
        Bukkit.getPluginManager().registerEvents(new org.bukkit.event.Listener() {
            @org.bukkit.event.EventHandler
            public void onJoin(org.bukkit.event.player.PlayerJoinEvent event) {
                var player = event.getPlayer();
                var uuid = player.getUniqueId();
                databaseManager.runAsync(() -> {
                    try (var conn = databaseManager.getConnection()) {
                        long now = System.currentTimeMillis();
                        String sql = databaseManager.isMySQL()
                                ? "INSERT INTO players (uuid, name, first_join, last_seen) VALUES (?, ?, ?, ?) ON DUPLICATE KEY UPDATE name = VALUES(name), last_seen = VALUES(last_seen)"
                                : "INSERT INTO players (uuid, name, first_join, last_seen) VALUES (?, ?, ?, ?) ON CONFLICT(uuid) DO UPDATE SET name = excluded.name, last_seen = excluded.last_seen";
                        try (var stmt = conn.prepareStatement(sql)) {
                            stmt.setString(1, uuid.toString());
                            stmt.setString(2, player.getName());
                            stmt.setLong(3, now);
                            stmt.setLong(4, now);
                            stmt.executeUpdate();
                        }
                    } catch (Exception e) {
                        getLogger().warning("Failed to update player record on join: " + e.getMessage());
                    }
                });
                homeManager.updateLastSeen(uuid);
                progressionManager.ensureStartingPoints(uuid);
            }

            @org.bukkit.event.EventHandler
            public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
                var uuid = event.getPlayer().getUniqueId();
                homeManager.updateLastSeen(uuid);
                borderManager.removeAllDisplaysForPlayer(uuid);
                homeCreationManager.cancelSearch(uuid);
                chunkUnlockManager.cancelProgress(uuid);
            }
        }, this);
    }

    private void startPeriodicTasks() {
        if (configManager.getConfig().getBoolean("database.auto-save.enabled", true)) {
            long interval = configManager.getConfig().getLong("database.auto-save.interval", 300);
            Bukkit.getScheduler().runTaskTimerAsynchronously(this, this::saveAllData, interval * 20L, interval * 20L);
        }

        if (moduleManager.isEnabled("chunk-points") && moduleManager.isEnabled("progression")) {
            long interval = configManager.getProgressionConfig().getLong("periodic.interval-minutes", 30);
            Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> progressionManager.distributePeriodicPoints(), interval * 20L * 60L, interval * 20L * 60L);
        }

        if (moduleManager.isEnabled("quests")) {
            Bukkit.getScheduler().runTaskTimerAsynchronously(this, questManager::checkAndResetQuests, 20L * 60L, 20L * 60L);
        }

        if (moduleManager.isEnabled("inactivity-removal")) {
            long interval = configManager.getChunksConfig().getLong("inactivity.check-interval-hours", 24);
            Bukkit.getScheduler().runTaskTimerAsynchronously(this, homeManager::checkInactivity, interval * 20L * 60L * 60L, interval * 20L * 60L * 60L);
        }

        if (moduleManager.isEnabled("nether")) {
            Bukkit.getScheduler().runTaskTimerAsynchronously(this, netherManager::maintainPortalLinks, 20L * 60L * 5L, 20L * 60L * 5L);
        }

        if (moduleManager.isEnabled("friends")) {
            Bukkit.getScheduler().runTaskTimerAsynchronously(this, friendManager::cleanupExpiredRequests, 20L * 60L * 60L, 20L * 60L * 60L);
        }
    }

    private void stopPeriodicTasks() {
        Bukkit.getScheduler().cancelTasks(this);
    }

    private void saveAllData() {
        if (homeManager != null) homeManager.saveAll();
        if (chunkManager != null) chunkManager.saveAll();
        if (friendManager != null) friendManager.saveAll();
        if (warpManager != null) warpManager.saveAll();
        if (visitManager != null) visitManager.saveAll();
        if (questManager != null) questManager.saveAll();
        if (upgradeManager != null) upgradeManager.saveAll();
        if (progressionManager != null) progressionManager.saveAll();
        if (settingsManager != null) settingsManager.saveAll();
        if (playerPointsManager != null) playerPointsManager.saveAll();
    }

    public void reload() {
        configManager.loadAll();
        moduleManager.reload();
        worldManager.loadWorlds();
        homeManager.reload();
        chunkManager.reload();
        chunkUnlockManager.reload();
        borderManager.reload();
        friendManager.reload();
        warpManager.reload();
        visitManager.reload();
        reviewManager.reload();
        questManager.reload();
        upgradeManager.reload();
        progressionManager.reload();
        netherManager.reload();
        settingsManager.reload();
        biomeResearchManager.reload();
        homeCreationManager.reload();
        protectionManager.reload();
        integrationManager.reload();
        playerPointsManager.reload();
        guiManager.reload();
        messageUtil.reload();
        getLogger().info("ChunkLock configuration reloaded!");
    }

    public static ChunkLockPlugin getInstance() {
        return instance;
    }

    public MiniMessage getMiniMessage() {
        return miniMessage;
    }

    public Component deserialize(String text) {
        return miniMessage.deserialize(text);
    }

    public ConfigManager getConfigManager() {
        return configManager;
    }

    public DatabaseManager getDatabaseManager() {
        return databaseManager;
    }

    public ModuleManager getModuleManager() {
        return moduleManager;
    }

    public HomeManager getHomeManager() {
        return homeManager;
    }

    public ChunkManager getChunkManager() {
        return chunkManager;
    }

    public FriendManager getFriendManager() {
        return friendManager;
    }

    public WarpManager getWarpManager() {
        return warpManager;
    }

    public VisitManager getVisitManager() {
        return visitManager;
    }

    public ReviewManager getReviewManager() {
        return reviewManager;
    }

    public QuestManager getQuestManager() {
        return questManager;
    }

    public UpgradeManager getUpgradeManager() {
        return upgradeManager;
    }

    public ProgressionManager getProgressionManager() {
        return progressionManager;
    }

    public NetherManager getNetherManager() {
        return netherManager;
    }

    public SettingsManager getSettingsManager() {
        return settingsManager;
    }

    public IntegrationManager getIntegrationManager() {
        return integrationManager;
    }

    public PlayerPointsManager getPlayerPointsManager() {
        return playerPointsManager;
    }

    public CommandManager getCommandManager() {
        return commandManager;
    }

    public GUIManager getGuiManager() {
        return guiManager;
    }

    public MessageUtil getMessageUtil() {
        return messageUtil;
    }

    public WorldManager getWorldManager() {
        return worldManager;
    }

    public BiomeResearchManager getBiomeResearchManager() {
        return biomeResearchManager;
    }

    public HomeCreationManager getHomeCreationManager() {
        return homeCreationManager;
    }

    public ProtectionManager getProtectionManager() {
        return protectionManager;
    }

    public ChunkUnlockManager getChunkUnlockManager() {
        return chunkUnlockManager;
    }

    public BorderManager getBorderManager() {
        return borderManager;
    }

    public net.milkbowl.vault.economy.Economy getEconomy() {
        if (economy == null) {
            var rsp = Bukkit.getServicesManager().getRegistration(net.milkbowl.vault.economy.Economy.class);
            if (rsp != null) {
                this.economy = rsp.getProvider();
            }
        }
        return economy;
    }

    public void setEconomy(net.milkbowl.vault.economy.Economy economy) {
        this.economy = economy;
    }
}
