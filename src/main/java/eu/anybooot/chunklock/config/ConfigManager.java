package eu.anybooot.chunklock.config;

import eu.anybooot.chunklock.ChunkLockPlugin;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

public class ConfigManager {

    private static final List<String> GUI_FILES = List.of(
            "main_menu.yml",
            "biomes.yml",
            "chunk_settings.yml",
            "friends.yml",
            "friend_permissions.yml",
            "warps.yml",
            "warp_edit.yml",
            "warp_icon_picker.yml",
            "visits.yml",
            "visit_bans.yml",
            "reviews.yml",
            "top.yml",
            "quests.yml",
            "quests_daily.yml",
            "quests_weekly.yml",
            "quests_monthly.yml",
            "upgrades.yml"
    );

    private static final List<String> LANG_FILES = List.of(
            "en.yml", "ro.yml", "pl.yml", "cs.yml", "de.yml", "es.yml", "fr.yml", "it.yml"
    );

    private final ChunkLockPlugin plugin;
    private FileConfiguration config;
    private FileConfiguration chunksConfig;
    private FileConfiguration progressionConfig;
    private FileConfiguration databaseConfig;
    private FileConfiguration biomesConfig;
    private FileConfiguration communityConfig;
    private FileConfiguration unlockItemsConfig;
    private FileConfiguration upgradesConfig;
    private FileConfiguration questsConfig;
    private FileConfiguration warpsConfig;
    private FileConfiguration guiConfig;
    private FileConfiguration langConfig;
    private FileConfiguration defaultLangConfig;

    private final Map<String, FileConfiguration> guiConfigs = new HashMap<>();

    private File configFile;
    private File chunksFile;
    private File progressionFile;
    private File databaseFile;
    private File biomesFile;
    private File communityFile;
    private File unlockItemsFile;
    private File upgradesFile;
    private File questsFile;
    private File warpsFile;
    private File guiFile;

