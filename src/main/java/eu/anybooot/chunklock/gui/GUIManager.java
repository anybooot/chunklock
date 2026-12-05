package eu.anybooot.chunklock.gui;

import eu.anybooot.chunklock.ChunkLockPlugin;
import eu.anybooot.chunklock.manager.HomeCreationManager;
import eu.anybooot.chunklock.model.HomeData;
import eu.anybooot.chunklock.model.TeamMember;
import eu.anybooot.chunklock.model.WarpData;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.*;
import java.util.function.Consumer;

/**
 * Config-driven GUI manager loading all menus from guis/*.yml files.
 * Supports dynamic menu population, placeholders, skull textures, and real actions.
 */
public class GUIManager implements Listener {

    private static final int[] CONTENT_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43
    };

    private final ChunkLockPlugin plugin;
    private final Map<String, MenuConfig> menus = new HashMap<>();
    private final Map<UUID, Inventory> openGuis = new HashMap<>();
    private final Map<UUID, String> currentMenu = new HashMap<>();
    private final Map<UUID, Map<Integer, Consumer<InventoryClickEvent>>> dynamicClicks = new HashMap<>();
    private final Map<UUID, UUID> selectedFriend = new HashMap<>();
    private final Map<UUID, String> selectedWarp = new HashMap<>();
    private final Map<UUID, String> pendingWarpRename = new HashMap<>();
    private final Map<UUID, String> topSortMode = new HashMap<>();

    public GUIManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        loadMenus();
        plugin.getLogger().info("GUIManager loaded (" + menus.size() + " menus).");
    }

    public void reload() {
        openGuis.clear();
        currentMenu.clear();
        dynamicClicks.clear();
        menus.clear();
        loadMenus();
    }

    private void loadMenus() {
        menus.clear();

        // 1. Load individual guis/*.yml files (ChunkLock-Core style)
        Map<String, FileConfiguration> guiFiles = plugin.getConfigManager().getGuiConfigs();
        for (Map.Entry<String, FileConfiguration> entry : guiFiles.entrySet()) {
            String key = entry.getKey();
            FileConfiguration cfg = entry.getValue();
            if (cfg == null) continue;
            MenuConfig menu = parseMenuSection(key, cfg);
            if (menu != null) {
                menus.put(key, menu);
            }
        }

        // 2. Fallback/merge from legacy guis.yml if any menu key is missing
        FileConfiguration legacyGui = plugin.getConfigManager().getGuiConfig();
        if (legacyGui != null && legacyGui.isConfigurationSection("menus")) {
            ConfigurationSection menusSection = legacyGui.getConfigurationSection("menus");
            if (menusSection != null) {
                for (String menuName : menusSection.getKeys(false)) {
                    String normalized = menuName.toLowerCase().replace('-', '_');
                    if (!menus.containsKey(normalized)) {
                        ConfigurationSection sec = menusSection.getConfigurationSection(menuName);
                        if (sec != null) {
                            MenuConfig menu = parseMenuSection(normalized, sec);
                            if (menu != null) {
                                menus.put(normalized, menu);
                            }
                        }
                    }
                }
            }
        }

        // Register common aliases so both ChunkLock-Core & legacy names work
        registerAlias("main", "main_menu");
        registerAlias("main_menu", "main");
        registerAlias("chunk_create", "biomes");
        registerAlias("biomes", "chunk_create");
        registerAlias("points_top", "top");
        registerAlias("friends_permissions", "friend_permissions");
        registerAlias("visits_bans", "visit_bans");
        registerAlias("quests_general", "quests_monthly");

        // Ensure quest category menus always exist even if custom files are missing
        ensureQuestCategoryMenu("quests_daily", "<gradient:#00ff88:#00ccff>Daily Quests</gradient>");
        ensureQuestCategoryMenu("quests_weekly", "<gradient:#00ff88:#00ccff>Weekly Quests</gradient>");
        ensureQuestCategoryMenu("quests_monthly", "<gradient:#00ff88:#00ccff>Monthly Quests</gradient>");

        plugin.getLogger().info("Loaded " + menus.size() + " GUI menus from guis/*.yml.");
    }

    private void ensureQuestCategoryMenu(String key, String title) {
        if (menus.containsKey(key)) return;
        MenuConfig cfg = new MenuConfig(key, title, 54);
        cfg.addItem(new MenuItem("back", 49, List.of(49), Material.ARROW, "<red>Back</red>",
                List.of("<gray>Back to quests menu</gray>"), null, null, null, "open_menu", "quests", false));
        menus.put(key, cfg);
    }

    private void registerAlias(String alias, String target) {
        if (!menus.containsKey(alias) && menus.containsKey(target)) {
            menus.put(alias, menus.get(target));
        }
    }

    private MenuConfig parseMenuSection(String menuName, ConfigurationSection section) {
        String title = section.getString("title", "<gold>ChunkLock Menu</gold>");
        int size = section.getInt("size", 54);
        if (size <= 0 || size % 9 != 0 || size > 54) {
            size = 54;
        }
        MenuConfig config = new MenuConfig(menuName, title, size);

        ConfigurationSection itemsSection = section.getConfigurationSection("items");
        if (itemsSection != null) {
            for (String itemId : itemsSection.getKeys(false)) {
                ConfigurationSection itemSection = itemsSection.getConfigurationSection(itemId);
                if (itemSection == null) continue;

                int slot = itemSection.getInt("slot", -1);
                List<Integer> slots = itemSection.getIntegerList("slots");
                String materialStr = itemSection.getString("material", "STONE");
                Material material = Material.matchMaterial(materialStr.toUpperCase());
                if (material == null) {
                    material = Material.STONE;
                }
                String name = itemSection.getString("name", "");
                List<String> lore = itemSection.getStringList("lore");
                String skullBase64 = itemSection.getString("skull-base64", null);
                String textureUrl = itemSection.getString("texture-url", null);
                Integer customModelData = itemSection.contains("custom-model-data")
                        ? itemSection.getInt("custom-model-data")
                        : null;
                String action = itemSection.getString("action", inferDefaultAction(menuName, itemId));
                String actionData = itemSection.getString("action-data", inferDefaultActionData(menuName, itemId));
                boolean glow = itemSection.getBoolean("glow", false);

                MenuItem item = new MenuItem(itemId, slot, slots, material, name, lore,
                        skullBase64, textureUrl, customModelData, action, actionData, glow);
                config.addItem(item);
            }
        }
        return config;
    }

    private String inferDefaultAction(String menuName, String itemId) {
        String id = itemId.toLowerCase();
        if (id.equals("close")) return "close";
        if (id.equals("back")) return "open_menu";
        if (menuName.equals("main_menu") || menuName.equals("main")) {
            return switch (id) {
                case "create_home" -> "open_menu";
                case "quests" -> "open_menu";
                case "upgrades" -> "open_menu";
                case "friends" -> "open_menu";
                case "warps" -> "open_menu";
                case "visits" -> "open_menu";
                case "chunk_settings" -> "open_menu";
                case "top" -> "open_menu";
                case "reviews" -> "open_menu";
                case "points" -> "points_balance";
                case "teleport_chunk", "spawn" -> "chunk_teleport";
                case "setspawn" -> "spawn_set";
                case "info" -> "home_info";
                case "delete_chunk", "remove" -> "chunk_delete";
                default -> "none";
            };
        }
        if (menuName.equals("chunk_settings")) {
            if (id.equals("locked_time") || id.equals("locked_weather")) {
                return "cycle_setting";
            }
            return "toggle_setting";
        }
        if (menuName.equals("friends")) {
            return switch (id) {
                case "add_friend" -> "friend_add";
                case "remove_friend" -> "friend_remove";
                case "permissions" -> "open_menu";
                case "leave_team" -> "friend_leave";
                default -> "none";
            };
        }
        if (menuName.equals("warps")) {
            return switch (id) {
                case "create_public" -> "warp_create_public";
                case "create_private" -> "warp_create_private";
                default -> "none";
            };
        }
        if (menuName.equals("quests")) {
            return switch (id) {
                case "daily" -> "open_menu";
                case "weekly" -> "open_menu";
                case "general" -> "open_menu";
                default -> "none";
            };
        }
        if (menuName.equals("biomes") || menuName.equals("chunk_create")) {
            if (id.equals("search")) return "stop_search";
        }
        return "none";
    }

    private String inferDefaultActionData(String menuName, String itemId) {
        String id = itemId.toLowerCase();
        if (id.equals("back")) {
            if (menuName.equals("warp_edit") || menuName.equals("warp_icon_picker")) return "warps";
            if (menuName.equals("friend_permissions")) return "friends";
            if (menuName.equals("visit_bans")) return "visits";
            if (menuName.startsWith("quests_")) return "quests";
            return "main_menu";
        }
        if (menuName.equals("main_menu") || menuName.equals("main")) {
            return switch (id) {
                case "create_home" -> "biomes";
                case "quests", "upgrades", "friends", "warps", "visits",
                        "chunk_settings", "top", "reviews" -> id;
                default -> "";
            };
        }
        if (menuName.equals("friends") && id.equals("permissions")) {
            return "friend_permissions";
        }
        if (menuName.equals("quests")) {
            return switch (id) {
                case "daily" -> "quests_daily";
                case "weekly" -> "quests_weekly";
                case "monthly", "general" -> "quests_monthly";
                default -> "";
            };
        }
        if (menuName.equals("chunk_settings")) {
            return id;
        }
        return "";
    }

    public void openMenu(Player player, String menuName) {
        String key = menuName.toLowerCase().replace('-', '_');
        MenuConfig config = menus.get(key);
        if (config == null) {
            plugin.getMessageUtil().sendMessage(player, "<red>Menu not found: " + menuName + "</red>");
            return;
        }

        Map<String, String> placeholders = buildPlayerPlaceholders(player);
        if (key.equals("warp_edit")) {
            String warpName = selectedWarp.get(player.getUniqueId());
            WarpData warp = warpName != null ? plugin.getWarpManager().getWarp(warpName) : null;
            placeholders.put("warp_name", warp != null ? warp.getName() : "None");
            placeholders.put("visibility", warp != null
                    ? (warp.isPublic() ? "<green>Public</green>" : "<yellow>Private</yellow>")
                    : "<gray>Unknown</gray>");
        }

        String rawTitle = config.getTitle();
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            rawTitle = rawTitle.replace("%" + entry.getKey() + "%", entry.getValue());
        }

        Map<Integer, Consumer<InventoryClickEvent>> clicks = new HashMap<>();
        ChunkLockMenuHolder holder = new ChunkLockMenuHolder(key, clicks);
        Inventory gui = Bukkit.createInventory(holder, config.getSize(),
                plugin.getMessageUtil().parseTitle(rawTitle));
        holder.setInventory(gui);

        // Render static items with placeholders
        for (MenuItem item : config.getItems().values()) {
            ItemStack stack = item.render(placeholders);
            if (stack.getType() == Material.AIR) continue;
            for (int slot : item.getSlots()) {
                if (slot >= 0 && slot < config.getSize()) {
                    gui.setItem(slot, stack);
                }
            }
        }

        // Populate dynamic contents depending on menu type
        populateDynamicMenu(player, key, gui, clicks);

        openGuis.put(player.getUniqueId(), gui);
        currentMenu.put(player.getUniqueId(), key);
        dynamicClicks.put(player.getUniqueId(), clicks);
        player.openInventory(gui);
    }

    public void openConfirmDepositGui(Player player, String title, Material previewMat, int previewAmount,
                                      String previewName, List<String> previewLore,
                                      String confirmLabel, String cancelLabel, Runnable onConfirm) {
        Map<Integer, Consumer<InventoryClickEvent>> clicks = new HashMap<>();
        ChunkLockMenuHolder holder = new ChunkLockMenuHolder("deposit_confirm", clicks);
        Inventory gui = Bukkit.createInventory(holder, 27, plugin.getMessageUtil().parseTitle(title));
        holder.setInventory(gui);

        ItemStack filler = makeItem(Material.GRAY_STAINED_GLASS_PANE, "<dark_gray> </dark_gray>", List.of());
        for (int i = 0; i < 27; i++) {
            gui.setItem(i, filler);
        }

        ItemStack preview = makeItem(previewMat, previewName, previewLore);
        preview.setAmount(Math.max(1, Math.min(64, previewAmount)));
        gui.setItem(13, preview);

        gui.setItem(11, makeItem(Material.LIME_WOOL, confirmLabel, List.of()));
        clicks.put(11, e -> {
            player.closeInventory();
            onConfirm.run();
        });

        gui.setItem(15, makeItem(Material.RED_WOOL, cancelLabel, List.of()));
        clicks.put(15, e -> player.closeInventory());

        openGuis.put(player.getUniqueId(), gui);
        currentMenu.put(player.getUniqueId(), "deposit_confirm");
        dynamicClicks.put(player.getUniqueId(), clicks);
        player.openInventory(gui);
    }

    private Map<String, String> buildPlayerPlaceholders(Player player) {
        Map<String, String> map = new HashMap<>();
        UUID uuid = player.getUniqueId();
        int personalPoints = plugin.getPlayerPointsManager().getPoints(uuid);
        HomeData home = plugin.getHomeManager().getHome(uuid);
        int chunksUnlocked = plugin.getChunkManager().getUnlockedCount(uuid);
        int chunksLimit = plugin.getConfigManager().getChunksConfig().getInt("unlock.max-chunks", 16);

        map.put("player", player.getName());
        map.put("points", String.valueOf(personalPoints));
        map.put("personal_points", String.valueOf(personalPoints));
        map.put("team_points", String.valueOf(personalPoints));
        map.put("chunks_unlocked", String.valueOf(chunksUnlocked));
        map.put("chunks_limit", chunksLimit <= 0 ? "Unlimited" : String.valueOf(chunksLimit));
        map.put("home_biome", home != null ? home.getBiome() : "None");
        map.put("reset_time", "00:00 UTC");
        map.put("reset_day", "Monday");
        if (plugin.getQuestManager() != null) {
            for (String cat : List.of("daily", "weekly", "monthly")) {
                map.put(cat + "_active", String.valueOf(plugin.getQuestManager().getActiveQuests(cat).size()));
                map.put(cat + "_max", String.valueOf(plugin.getQuestManager().getMaxActive(cat)));
            }
        }

        // Chunk settings placeholders
        Chunk chunk = player.getLocation().getChunk();
        World world = chunk.getWorld();
        int cx = chunk.getX();
        int cz = chunk.getZ();
        var settings = plugin.getSettingsManager();
        map.put("pvp", formatBool(settings.getBooleanSetting(world, cx, cz, "pvp", false)));
        map.put("mob_spawning", formatBool(settings.getBooleanSetting(world, cx, cz, "mob_spawning", true)));
        map.put("fire_spread", formatBool(settings.getBooleanSetting(world, cx, cz, "fire_spread", false)));
        map.put("explosions", formatBool(settings.getBooleanSetting(world, cx, cz, "explosions", false)));
        map.put("leaf_decay", formatBool(settings.getBooleanSetting(world, cx, cz, "leaf_decay", true)));
        map.put("enabled", "<green>Click to toggle</green>");
        Object timeObj = settings.getSetting(world, cx, cz, "locked_time");
        map.put("time", timeObj != null ? timeObj.toString() : "DAY");
        Object weatherObj = settings.getSetting(world, cx, cz, "locked_weather");
        map.put("weather", weatherObj != null ? weatherObj.toString() : "CLEAR");

        return map;
    }

    private String formatBool(boolean value) {
        return value ? "<green>Enabled</green>" : "<red>Disabled</red>";
    }

    private void populateDynamicMenu(Player player, String key, Inventory gui,
                                     Map<Integer, Consumer<InventoryClickEvent>> clicks) {
        switch (key) {
            case "biomes", "chunk_create" -> populateBiomesMenu(player, gui, clicks);
            case "chunk_settings" -> populateChunkSettingsMenu(player, gui, clicks);
            case "friends" -> populateFriendsMenu(player, gui, clicks);
            case "friend_permissions" -> populateFriendPermissionsMenu(player, gui, clicks);
            case "warps" -> populateWarpsMenu(player, gui, clicks);
            case "warp_edit" -> populateWarpEditMenu(player, gui, clicks);
            case "warp_icon_picker" -> populateWarpIconPickerMenu(player, gui, clicks);
            case "visits" -> populateVisitsMenu(player, gui, clicks);
            case "visit_bans" -> populateVisitBansMenu(player, gui, clicks);
            case "top", "points_top" -> populateTopMenu(player, gui, clicks);
            case "quests" -> populateQuestsMainMenu(player, gui, clicks);
            case "quests_daily" -> populateQuestsCategoryMenu(player, "daily", gui, clicks);
            case "quests_weekly" -> populateQuestsCategoryMenu(player, "weekly", gui, clicks);
            case "quests_monthly", "quests_general" -> populateQuestsCategoryMenu(player, "monthly", gui, clicks);
            case "upgrades" -> populateUpgradesMenu(player, gui, clicks);
            case "reviews" -> populateReviewsMenu(player, gui, clicks);
            default -> {}
        }
    }

    private void populateBiomesMenu(Player player, Inventory gui, Map<Integer, Consumer<InventoryClickEvent>> clicks) {
        FileConfiguration biomesCfg = plugin.getConfigManager().getBiomesConfig();
        if (biomesCfg == null) return;
        ConfigurationSection sec = biomesCfg.getConfigurationSection("biomes");
        if (sec == null) return;

        int idx = 0;
        for (String biomeKey : sec.getKeys(false)) {
            if (idx >= CONTENT_SLOTS.length) break;
            ConfigurationSection b = sec.getConfigurationSection(biomeKey);
            if (b == null) continue;
            int slot = CONTENT_SLOTS[idx++];
            Material mat = Material.matchMaterial(b.getString("icon", "GRASS_BLOCK").toUpperCase());
            if (mat == null) mat = Material.GRASS_BLOCK;
            String name = b.getString("display-name", "<green>" + b.getString("name", biomeKey) + "</green>");
            String desc = b.getString("description", "<gray>Click to select this biome</gray>");
            ItemStack item = makeItem(mat, name, List.of(desc, "", "<green>Click to create home here</green>"));
            gui.setItem(slot, item);
            clicks.put(slot, e -> handleCreateBiome(player, biomeKey));
        }
    }

    private void populateChunkSettingsMenu(Player player, Inventory gui, Map<Integer, Consumer<InventoryClickEvent>> clicks) {
        MenuConfig cfg = menus.get("chunk_settings");
        if (cfg == null) return;
        Chunk chunk = player.getLocation().getChunk();
        World world = chunk.getWorld();
        int cx = chunk.getX();
        int cz = chunk.getZ();

        for (MenuItem mi : cfg.getItems().values()) {
            String id = mi.getId().toLowerCase();
            if (id.equals("back") || id.equals("close")) continue;
            if (id.equals("locked_time") || id.equals("locked_weather")) {
                Object val = plugin.getSettingsManager().getSetting(world, cx, cz, id);
                String str = val != null ? val.toString() : (id.equals("locked_time") ? "DAY" : "CLEAR");
                Map<String, String> ph = Map.of("time", str, "weather", str, "enabled", str);
                for (int slot : mi.getSlots()) {
                    gui.setItem(slot, mi.render(ph));
                }
                continue;
            }
            boolean enabled = plugin.getSettingsManager().getBooleanSetting(world, cx, cz, id, id.equals("mob_spawning") || id.equals("leaf_decay"));
            Map<String, String> ph = Map.of("enabled", formatBool(enabled));
            for (int slot : mi.getSlots()) {
                gui.setItem(slot, mi.render(ph));
            }
        }
    }

    private void populateFriendsMenu(Player player, Inventory gui, Map<Integer, Consumer<InventoryClickEvent>> clicks) {
        List<TeamMember> members = plugin.getFriendManager().getFriends(player.getUniqueId());
        int[] slots = {28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};
        int idx = 0;
        for (TeamMember member : members) {
            if (idx >= slots.length) break;
            int slot = slots[idx++];
            OfflinePlayer op = Bukkit.getOfflinePlayer(member.getFriendUuid());
            String name = op.getName() != null ? op.getName() : member.getFriendUuid().toString().substring(0, 8);
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            ItemMeta meta = head.getItemMeta();
            if (meta instanceof SkullMeta sm) {
                sm.setOwningPlayer(op);
                sm.displayName(plugin.getMessageUtil().parse("<aqua>" + name + "</aqua>"));
                sm.lore(List.of(
                        plugin.getMessageUtil().parse("<gray>Left-click: <green>Edit Permissions</green></gray>"),
                        plugin.getMessageUtil().parse("<gray>Right-click: <red>Remove Friend</red></gray>")
                ));
                head.setItemMeta(sm);
            }
            gui.setItem(slot, head);
            clicks.put(slot, e -> {
                if (e.getClick() == ClickType.RIGHT) {
                    plugin.getFriendManager().removeFriend(player.getUniqueId(), member.getFriendUuid());
                    plugin.getMessageUtil().sendMessage(player, "<green>Removed <yellow>" + name + "</yellow> from friends.</green>");
                    openMenu(player, "friends");
                } else {
                    selectedFriend.put(player.getUniqueId(), member.getFriendUuid());
                    openMenu(player, "friend_permissions");
                }
            });
        }
    }

    private void populateFriendPermissionsMenu(Player player, Inventory gui, Map<Integer, Consumer<InventoryClickEvent>> clicks) {
        UUID friendUuid = selectedFriend.get(player.getUniqueId());
        if (friendUuid == null) {
            List<TeamMember> friends = plugin.getFriendManager().getFriends(player.getUniqueId());
            if (!friends.isEmpty()) {
                friendUuid = friends.get(0).getFriendUuid();
                selectedFriend.put(player.getUniqueId(), friendUuid);
            }
        }
        if (friendUuid == null) {
            gui.setItem(22, makeItem(Material.BARRIER, "<red>No Friend Selected</red>",
                    List.of("<gray>Add a friend first using /chunk friend add <player></gray>")));
            return;
        }
        TeamMember member = plugin.getFriendManager().getMember(player.getUniqueId(), friendUuid);
        if (member == null) return;

        List<String> perms = List.of(
                "place_blocks", "break_blocks", "unlock_chunks", "set_spawn",
                "set_warps", "delete_warps", "manage_chunk_settings",
                "interact", "containers", "doors", "redstone", "buckets", "pvp"
        );
        int idx = 0;
        for (String perm : perms) {
            if (idx >= CONTENT_SLOTS.length) break;
            int slot = CONTENT_SLOTS[idx++];
            boolean val = member.hasPermission(perm);
            ItemStack item = makeItem(val ? Material.LIME_DYE : Material.GRAY_DYE,
                    "<yellow>" + perm.replace('_', ' ').toUpperCase() + "</yellow>",
                    List.of("<gray>Status: " + formatBool(val) + "</gray>", "<green>Click to toggle</green>"));
            gui.setItem(slot, item);
            final UUID targetUuid = friendUuid;
            clicks.put(slot, e -> {
                member.setPermission(perm, !val);
                plugin.getFriendManager().saveAll();
                openMenu(player, "friend_permissions");
            });
        }
    }

    private void populateWarpsMenu(Player player, Inventory gui, Map<Integer, Consumer<InventoryClickEvent>> clicks) {
        List<WarpData> warps = new ArrayList<>();
        warps.addAll(plugin.getWarpManager().getPlayerWarps(player.getUniqueId()));
        for (WarpData w : plugin.getWarpManager().getPublicWarps()) {
            if (!w.getOwnerUuid().equals(player.getUniqueId())) {
                warps.add(w);
            }
        }
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};
        int idx = 0;
        for (WarpData warp : warps) {
            if (idx >= slots.length) break;
            int slot = slots[idx++];
            boolean isOwner = warp.getOwnerUuid().equals(player.getUniqueId());
            Material mat = warp.isPublic() ? Material.ENDER_EYE : Material.ENDER_PEARL;
            if (warp.getIcon() != null && !warp.getIcon().isEmpty()) {
                Material custom = Material.matchMaterial(warp.getIcon());
                if (custom != null) mat = custom;
            }
            List<String> lore = new ArrayList<>(List.of(
                    "<gray>Owner: <white>" + warp.getOwnerName() + "</white></gray>",
                    "<gray>Visibility: " + (warp.isPublic() ? "<green>Public</green>" : "<yellow>Private</yellow>") + "</gray>",
                    "<green>Left-click to teleport</green>"
            ));
            if (isOwner) {
                lore.add("<yellow>Right-click to edit</yellow>");
            }
            gui.setItem(slot, makeItem(mat, "<aqua>" + warp.getName() + "</aqua>", lore));
            clicks.put(slot, e -> {
                if (e.getClick() == ClickType.RIGHT && isOwner) {
                    selectedWarp.put(player.getUniqueId(), warp.getName());
                    openMenu(player, "warp_edit");
                } else {
                    closeMenu(player);
                    plugin.getWarpManager().teleportToWarp(player, warp.getName());
                }
            });
        }
    }

    private void populateWarpEditMenu(Player player, Inventory gui, Map<Integer, Consumer<InventoryClickEvent>> clicks) {
        String warpName = selectedWarp.get(player.getUniqueId());
        if (warpName == null) return;
        WarpData warp = plugin.getWarpManager().getWarp(warpName);
        if (warp == null) return;

        // Slot 10: Rename Warp
        clicks.put(10, e -> {
            closeMenu(player);
            pendingWarpRename.put(player.getUniqueId(), warp.getName());
            plugin.getMessageUtil().sendMessage(player, "<yellow>Type the new name for warp <aqua>" + warp.getName() + "</aqua> in chat (or type <red>cancel</red>):</yellow>");
        });

        // Slot 12: Toggle Public/Private
        clicks.put(12, e -> {
            warp.setPublic(!warp.isPublic());
            plugin.getWarpManager().saveWarp(warp);
            plugin.getMessageUtil().sendMessage(player, "<green>Warp <yellow>" + warp.getName() + "</yellow> is now "
                    + (warp.isPublic() ? "<green>Public</green>" : "<yellow>Private</yellow>") + ".</green>");
            openMenu(player, "warp_edit");
        });

        // Slot 14: Set Icon
        clicks.put(14, e -> openMenu(player, "warp_icon_picker"));

        // Slot 16: Delete Warp
        clicks.put(16, e -> {
            plugin.getWarpManager().deleteWarp(warp.getName(), player.getUniqueId());
            selectedWarp.remove(player.getUniqueId());
            plugin.getMessageUtil().sendMessage(player, "<green>Deleted warp <yellow>" + warp.getName() + "</yellow>.</green>");
            openMenu(player, "warps");
        });
    }

    private void populateWarpIconPickerMenu(Player player, Inventory gui, Map<Integer, Consumer<InventoryClickEvent>> clicks) {
        List<Material> icons = List.of(
                Material.ENDER_EYE, Material.ENDER_PEARL, Material.GRASS_BLOCK, Material.DIAMOND,
                Material.EMERALD, Material.GOLD_INGOT, Material.CHEST, Material.ANVIL,
                Material.BEACON, Material.NETHER_STAR, Material.CAMPFIRE, Material.LANTERN,
                Material.WHITE_BED, Material.COMPASS
        );
        int idx = 0;
        for (Material icon : icons) {
            if (idx >= CONTENT_SLOTS.length) break;
            int slot = CONTENT_SLOTS[idx++];
            gui.setItem(slot, makeItem(icon, "<green>" + icon.name() + "</green>",
                    List.of("<gray>Click to select this icon</gray>")));
            clicks.put(slot, e -> {
                String warpName = selectedWarp.get(player.getUniqueId());
                if (warpName != null) {
                    WarpData warp = plugin.getWarpManager().getWarp(warpName);
                    if (warp != null && warp.getOwnerUuid().equals(player.getUniqueId())) {
                        warp.setIcon(icon.name());
                        plugin.getWarpManager().saveWarp(warp);
                    }
                }
                plugin.getMessageUtil().sendMessage(player, "<green>Selected warp icon: <yellow>" + icon.name() + "</yellow></green>");
                openMenu(player, "warp_edit");
            });
        }
    }

    private void populateVisitsMenu(Player player, Inventory gui, Map<Integer, Consumer<InventoryClickEvent>> clicks) {
        int idx = 0;
        for (HomeData home : plugin.getHomeManager().getAllHomes()) {
            if (idx >= CONTENT_SLOTS.length) break;
            int slot = CONTENT_SLOTS[idx++];
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            ItemMeta meta = head.getItemMeta();
            if (meta instanceof SkullMeta sm) {
                sm.setOwningPlayer(Bukkit.getOfflinePlayer(home.getUuid()));
                sm.displayName(plugin.getMessageUtil().parse("<green>" + home.getPlayerName() + "'s Home</green>"));
                sm.lore(List.of(
                        plugin.getMessageUtil().parse("<gray>Biome: <white>" + home.getBiome() + "</white></gray>"),
                        plugin.getMessageUtil().parse("<gray>Chunks: <yellow>" + plugin.getChunkManager().getUnlockedCount(home.getUuid()) + "</yellow></gray>"),
                        plugin.getMessageUtil().parse("<green>Click to visit</green>")
                ));
                head.setItemMeta(sm);
            }
            gui.setItem(slot, head);
            clicks.put(slot, e -> {
                closeMenu(player);
                plugin.getVisitManager().visitHome(player, home.getPlayerName());
            });
        }
    }

    private void populateVisitBansMenu(Player player, Inventory gui, Map<Integer, Consumer<InventoryClickEvent>> clicks) {
        List<String> bans = plugin.getVisitManager().getBans(player.getUniqueId());
        int idx = 0;
        for (String bannedName : bans) {
            if (idx >= CONTENT_SLOTS.length) break;
            int slot = CONTENT_SLOTS[idx++];
            gui.setItem(slot, makeItem(Material.BARRIER, "<red>" + bannedName + "</red>",
                    List.of("<gray>Click to unban</gray>")));
            clicks.put(slot, e -> {
                plugin.getVisitManager().unbanVisitor(player.getUniqueId(), bannedName);
                plugin.getMessageUtil().sendMessage(player, "<green>Unbanned <yellow>" + bannedName + "</yellow>.</green>");
                openMenu(player, "visit_bans");
            });
        }
    }

    private void populateTopMenu(Player player, Inventory gui, Map<Integer, Consumer<InventoryClickEvent>> clicks) {
        String mode = topSortMode.getOrDefault(player.getUniqueId(), "chunks");

        // Category selector buttons in bottom row (outside CONTENT_SLOTS)
        gui.setItem(46, makeItem(Material.GRASS_BLOCK,
                (mode.equals("chunks") ? "<green>" : "<yellow>") + "Most Unlocked Chunks" + (mode.equals("chunks") ? "</green>" : "</yellow>"),
                List.of("<gray>Sort islands by unlocked chunks</gray>",
                        mode.equals("chunks") ? "<green>Currently selected</green>" : "<yellow>Click to sort</yellow>")));
        clicks.put(46, e -> {
            topSortMode.put(player.getUniqueId(), "chunks");
            openMenu(player, "top");
        });

        gui.setItem(47, makeItem(Material.EMERALD,
                (mode.equals("points") ? "<green>" : "<yellow>") + "Most Chunk Points" + (mode.equals("points") ? "</green>" : "</yellow>"),
                List.of("<gray>Sort islands by chunk points</gray>",
                        mode.equals("points") ? "<green>Currently selected</green>" : "<yellow>Click to sort</yellow>")));
        clicks.put(47, e -> {
            topSortMode.put(player.getUniqueId(), "points");
            openMenu(player, "top");
        });

        gui.setItem(48, makeItem(Material.NETHER_STAR,
                (mode.equals("reviews") ? "<green>" : "<yellow>") + "Highest Reviews" + (mode.equals("reviews") ? "</green>" : "</yellow>"),
                List.of("<gray>Sort islands by review score</gray>",
                        mode.equals("reviews") ? "<green>Currently selected</green>" : "<yellow>Click to sort</yellow>")));
        clicks.put(48, e -> {
            topSortMode.put(player.getUniqueId(), "reviews");
            openMenu(player, "top");
        });

        List<HomeData> homes = new ArrayList<>(plugin.getHomeManager().getAllHomes());
        homes.sort((a, b) -> switch (mode) {
            case "points" -> Integer.compare(
                    plugin.getPlayerPointsManager().getPoints(b.getUuid()),
                    plugin.getPlayerPointsManager().getPoints(a.getUuid()));
            case "reviews" -> {
                int scoreB = plugin.getReviewManager().getPositiveVotes(b.getUuid())
                        - plugin.getReviewManager().getNegativeVotes(b.getUuid());
                int scoreA = plugin.getReviewManager().getPositiveVotes(a.getUuid())
                        - plugin.getReviewManager().getNegativeVotes(a.getUuid());
                int cmp = Integer.compare(scoreB, scoreA);
                yield cmp != 0 ? cmp : Integer.compare(
                        plugin.getReviewManager().getPositiveVotes(b.getUuid()),
                        plugin.getReviewManager().getPositiveVotes(a.getUuid()));
            }
            default -> Integer.compare(
                    plugin.getChunkManager().getUnlockedCount(b.getUuid()),
                    plugin.getChunkManager().getUnlockedCount(a.getUuid()));
        });

        int rank = 1;
        int idx = 0;
        for (HomeData home : homes) {
            if (idx >= CONTENT_SLOTS.length) break;
            int slot = CONTENT_SLOTS[idx++];
            int chunks = plugin.getChunkManager().getUnlockedCount(home.getUuid());
            int points = plugin.getPlayerPointsManager().getPoints(home.getUuid());
            int posReviews = plugin.getReviewManager().getPositiveVotes(home.getUuid());
            int negReviews = plugin.getReviewManager().getNegativeVotes(home.getUuid());
            int netReviews = posReviews - negReviews;

            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            ItemMeta meta = head.getItemMeta();
            if (meta instanceof SkullMeta sm) {
                sm.setOwningPlayer(Bukkit.getOfflinePlayer(home.getUuid()));
                sm.displayName(plugin.getMessageUtil().parse("<gold>#" + rank + " " + home.getPlayerName() + "</gold>"));
                sm.lore(List.of(
                        plugin.getMessageUtil().parse("<gray>Owner: <white>" + home.getPlayerName() + "</white></gray>"),
                        plugin.getMessageUtil().parse("<gray>Unlocked Chunks: <green>" + chunks + "</green></gray>"),
                        plugin.getMessageUtil().parse("<gray>Chunk Points: <yellow>" + points + "</yellow></gray>"),
                        plugin.getMessageUtil().parse("<gray>Reviews: <green>+" + posReviews + "</green> <dark_gray>/</dark_gray> <red>-" + negReviews + "</red> <gray>(Net: " + netReviews + ")</gray></gray>"),
                        plugin.getMessageUtil().parse("<gray>Biome: <aqua>" + home.getBiome() + "</aqua></gray>"),
                        plugin.getMessageUtil().parse("<green>Click to visit</green>")
                ));
                head.setItemMeta(sm);
            }
            gui.setItem(slot, head);
            clicks.put(slot, e -> {
                closeMenu(player);
                plugin.getVisitManager().visitHome(player, home.getPlayerName());
            });
            rank++;
        }
    }

    private void populateQuestsMainMenu(Player player, Inventory gui, Map<Integer, Consumer<InventoryClickEvent>> clicks) {
        MenuConfig cfg = menus.get("quests");
        if (cfg == null || plugin.getQuestManager() == null) return;
        for (String cat : List.of("daily", "weekly", "monthly")) {
            if (!plugin.getQuestManager().isCategoryEnabled(cat)) {
                MenuItem item = cfg.getItems().get(cat);
                if (item == null) item = cfg.getItems().get(cat + "_quests");
                if (item != null) {
                    for (int slot : item.getSlots()) {
                        gui.setItem(slot, null);
                        clicks.put(slot, e -> {});
                    }
                }
            }
        }
    }

    private void populateQuestsCategoryMenu(Player player, String category, Inventory gui,
                                            Map<Integer, Consumer<InventoryClickEvent>> clicks) {
        if (plugin.getQuestManager() == null) return;
        if (!plugin.getQuestManager().isCategoryEnabled(category)) {
            gui.setItem(22, makeItem(Material.BARRIER, "<red>Category Disabled</red>",
                    List.of("<gray>This quest category is currently disabled.</gray>")));
            return;
        }
        List<String> activeKeys = plugin.getQuestManager().getActiveQuests(category);
        int idx = 0;
        for (String questKey : activeKeys) {
            if (idx >= CONTENT_SLOTS.length) break;
            ConfigurationSection q = plugin.getQuestManager().getQuestDefinition(questKey);
            if (q == null) continue;
            int slot = CONTENT_SLOTS[idx++];
            String fullKey = category + "." + questKey;
            String name = q.getString("name", questKey);
            String desc = q.getString("description", "");
            int target = q.getInt("required", q.getInt("target", 1));
            int rewardPoints = q.getInt("rewards.chunk-points", q.getInt("reward.points", 10));
            double rewardMoney = q.getDouble("rewards.money", 0);
            int progress = plugin.getQuestManager().getProgress(player.getUniqueId(), fullKey);
            boolean completed = plugin.getQuestManager().isCompleted(player.getUniqueId(), fullKey) || progress >= target;
            boolean claimed = plugin.getQuestManager().isClaimed(player.getUniqueId(), fullKey);

            Material iconMat = Material.matchMaterial(q.getString("icon", "BOOK").toUpperCase());
            if (iconMat == null) iconMat = Material.BOOK;
            Material mat = claimed ? Material.GRAY_DYE : (completed ? Material.LIME_DYE : iconMat);

            List<String> lore = new ArrayList<>();
            if (!desc.isEmpty()) lore.add("<gray>" + desc + "</gray>");
            lore.add("<gray>Progress: <yellow>" + Math.min(progress, target) + "/" + target + "</yellow></gray>");
            lore.add("<gray>Reward: <green>" + rewardPoints + " Chunk Points</green>"
                    + (rewardMoney > 0 ? " <gray>+</gray> <gold>$" + (int) rewardMoney + "</gold>" : "") + "</gray>");
            if (claimed) {
                lore.add("<dark_gray>Already claimed</dark_gray>");
            } else if (completed) {
                lore.add("<green>Click to claim reward!</green>");
            } else {
                lore.add("<red>In progress</red>");
            }

            gui.setItem(slot, makeItem(mat, "<yellow>" + name + "</yellow>", lore));
            clicks.put(slot, e -> {
                plugin.getQuestManager().claimQuest(player, category, questKey);
                openMenu(player, "quests_" + category);
            });
        }
    }

    private void populateUpgradesMenu(Player player, Inventory gui, Map<Integer, Consumer<InventoryClickEvent>> clicks) {
        ConfigurationSection sec = plugin.getUpgradeManager().getDefinitionsSection();
        if (sec == null) return;

        int idx = 0;
        for (String key : sec.getKeys(false)) {
            if (idx >= CONTENT_SLOTS.length) break;
            ConfigurationSection u = sec.getConfigurationSection(key);
            if (u == null) continue;
            int slot = CONTENT_SLOTS[idx++];

            int currentLevel = plugin.getUpgradeManager().getLevel(player.getUniqueId(), key);
            int maxLevel = plugin.getUpgradeManager().getMaxLevel(key);
            var nextCost = plugin.getUpgradeManager().getCostForNextLevel(key, currentLevel);

            Material mat = Material.matchMaterial(u.getString("icon", "NETHERITE_INGOT").toUpperCase());
            if (mat == null) mat = Material.NETHERITE_INGOT;
            String name = "<gold>" + u.getString("name", key) + "</gold>";
            String desc = u.getString("description", "");

            List<String> lore = new ArrayList<>();
            if (!desc.isEmpty()) lore.add("<gray>" + desc + "</gray>");
            lore.add("<gray>Level: <yellow>" + currentLevel + "/" + maxLevel + "</yellow></gray>");
            if (u.contains("default-value")) {
                int currentVal = plugin.getUpgradeManager().getEffectiveValue(player.getUniqueId(), key, u.getInt("default-value"));
                lore.add("<gray>Current Value: <aqua>" + currentVal + "</aqua></gray>");
            }
            if (currentLevel >= maxLevel) {
                lore.add("<green>MAX LEVEL</green>");
            } else {
                StringBuilder costLine = new StringBuilder("<gray>Cost: ");
                boolean hasAny = false;
                if (nextCost.chunkPoints() > 0) {
                    costLine.append("<yellow>").append(nextCost.chunkPoints()).append(" Chunk Points</yellow>");
                    hasAny = true;
                }
                if (nextCost.money() > 0) {
                    if (hasAny) costLine.append("<gray>, </gray>");
                    costLine.append("<gold>$").append((int) nextCost.money()).append("</gold>");
                    hasAny = true;
                }
                if (nextCost.expLevels() > 0) {
                    if (hasAny) costLine.append("<gray>, </gray>");
                    costLine.append("<green>").append(nextCost.expLevels()).append(" XP Levels</green>");
                }
                costLine.append("</gray>");
                lore.add(costLine.toString());
                lore.add("<green>Click to purchase!</green>");
            }

            gui.setItem(slot, makeItem(mat, name, lore));
            clicks.put(slot, e -> handleBuyUpgrade(player, key));
        }
    }

    private void populateReviewsMenu(Player player, Inventory gui, Map<Integer, Consumer<InventoryClickEvent>> clicks) {
        HomeData visitedHome = plugin.getHomeManager().getHomeAt(
                player.getWorld().getName(),
                player.getLocation().getChunk().getX(),
                player.getLocation().getChunk().getZ()
        );
        if (visitedHome == null) {
            gui.setItem(22, makeItem(Material.BARRIER, "<red>Stand inside a player's home</red>",
                    List.of("<gray>Visit a home to rate it!</gray>")));
            return;
        }
        for (int stars = 1; stars <= 5; stars++) {
            int slot = 19 + stars;
            final int rating = stars;
            gui.setItem(slot, makeItem(Material.GOLD_INGOT, "<yellow>Rate " + stars + " Star" + (stars > 1 ? "s" : "") + "</yellow>",
                    List.of("<gray>Click to rate <aqua>" + visitedHome.getPlayerName() + "'s</aqua> home</gray>")));
            clicks.put(slot, e -> {
                plugin.getReviewManager().addReview(visitedHome.getUuid(), player.getUniqueId(), rating, "STAR", "");
                plugin.getMessageUtil().sendMessage(player, "<green>Rated <yellow>" + visitedHome.getPlayerName() + "'s</yellow> home <gold>" + rating + "★</gold>!</green>");
                closeMenu(player);
            });
        }
    }

    private ItemStack makeItem(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(plugin.getMessageUtil().parse(name));
            if (lore != null && !lore.isEmpty()) {
                meta.lore(lore.stream().map(plugin.getMessageUtil()::parse).toList());
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    public void closeMenu(Player player) {
        player.closeInventory();
        openGuis.remove(player.getUniqueId());
        currentMenu.remove(player.getUniqueId());
        dynamicClicks.remove(player.getUniqueId());
    }

    public String getCurrentMenu(Player player) {
        return currentMenu.get(player.getUniqueId());
    }

    public boolean isGuiOpen(Player player) {
        return openGuis.containsKey(player.getUniqueId());
    }

    public Inventory getOpenGui(Player player) {
        return openGuis.get(player.getUniqueId());
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory topInv = event.getView().getTopInventory();
        if (!(topInv.getHolder() instanceof ChunkLockMenuHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != topInv) return;

        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;

        int slot = event.getSlot();
        Map<Integer, Consumer<InventoryClickEvent>> dyn = holder.getDynamicClicks();
        if (dyn != null && dyn.containsKey(slot)) {
            dyn.get(slot).accept(event);
            return;
        }

        MenuConfig config = menus.get(holder.getMenuKey());
        if (config == null) return;

        MenuItem item = config.getItemAtSlot(slot);
        if (item == null) return;

        handleItemClick(player, item);
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof ChunkLockMenuHolder) {
            event.setCancelled(true);
        }
    }

    private void handleItemClick(Player player, MenuItem item) {
        String action = item.getAction();
        String data = item.getActionData();
        if (action == null) return;

        switch (action) {
            case "open_menu" -> openMenu(player, data);
            case "close" -> closeMenu(player);
            case "create_biome" -> handleCreateBiome(player, data);
            case "stop_search" -> {
                plugin.getHomeCreationManager().cancelSearch(player.getUniqueId());
                plugin.getMessageUtil().sendMessage(player, "<yellow>Biome search stopped.</yellow>");
                closeMenu(player);
            }
            case "toggle_setting" -> handleToggleSetting(player, data);
            case "cycle_setting" -> handleCycleSetting(player, data);
            case "points_balance" -> handlePointsBalance(player);
            case "chunk_teleport", "spawn_teleport" -> handleSpawnTeleport(player);
            case "spawn_set" -> handleSpawnSet(player);
            case "home_info" -> handleHomeInfo(player);
            case "chunk_delete", "home_remove" -> handleHomeRemove(player);
            case "buy_upgrade" -> handleBuyUpgrade(player, data);
            case "friend_add" -> {
                closeMenu(player);
                plugin.getMessageUtil().sendMessage(player, "<yellow>Use <green>/chunk friend add <player></green> to invite a friend.</yellow>");
            }
            case "friend_remove" -> {
                closeMenu(player);
                plugin.getMessageUtil().sendMessage(player, "<yellow>Right-click a friend head in the Friends menu or use <green>/chunk friend remove <player></green>.</yellow>");
            }
            case "friend_leave" -> {
                plugin.getFriendManager().leaveTeam(player.getUniqueId());
                plugin.getMessageUtil().sendMessage(player, "<green>You left your current team.</green>");
                closeMenu(player);
            }
            case "warp_create_public" -> {
                String name = "public_" + (plugin.getWarpManager().getPlayerWarps(player.getUniqueId()).size() + 1);
                plugin.getWarpManager().createWarp(player, name, true);
                plugin.getMessageUtil().sendMessage(player, "<green>Created public warp <yellow>" + name + "</yellow>!</green>");
                openMenu(player, "warps");
            }
            case "warp_create_private" -> {
                String name = "private_" + (plugin.getWarpManager().getPlayerWarps(player.getUniqueId()).size() + 1);
                plugin.getWarpManager().createWarp(player, name, false);
                plugin.getMessageUtil().sendMessage(player, "<green>Created private warp <yellow>" + name + "</yellow>!</green>");
                openMenu(player, "warps");
            }
            default -> {}
        }
    }

    private void handleCreateBiome(Player player, String biome) {
        HomeCreationManager creationManager = plugin.getHomeCreationManager();
        if (creationManager == null) {
            plugin.getMessageUtil().sendMessage(player, "<red>Creation system is not available!</red>");
            return;
        }
        if (plugin.getHomeManager().hasHome(player.getUniqueId())) {
            plugin.getMessageUtil().sendLang(player, "already-have-home");
            closeMenu(player);
            return;
        }
        if (creationManager.isSearching(player.getUniqueId())) {
            plugin.getMessageUtil().sendMessage(player, "<yellow>Search is already in progress!</yellow>");
            return;
        }
        creationManager.startSearch(player.getUniqueId(), biome);
        plugin.getMessageUtil().sendMessage(player, "<yellow>Searching location for biome: <green>" + biome + "</green>...</yellow>");
        closeMenu(player);
    }

    private void handleToggleSetting(Player player, String setting) {
        Chunk chunk = player.getLocation().getChunk();
        World world = chunk.getWorld();
        int cx = chunk.getX();
        int cz = chunk.getZ();

        HomeData home = plugin.getHomeManager().getHomeAt(world.getName(), cx, cz);
        if (home != null && !home.getUuid().equals(player.getUniqueId()) && !player.hasPermission("chunklock.bypass")) {
            var member = plugin.getFriendManager().getMember(home.getUuid(), player.getUniqueId());
            if (member == null || !member.hasPermission("manage_chunk_settings")) {
                plugin.getMessageUtil().sendLang(player, "no-permission");
                return;
            }
        }

        boolean current = plugin.getSettingsManager().getBooleanSetting(world, cx, cz, setting,
                setting.equals("mob_spawning") || setting.equals("leaf_decay"));
        plugin.getSettingsManager().setSetting(world, cx, cz, setting, !current);
        plugin.getMessageUtil().sendMessage(player, "<yellow>Setting <green>" + setting + "</green> set to " + formatBool(!current) + "</yellow>");
        openMenu(player, "chunk_settings");
    }

    private void handleCycleSetting(Player player, String setting) {
        Chunk chunk = player.getLocation().getChunk();
        World world = chunk.getWorld();
        int cx = chunk.getX();
        int cz = chunk.getZ();
        if (setting.equals("locked_time")) {
            Object cur = plugin.getSettingsManager().getSetting(world, cx, cz, setting);
            String next = "NOON".equals(cur) ? "NIGHT" : ("NIGHT".equals(cur) ? "DAY" : "NOON");
            plugin.getSettingsManager().setSetting(world, cx, cz, setting, next);
        } else if (setting.equals("locked_weather")) {
            Object cur = plugin.getSettingsManager().getSetting(world, cx, cz, setting);
            String next = "RAIN".equals(cur) ? "THUNDER" : ("THUNDER".equals(cur) ? "CLEAR" : "RAIN");
            plugin.getSettingsManager().setSetting(world, cx, cz, setting, next);
        }
        openMenu(player, "chunk_settings");
    }

    private void handlePointsBalance(Player player) {
        int points = plugin.getPlayerPointsManager().getPoints(player.getUniqueId());
        plugin.getMessageUtil().sendLang(player, "points-balance", Map.of("points", String.valueOf(points)));
    }

    private void handleSpawnTeleport(Player player) {
        closeMenu(player);
        plugin.getHomeManager().teleportToHome(player);
    }

    private void handleSpawnSet(Player player) {
        plugin.getHomeManager().setHomeSpawn(player);
        closeMenu(player);
    }

    private void handleHomeInfo(Player player) {
        closeMenu(player);
        plugin.getHomeManager().showHomeInfo(player);
    }

    private void handleHomeRemove(Player player) {
        if (!plugin.getHomeManager().hasHome(player.getUniqueId())) {
            closeMenu(player);
            plugin.getMessageUtil().sendMessage(player, "<red>You don't have a chunk!</red>");
            return;
        }
        openConfirmDepositGui(
                player,
                "<red>Delete Chunk?</red>",
                Material.BARRIER,
                1,
                "<red>Delete Your Chunk</red>",
                List.of("<gray>All your unlocked chunks will be</gray>",
                        "<gray>reset and you will be teleported to spawn.</gray>"),
                "<green>Confirm Delete</green>",
                "<red>Cancel</red>",
                () -> plugin.getHomeManager().deleteChunkAndHome(player)
        );
    }

    private void handleBuyUpgrade(Player player, String upgrade) {
        if (upgrade == null || upgrade.isEmpty()) return;
        if (plugin.getUpgradeManager().purchaseUpgrade(player, upgrade)) {
            openMenu(player, "upgrades");
        }
    }

    @EventHandler
    public void onAsyncChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        String oldName = pendingWarpRename.remove(player.getUniqueId());
        if (oldName == null) return;
        event.setCancelled(true);
        String msg = event.getMessage().trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (msg.equalsIgnoreCase("cancel") || msg.isEmpty()) {
                plugin.getMessageUtil().sendMessage(player, "<yellow>Warp rename cancelled.</yellow>");
                openMenu(player, "warp_edit");
                return;
            }
            String cleanName = msg.replaceAll("\\s+", "_");
            if (plugin.getWarpManager().renameWarp(oldName, cleanName, player.getUniqueId())) {
                selectedWarp.put(player.getUniqueId(), cleanName);
                plugin.getMessageUtil().sendMessage(player, "<green>Renamed warp to <yellow>" + cleanName + "</yellow>!</green>");
            } else {
                plugin.getMessageUtil().sendMessage(player, "<red>Could not rename warp (name may already exist).</red>");
            }
            openMenu(player, "warp_edit");
        });
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) {
            Inventory tracked = openGuis.get(player.getUniqueId());
            if (tracked != null && tracked.equals(event.getInventory())) {
                openGuis.remove(player.getUniqueId());
                currentMenu.remove(player.getUniqueId());
                dynamicClicks.remove(player.getUniqueId());
            }
        }
    }

    private static final class ChunkLockMenuHolder implements org.bukkit.inventory.InventoryHolder {
        private final String menuKey;
        private final Map<Integer, Consumer<InventoryClickEvent>> dynamicClicks;
        private Inventory inventory;

        private ChunkLockMenuHolder(String menuKey, Map<Integer, Consumer<InventoryClickEvent>> dynamicClicks) {
            this.menuKey = menuKey;
            this.dynamicClicks = dynamicClicks;
        }

        public String getMenuKey() {
            return menuKey;
        }

        public Map<Integer, Consumer<InventoryClickEvent>> getDynamicClicks() {
            return dynamicClicks;
        }

        public void setInventory(Inventory inventory) {
            this.inventory = inventory;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    public static class MenuConfig {
        private final String name;
        private final String title;
        private final int size;
        private final Map<String, MenuItem> items = new LinkedHashMap<>();

        public MenuConfig(String name, String title, int size) {
            this.name = name;
            this.title = title;
            this.size = size;
        }

        public String getName() {
            return name;
        }

        public String getTitle() {
            return title;
        }

        public int getSize() {
            return size;
        }

        public Map<String, MenuItem> getItems() {
            return items;
        }

        public MenuItem getItemAtSlot(int slot) {
            for (MenuItem item : items.values()) {
                if (item.getSlots().contains(slot)) {
                    return item;
                }
            }
            return null;
        }

        public void addItem(MenuItem item) {
            items.put(item.getId(), item);
        }
    }
}