    public ConfigManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
    }

    public void loadAll() {
        config = plugin.getConfig();
        config.options().copyDefaults(true);
        plugin.saveConfig();

        configFile = new File(plugin.getDataFolder(), "config.yml");
        chunksFile = new File(plugin.getDataFolder(), "chunks.yml");
        progressionFile = new File(plugin.getDataFolder(), "progression.yml");
        databaseFile = new File(plugin.getDataFolder(), "database.yml");
        biomesFile = new File(plugin.getDataFolder(), "biomes.yml");
        communityFile = new File(plugin.getDataFolder(), "community.yml");
        unlockItemsFile = new File(plugin.getDataFolder(), "unlock-items.yml");
        upgradesFile = new File(plugin.getDataFolder(), "upgrades.yml");
        questsFile = new File(plugin.getDataFolder(), "quests.yml");
        warpsFile = new File(plugin.getDataFolder(), "warps.yml");
        guiFile = new File(plugin.getDataFolder(), "guis.yml");

        chunksConfig = loadYaml(chunksFile, "chunks.yml");
        progressionConfig = loadYaml(progressionFile, "progression.yml");
        databaseConfig = loadYaml(databaseFile, "database.yml");
        biomesConfig = loadYaml(biomesFile, "biomes.yml");
        communityConfig = loadYaml(communityFile, "community.yml");
        unlockItemsConfig = loadYaml(unlockItemsFile, "unlock-items.yml");
        upgradesConfig = loadYaml(upgradesFile, "upgrades.yml");
        questsConfig = loadYaml(questsFile, "quests.yml");
        warpsConfig = loadYaml(warpsFile, "warps.yml");
        if (guiFile.exists()) {
            guiConfig = YamlConfiguration.loadConfiguration(guiFile);
        }

        loadGuiFiles();
        loadLanguageFiles();

        plugin.getLogger().info("All configurations loaded (" + guiConfigs.size() + " GUI files).");
    }

    private void loadGuiFiles() {
        guiConfigs.clear();
        File guisDir = new File(plugin.getDataFolder(), "guis");
        if (!guisDir.exists()) {
            guisDir.mkdirs();
        }

        for (String fileName : GUI_FILES) {
            String resourcePath = "guis/" + fileName;
            File outFile = new File(guisDir, fileName);
            if (!outFile.exists() && plugin.getResource(resourcePath) != null) {
                plugin.saveResource(resourcePath, false);
            }
        }

        File[] files = guisDir.listFiles((dir, name) -> name.endsWith(".yml") || name.endsWith(".yaml"));
        if (files != null) {
            for (File file : files) {
                String key = file.getName().replaceFirst("\\.ya?ml$", "").toLowerCase().replace('-', '_');
                FileConfiguration cfg = YamlConfiguration.loadConfiguration(file);
                guiConfigs.put(key, cfg);
            }
        }
    }

    private void loadLanguageFiles() {
        File langDir = new File(plugin.getDataFolder(), "lang");
        if (!langDir.exists()) {
            langDir.mkdirs();
        }

        for (String fileName : LANG_FILES) {
            String resourcePath = "lang/" + fileName;
            File outFile = new File(langDir, fileName);
            if (!outFile.exists() && plugin.getResource(resourcePath) != null) {
                plugin.saveResource(resourcePath, false);
            }
        }

        File enFile = new File(langDir, "en.yml");
        defaultLangConfig = enFile.exists()
                ? YamlConfiguration.loadConfiguration(enFile)
                : loadFromResource("lang/en.yml");

        String langCode = config.getString("language", "en").toLowerCase();
        File selectedFile = new File(langDir, langCode + ".yml");
        if (selectedFile.exists()) {
            langConfig = YamlConfiguration.loadConfiguration(selectedFile);
        } else {
            plugin.getLogger().warning("Language file lang/" + langCode + ".yml not found, falling back to en.yml");
            langConfig = defaultLangConfig;
        }
    }

    private FileConfiguration loadFromResource(String resourcePath) {
        try (InputStream is = plugin.getResource(resourcePath)) {
            if (is == null) return new YamlConfiguration();
            return YamlConfiguration.loadConfiguration(new InputStreamReader(is, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return new YamlConfiguration();
        }
    }

    private FileConfiguration loadYaml(File file, String resourceName) {
        if (!file.exists() && plugin.getResource(resourceName) != null) {
            plugin.saveResource(resourceName, false);
        }
        return YamlConfiguration.loadConfiguration(file);
    }

    public void reload() {
        plugin.reloadConfig();
        config = plugin.getConfig();
        chunksConfig = YamlConfiguration.loadConfiguration(chunksFile);
        progressionConfig = YamlConfiguration.loadConfiguration(progressionFile);
        databaseConfig = YamlConfiguration.loadConfiguration(databaseFile);
        biomesConfig = YamlConfiguration.loadConfiguration(biomesFile);
        communityConfig = YamlConfiguration.loadConfiguration(communityFile);
        unlockItemsConfig = YamlConfiguration.loadConfiguration(unlockItemsFile);
        upgradesConfig = YamlConfiguration.loadConfiguration(upgradesFile);
        questsConfig = YamlConfiguration.loadConfiguration(questsFile);
        warpsConfig = YamlConfiguration.loadConfiguration(warpsFile);
        if (guiFile.exists()) {
            guiConfig = YamlConfiguration.loadConfiguration(guiFile);
        }
        loadGuiFiles();
        loadLanguageFiles();
    }

    public FileConfiguration getConfig() {
        return config;
    }

    public FileConfiguration getChunksConfig() {
        return chunksConfig;
    }

    public FileConfiguration getProgressionConfig() {
        return progressionConfig;
    }

    public FileConfiguration getDatabaseConfig() {
        return databaseConfig;
    }

    public FileConfiguration getBiomesConfig() {
        return biomesConfig;
    }

    public FileConfiguration getCommunityConfig() {
        return communityConfig;
    }

    public FileConfiguration getUnlockItemsConfig() {
        return unlockItemsConfig;
    }

    public FileConfiguration getUpgradesConfig() {
        return upgradesConfig;
    }

    public FileConfiguration getQuestsConfig() {
        return questsConfig;
    }

    public FileConfiguration getWarpsConfig() {
        return warpsConfig;
    }

    public FileConfiguration getGuiConfig() {
        return guiConfig;
    }

    public Map<String, FileConfiguration> getGuiConfigs() {
        return Collections.unmodifiableMap(guiConfigs);
    }

    public FileConfiguration getGuiConfig(String name) {
        return guiConfigs.get(name.toLowerCase().replace('-', '_'));
    }

    public FileConfiguration getLangConfig() {
        return langConfig;
    }

    public FileConfiguration getDefaultLangConfig() {
        return defaultLangConfig;
    }

    public void saveConfig() {
        try {
            config.save(configFile);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save config.yml", e);
        }
    }

    public void saveChunksConfig() {
        try {
            chunksConfig.save(chunksFile);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save chunks.yml", e);
        }
    }

    public void saveProgressionConfig() {
        try {
            progressionConfig.save(progressionFile);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save progression.yml", e);
        }
    }

    public void saveDatabaseConfig() {
        try {
            databaseConfig.save(databaseFile);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save database.yml", e);
        }
    }
}
