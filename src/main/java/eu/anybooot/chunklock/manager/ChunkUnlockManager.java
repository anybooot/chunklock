package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import eu.anybooot.chunklock.database.DatabaseManager;
import eu.anybooot.chunklock.model.HomeData;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public class ChunkUnlockManager implements Listener {

    private static final String MONEY_KEY = "__MONEY__";

    private final ChunkLockPlugin plugin;
    private final Map<UUID, UnlockProgress> unlockProgress = new ConcurrentHashMap<>();
    // key(world, cx, cz) -> (materialName -> depositedAmount)
    private final Map<String, Map<String, Integer>> chunkDeposits = new ConcurrentHashMap<>();
    // Prevent double-triggering on off-hand / rapid interact
    private final Map<UUID, Long> interactCooldown = new ConcurrentHashMap<>();

    public ChunkUnlockManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        loadDeposits();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        plugin.getLogger().info("ChunkUnlockManager loaded.");
    }

    public void reload() {
        unlockProgress.values().forEach(UnlockProgress::cancel);
        unlockProgress.clear();
        chunkDeposits.clear();
        loadDeposits();
    }

    private void loadDeposits() {
        DatabaseManager db = plugin.getDatabaseManager();
        db.runAsync(() -> {
            try (Connection conn = db.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "SELECT world, chunk_x, chunk_z, material, deposited FROM chunk_unlock_progress");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String key = ChunkManager.key(rs.getString("world"), rs.getInt("chunk_x"), rs.getInt("chunk_z"));
                    chunkDeposits.computeIfAbsent(key, k -> new ConcurrentHashMap<>())
                            .put(rs.getString("material"), rs.getInt("deposited"));
                }
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to load chunk unlock progress: " + e.getMessage());
            }
        });
    }

    private void saveDeposit(String world, int cx, int cz, String material, int amount) {
        DatabaseManager db = plugin.getDatabaseManager();
        String sql = "INSERT INTO chunk_unlock_progress (world, chunk_x, chunk_z, material, deposited) VALUES (?, ?, ?, ?, ?) "
                + db.upsertTail(
                "ON CONFLICT(world, chunk_x, chunk_z, material) DO UPDATE SET deposited = excluded.deposited",
                "ON DUPLICATE KEY UPDATE deposited = VALUES(deposited)");
        db.runAsync(() -> {
            try (Connection conn = db.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, world);
                ps.setInt(2, cx);
                ps.setInt(3, cz);
                ps.setString(4, material);
                ps.setInt(5, amount);
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to save chunk deposit: " + e.getMessage());
            }
        });
    }

    private void clearDeposits(String world, int cx, int cz) {
        chunkDeposits.remove(ChunkManager.key(world, cx, cz));
        DatabaseManager db = plugin.getDatabaseManager();
        db.runAsync(() -> {
            try (Connection conn = db.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "DELETE FROM chunk_unlock_progress WHERE world = ? AND chunk_x = ? AND chunk_z = ?")) {
                ps.setString(1, world);
                ps.setInt(2, cx);
                ps.setInt(3, cz);
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to clear chunk deposits: " + e.getMessage());
            }
        });
    }

    public boolean isChunkUnlocked(String world, int chunkX, int chunkZ) {
        return plugin.getChunkManager().isUnlocked(world, chunkX, chunkZ);
    }

    public CompletableFuture<Boolean> isChunkUnlockedAsync(String world, int chunkX, int chunkZ) {
        return CompletableFuture.completedFuture(isChunkUnlocked(world, chunkX, chunkZ));
    }

    public void unlockChunk(String world, int chunkX, int chunkZ, UUID playerUuid, int cost) {
        plugin.getChunkManager().unlockChunk(playerUuid, world, chunkX, chunkZ, cost);
        clearDeposits(world, chunkX, chunkZ);
        World bukkitWorld = Bukkit.getWorld(world);
        if (bukkitWorld != null) {
            plugin.getBorderManager().onChunkUnlocked(bukkitWorld, chunkX, chunkZ);
        }
    }

    public String getDifficultyName() {
        String raw = plugin.getConfigManager().getConfig().getString("chunk-unlock.difficulty", "MEDIUM")
                .trim().toUpperCase(Locale.ROOT);
        return switch (raw) {
            case "EASY", "USOR" -> "EASY";
            case "HARD", "GREU" -> "HARD";
            default -> "MEDIUM";
        };
    }

    public double getDifficultyMultiplier() {
        String diff = getDifficultyName().toLowerCase(Locale.ROOT);
        double defaultMult = switch (diff) {
            case "easy" -> 0.5;
            case "hard" -> 2.0;
            default -> 1.0;
        };
        return plugin.getConfigManager().getConfig().getDouble("chunk-unlock.difficulty-multipliers." + diff, defaultMult);
    }

    public ZoneCost getZoneCost(World world, int cx, int cz, Player player, UUID ownerUuid) {
        int bx = (cx << 4) + 8;
        int bz = (cz << 4) + 8;
        int by = Math.max(world.getMinHeight() + 1, world.getHighestBlockYAt(bx, bz));
        Biome biome = world.getBiome(bx, by, bz);
        String biomeName = biome.name();

        FileConfiguration itemsCfg = plugin.getConfigManager().getUnlockItemsConfig();
        ConfigurationSection zonesSec = itemsCfg.getConfigurationSection("zones");

        ConfigurationSection matchedZone = null;
        if (zonesSec != null) {
            for (String key : zonesSec.getKeys(false)) {
                if (key.equalsIgnoreCase("default")) continue;
                ConfigurationSection sec = zonesSec.getConfigurationSection(key);
                if (sec == null) continue;
                List<String> biomes = sec.getStringList("biomes");
                for (String b : biomes) {
                    if (b.equalsIgnoreCase(biomeName)) {
                        matchedZone = sec;
                        break;
                    }
                }
                if (matchedZone != null) break;
            }
            if (matchedZone == null) {
                matchedZone = zonesSec.getConfigurationSection("default");
            }
        }

        double diffMult = getDifficultyMultiplier();
        String zoneName = matchedZone != null ? matchedZone.getString("name", formatBiomeName(biomeName)) : formatBiomeName(biomeName);

        // Deterministic per-chunk RNG so each chunk has distinct block & money costs
        long seed = ((long) world.getName().hashCode() << 32)
                ^ (cx * 0x9E3779B97F4A7C15L)
                ^ (cz * 0xC2B2AE3D27D4EB4FL);
        seed ^= (seed >>> 30);
        seed *= 0xBF58476D1CE4E5B9L;
        seed ^= (seed >>> 27);
        seed *= 0x94D049BB133111EBL;
        seed ^= (seed >>> 31);
        Random rng = new Random(seed);

        String chunkKey = ChunkManager.key(world.getName(), cx, cz);
        Map<String, Integer> depositedMap = chunkDeposits.getOrDefault(chunkKey, Map.of());

        // Money cost: zone base money + scaling + per-chunk variation, multiplied by difficulty
        double moneyCost = 0;
        boolean moneyEnabled = plugin.getConfigManager().getConfig().getBoolean("cost-types.money.enabled", true);
        if (moneyEnabled && plugin.getEconomy() != null) {
            double zoneMoney = matchedZone != null ? matchedZone.getDouble("money", 300) : 300;
            double scaledMoney = calculateMoneyCost(player, ownerUuid, zoneMoney);
            double chunkMoneyFactor = 0.70 + (rng.nextDouble() * 0.80);
            double rawMoney = scaledMoney * diffMult * chunkMoneyFactor;
            if (rawMoney > 0) {
                moneyCost = rawMoney >= 10
                        ? Math.max(5, Math.round(rawMoney / 5.0) * 5)
                        : Math.max(1, Math.round(rawMoney));
            }
        }
        long moneyDeposited = Math.min((long) moneyCost, depositedMap.getOrDefault(MONEY_KEY, 0));

        // Block/item requirements: pick a deterministic subset from the zone pool with varied amounts
        List<ItemRequirement> requirements = new ArrayList<>();
        boolean itemsEnabled = plugin.getConfigManager().getConfig().getBoolean("cost-types.items.enabled", true);

        if (itemsEnabled) {
            List<Map<?, ?>> pool = new ArrayList<>();
            if (matchedZone != null && matchedZone.isList("items")) {
                pool.addAll(matchedZone.getMapList("items"));
            }
            if (pool.isEmpty()) {
                pool.add(Map.of("material", "COBBLESTONE", "amount", 32));
                pool.add(Map.of("material", "OAK_LOG", "amount", 16));
                pool.add(Map.of("material", "DIRT", "amount", 32));
                pool.add(Map.of("material", "STONE", "amount", 24));
            }

            Collections.shuffle(pool, rng);
            int pickCount = Math.min(pool.size(), 2 + rng.nextInt(2));
            for (int i = 0; i < pool.size() && requirements.size() < pickCount; i++) {
                Map<?, ?> entry = pool.get(i);
                Object matObj = entry.get("material");
                Object amtObj = entry.get("amount");
                if (matObj == null) continue;
                Material mat = Material.matchMaterial(String.valueOf(matObj).replace("minecraft:", ""));
                if (mat == null) continue;
                int baseAmt = amtObj instanceof Number n ? n.intValue() : 16;
                double amtFactor = 0.65 + (rng.nextDouble() * 0.85);
                int finalAmt = Math.max(1, (int) Math.round(baseAmt * diffMult * amtFactor));
                int deposited = Math.min(finalAmt, depositedMap.getOrDefault(mat.name(), 0));
                requirements.add(new ItemRequirement(mat, finalAmt, deposited));
            }
        }

        return new ZoneCost(zoneName, moneyCost, moneyDeposited, requirements);
    }

    public int calculatePointsCost(Player player, UUID ownerUuid) {
        if (!plugin.getConfigManager().getConfig().getBoolean("cost-types.chunk-points.enabled", false)) {
            return 0;
        }
        FileConfiguration cfg = plugin.getConfigManager().getChunksConfig();
        String scaling = cfg.getString("costs.scaling-type", "LINEAR");
        int base = cfg.getInt("costs.base.chunk-points", 1);
        int step = cfg.getInt("costs.step.chunk-points", 1);
        double mult = cfg.getDouble("costs.multiplier.chunk-points", 1.2);
        int maxCap = cfg.getInt("costs.max-cost.chunk-points", 0);

        int count = Math.max(0, plugin.getChunkManager().getUnlockedCount(ownerUuid) - 1);
        int raw = scaling.equalsIgnoreCase("EXPONENTIAL")
                ? (int) Math.round(base * Math.pow(mult, count))
                : base + (step * count);

        raw = applyReduction(player, raw, cfg);
        if (maxCap > 0) raw = Math.min(raw, maxCap);
        return Math.max(0, raw);
    }

    public double calculateMoneyCost(Player player, UUID ownerUuid) {
        return calculateMoneyCost(player, ownerUuid,
                plugin.getConfigManager().getChunksConfig().getDouble("costs.base.money", 100));
    }

    private double calculateMoneyCost(Player player, UUID ownerUuid, double baseOverride) {
        if (!plugin.getConfigManager().getConfig().getBoolean("cost-types.money.enabled", true)
                || plugin.getEconomy() == null) {
            return 0;
        }
        FileConfiguration cfg = plugin.getConfigManager().getChunksConfig();
        String scaling = cfg.getString("costs.scaling-type", "LINEAR");
        double step = cfg.getDouble("costs.step.money", 50);
        double mult = cfg.getDouble("costs.multiplier.money", 1.3);
        double maxCap = cfg.getDouble("costs.max-cost.money", 0);

        int count = Math.max(0, plugin.getChunkManager().getUnlockedCount(ownerUuid) - 1);
        double raw = scaling.equalsIgnoreCase("EXPONENTIAL")
                ? baseOverride * Math.pow(mult, count)
                : baseOverride + (step * count);

        raw = applyReduction(player, (int) Math.round(raw), cfg);
        if (maxCap > 0) raw = Math.min(raw, maxCap);
        return Math.max(0, raw);
    }

    public int calculateExpCost(Player player, UUID ownerUuid) {
        if (!plugin.getConfigManager().getConfig().getBoolean("cost-types.exp-levels.enabled", false)) {
            return 0;
        }
        FileConfiguration cfg = plugin.getConfigManager().getChunksConfig();
        int base = cfg.getInt("costs.base.exp-levels", 5);
        int step = cfg.getInt("costs.step.exp-levels", 2);
        int count = Math.max(0, plugin.getChunkManager().getUnlockedCount(ownerUuid) - 1);
        return Math.max(0, applyReduction(player, base + (step * count), cfg));
    }

    private int applyReduction(Player player, int amount, FileConfiguration cfg) {
        if (player == null) return amount;
        var redSec = cfg.getConfigurationSection("costs.reductions");
        int bestPercent = 0;
        if (redSec != null) {
            for (String key : redSec.getKeys(false)) {
                if (player.hasPermission("chunklock.costchunk.reduction." + key)) {
                    bestPercent = Math.max(bestPercent, redSec.getInt(key, 0));
                }
            }
        }
        if (bestPercent <= 0) return amount;
        return (int) Math.max(0, Math.round(amount * (1.0 - (Math.min(100, bestPercent) / 100.0))));
    }

    public String buildWallHologramText(World world, int cx, int cz, Player viewer, UUID ownerUuid) {
        ZoneCost zoneCost = getZoneCost(world, cx, cz, viewer, ownerUuid);
        int pointsCost = calculatePointsCost(viewer, ownerUuid);
        int expCost = calculateExpCost(viewer, ownerUuid);

        StringBuilder sb = new StringBuilder();
        sb.append("<gradient:#ff5555:#ffaa00><b>LOCKED CHUNK</b></gradient>\n");
        sb.append("<gray>Zone: <yellow>").append(zoneCost.zoneName).append("</yellow></gray>");
        sb.append(" <dark_gray>[<aqua>").append(getDifficultyName()).append("</aqua>]</dark_gray>");

        if (!plugin.getChunkManager().isWithinRadiusLimit(ownerUuid, cx, cz)) {
            int maxR = plugin.getChunkManager().getMaxRadiusPerSide(ownerUuid);
            sb.append("\n<red>Max radius reached (").append(maxR).append(" chunks)</red>");
            return sb.toString();
        }

        for (ItemRequirement req : zoneCost.items) {
            String color = req.isComplete() ? "<green>" : "<yellow>";
            String close = req.isComplete() ? "</green>" : "</yellow>";
            sb.append("\n<gray>").append(formatMaterialName(req.material)).append(": ")
                    .append(color).append(req.deposited).append("/").append(req.required).append(close).append("</gray>");
        }

        if (zoneCost.moneyCost > 0) {
            String mColor = zoneCost.isMoneyComplete() ? "<green>" : "<yellow>";
            String mClose = zoneCost.isMoneyComplete() ? "</green>" : "</yellow>";
            sb.append("\n<gray>Money: ").append(mColor).append("$").append(zoneCost.moneyDeposited)
                    .append("/$").append((long) zoneCost.moneyCost).append(mClose).append("</gray>");
        }
        if (pointsCost > 0) {
            sb.append("\n<gray>Points: <aqua>").append(pointsCost).append("</aqua></gray>");
        }
        if (expCost > 0) {
            sb.append("\n<gray>EXP: <light_purple>").append(expCost).append(" LvL</light_purple></gray>");
        }

        sb.append("\n<gold>Click wall to deposit!</gold>");
        return sb.toString();
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() == EquipmentSlot.OFF_HAND) {
            return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK && event.getAction() != Action.LEFT_CLICK_BLOCK) {
            return;
        }
        if (event.getClickedBlock() == null) return;

        Player player = event.getPlayer();
        long now = System.currentTimeMillis();
        Long last = interactCooldown.get(player.getUniqueId());
        if (last != null && now - last < 150) {
            return;
        }
        interactCooldown.put(player.getUniqueId(), now);

        World world = event.getClickedBlock().getWorld();
        if (!plugin.getWorldManager().isChunkLockWorld(world)) {
            return;
        }

        Chunk chunk = event.getClickedBlock().getChunk();
        int cx = chunk.getX();
        int cz = chunk.getZ();

        if (isChunkUnlocked(world.getName(), cx, cz)) {
            return;
        }

        UUID adjacentOwner = plugin.getChunkManager().getAdjacentOwner(world, cx, cz);
        if (adjacentOwner == null) {
            return;
        }

        // Check if player is owner or permitted friend
        boolean isOwner = adjacentOwner.equals(player.getUniqueId());
        boolean isPermittedFriend = false;
        if (!isOwner) {
            var member = plugin.getFriendManager().getMember(adjacentOwner, player.getUniqueId());
            isPermittedFriend = member != null && member.hasPermission("unlock_chunks");
        }
        if (!isOwner && !isPermittedFriend && !player.hasPermission("chunklock.bypass")) {
            return;
        }

        event.setCancelled(true);
        plugin.getBorderManager().refreshClickedBlock(player, event.getClickedBlock().getLocation());

        if (unlockProgress.containsKey(player.getUniqueId())) {
            return;
        }

        // Check per-side radius limit (default 25 chunks in each direction)
        if (!plugin.getChunkManager().isWithinRadiusLimit(adjacentOwner, cx, cz)) {
            int maxR = plugin.getChunkManager().getMaxRadiusPerSide(adjacentOwner);
            plugin.getMessageUtil().sendLang(player, "chunk-radius-limit", Map.of("radius", String.valueOf(maxR)));
            return;
        }

        // Check total chunk limit if configured
        int limit = plugin.getChunkManager().getChunkLimit(adjacentOwner);
        if (plugin.getChunkManager().getUnlockedCount(adjacentOwner) >= limit) {
            plugin.getMessageUtil().sendMessage(player, "<red>Chunk limit reached (" + limit + ")! Upgrade your home to unlock more.</red>");
            return;
        }

        ZoneCost zoneCost = getZoneCost(world, cx, cz, player, adjacentOwner);
        int pointsCost = calculatePointsCost(player, adjacentOwner);
        int expCost = calculateExpCost(player, adjacentOwner);

        // 1. Check if player is holding a matching required block in main hand
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand != null && !hand.getType().isAir() && !hand.hasItemMeta()) {
            for (ItemRequirement req : zoneCost.items) {
                if (!req.isComplete() && req.material == hand.getType()) {
                    int toDeposit = Math.min(req.remaining(), hand.getAmount());
                    openBlockDepositConfirm(player, world, cx, cz, adjacentOwner, zoneCost, req, toDeposit);
                    return;
                }
            }
        }

        // 2. Not holding a matching required block
        if (!zoneCost.isBlocksComplete()) {
            // Allow sneaking to deposit money early if money is also needed
            if (player.isSneaking() && zoneCost.moneyRemaining() > 0 && plugin.getEconomy() != null) {
                promptMoneyDeposit(player, world, cx, cz, adjacentOwner, zoneCost);
                return;
            }
            String remaining = formatRemainingItems(zoneCost);
            plugin.getMessageUtil().sendLang(player, "chunk-hold-required-block", Map.of("items", remaining));
            if (zoneCost.moneyRemaining() > 0 && plugin.getEconomy() != null) {
                plugin.getMessageUtil().sendMessage(player,
                        "<gray>(Sneak + Click to deposit money: <green>$" + zoneCost.moneyRemaining() + "</green>)</gray>");
            }
            return;
        }

        // 3. All blocks are complete — handle partial/full money deposit with confirmation
        if (zoneCost.moneyRemaining() > 0 && plugin.getEconomy() != null) {
            promptMoneyDeposit(player, world, cx, cz, adjacentOwner, zoneCost);
            return;
        }

        tryStartUnlock(player, adjacentOwner, world, cx, cz, pointsCost, expCost);
    }

    private void openBlockDepositConfirm(Player player, World world, int cx, int cz, UUID ownerUuid,
                                         ZoneCost zoneCost, ItemRequirement req, int toDeposit) {
        String matName = formatMaterialName(req.material);
        int afterDeposited = req.deposited + toDeposit;
        int afterRemaining = req.required - afterDeposited;

        String title = "<dark_gray>Deposit " + toDeposit + "x " + matName + "?</dark_gray>";
        List<String> lore = List.of(
                "<gray>Zone: <yellow>" + zoneCost.zoneName + "</yellow>",
                "<gray>Deposit: <yellow>" + toDeposit + "x " + matName + "</yellow>",
                "<gray>Progress: <aqua>" + req.deposited + "/" + req.required + "</aqua> -> <green>"
                        + afterDeposited + "/" + req.required + "</green>",
                "<gray>Remaining after: <yellow>" + afterRemaining + "x " + matName + "</yellow>"
        );

        plugin.getGuiManager().openConfirmDepositGui(
                player, title, req.material, toDeposit,
                "<yellow>" + toDeposit + "x " + matName + "</yellow>", lore,
                "<green><b>Confirm Deposit</b></green>",
                "<red><b>Cancel</b></red>",
                () -> executeBlockDeposit(player, world, cx, cz, ownerUuid, req.material)
        );
    }

    private void executeBlockDeposit(Player player, World world, int cx, int cz, UUID ownerUuid, Material mat) {
        if (!player.isOnline() || isChunkUnlocked(world.getName(), cx, cz)) return;

        ItemStack currentHand = player.getInventory().getItemInMainHand();
        if (currentHand == null || currentHand.getType() != mat || currentHand.hasItemMeta() || currentHand.getAmount() <= 0) {
            plugin.getMessageUtil().sendLang(player, "chunk-hold-required-block",
                    Map.of("items", formatMaterialName(mat)));
            return;
        }

        ZoneCost latest = getZoneCost(world, cx, cz, player, ownerUuid);
        ItemRequirement latestReq = null;
        for (ItemRequirement r : latest.items) {
            if (r.material == mat) {
                latestReq = r;
                break;
            }
        }
        if (latestReq == null || latestReq.isComplete()) return;

        int actual = Math.min(latestReq.remaining(), currentHand.getAmount());
        if (actual <= 0) return;

        int leftInHand = currentHand.getAmount() - actual;
        if (leftInHand <= 0) {
            player.getInventory().setItemInMainHand(null);
        } else {
            currentHand.setAmount(leftInHand);
        }
        player.updateInventory();

        latestReq.deposited += actual;
        String chunkKey = ChunkManager.key(world.getName(), cx, cz);
        chunkDeposits.computeIfAbsent(chunkKey, k -> new ConcurrentHashMap<>())
                .put(mat.name(), latestReq.deposited);
        saveDeposit(world.getName(), cx, cz, mat.name(), latestReq.deposited);

        player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.8f, 1.2f);
        plugin.getBorderManager().refreshBordersForPlayer(player);

        if (!latest.isBlocksComplete()) {
            plugin.getMessageUtil().sendLang(player, "chunk-deposit-progress",
                    Map.of("zone", latest.zoneName, "remaining", formatRemainingItems(latest)));
            return;
        }

        if (latest.moneyRemaining() > 0 && plugin.getEconomy() != null) {
            plugin.getMessageUtil().sendLang(player, "chunk-blocks-complete-need-money",
                    Map.of("money", String.valueOf(latest.moneyRemaining())));
            return;
        }

        int pointsCost = calculatePointsCost(player, ownerUuid);
        int expCost = calculateExpCost(player, ownerUuid);
        tryStartUnlock(player, ownerUuid, world, cx, cz, pointsCost, expCost);
    }

    private void promptMoneyDeposit(Player player, World world, int cx, int cz, UUID ownerUuid, ZoneCost zoneCost) {
        long remaining = zoneCost.moneyRemaining();
        double bal = plugin.getEconomy().getBalance(player);
        long toDeposit = (long) Math.min(remaining, Math.floor(bal));

        if (toDeposit <= 0) {
            plugin.getMessageUtil().sendLang(player, "chunk-blocks-complete-need-money",
                    Map.of("money", String.valueOf(remaining)));
            return;
        }

        long afterDeposited = zoneCost.moneyDeposited + toDeposit;
        long total = (long) zoneCost.moneyCost;
        long afterRemaining = total - afterDeposited;

        String title = "<dark_gray>Deposit $" + toDeposit + "?</dark_gray>";
        List<String> lore = List.of(
                "<gray>Zone: <yellow>" + zoneCost.zoneName + "</yellow>",
                "<gray>Deposit: <green>$" + toDeposit + "</green>",
                "<gray>Progress: <aqua>$" + zoneCost.moneyDeposited + "/$" + total + "</aqua> -> <green>$"
                        + afterDeposited + "/$" + total + "</green>",
                "<gray>Remaining after: <yellow>$" + afterRemaining + "</yellow>"
        );

        plugin.getGuiManager().openConfirmDepositGui(
                player, title, Material.GOLD_INGOT, 1,
                "<green>$" + toDeposit + "</green>", lore,
                "<green><b>Confirm Deposit</b></green>",
                "<red><b>Cancel</b></red>",
                () -> executeMoneyDeposit(player, world, cx, cz, ownerUuid)
        );
    }

    private void executeMoneyDeposit(Player player, World world, int cx, int cz, UUID ownerUuid) {
        if (!player.isOnline() || isChunkUnlocked(world.getName(), cx, cz) || plugin.getEconomy() == null) return;

        ZoneCost latest = getZoneCost(world, cx, cz, player, ownerUuid);
        long remaining = latest.moneyRemaining();
        if (remaining <= 0) {
            if (latest.isBlocksComplete()) {
                tryStartUnlock(player, ownerUuid, world, cx, cz,
                        calculatePointsCost(player, ownerUuid), calculateExpCost(player, ownerUuid));
            }
            return;
        }

        double bal = plugin.getEconomy().getBalance(player);
        long actual = (long) Math.min(remaining, Math.floor(bal));
        if (actual <= 0) {
            plugin.getMessageUtil().sendLang(player, "chunk-blocks-complete-need-money",
                    Map.of("money", String.valueOf(remaining)));
            return;
        }

        plugin.getEconomy().withdrawPlayer(player, actual);
        int newDeposited = (int) (latest.moneyDeposited + actual);
        String chunkKey = ChunkManager.key(world.getName(), cx, cz);
        chunkDeposits.computeIfAbsent(chunkKey, k -> new ConcurrentHashMap<>())
                .put(MONEY_KEY, newDeposited);
        saveDeposit(world.getName(), cx, cz, MONEY_KEY, newDeposited);

        player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.8f, 1.2f);
        plugin.getBorderManager().refreshBordersForPlayer(player);

        long nowRemaining = (long) latest.moneyCost - newDeposited;
        if (nowRemaining > 0) {
            plugin.getMessageUtil().sendLang(player, "chunk-money-deposit-progress",
                    Map.of("deposited", String.valueOf(actual), "remaining", String.valueOf(nowRemaining)));
            return;
        }

        if (!latest.isBlocksComplete()) {
            plugin.getMessageUtil().sendLang(player, "chunk-hold-required-block",
                    Map.of("items", formatRemainingItems(latest)));
            return;
        }

        int pointsCost = calculatePointsCost(player, ownerUuid);
        int expCost = calculateExpCost(player, ownerUuid);
        tryStartUnlock(player, ownerUuid, world, cx, cz, pointsCost, expCost);
    }

    private void tryStartUnlock(Player player, UUID ownerUuid, World world, int cx, int cz, int pointsCost, int expCost) {
        if (unlockProgress.containsKey(player.getUniqueId())) {
            return;
        }
        if (pointsCost > 0 && !plugin.getPlayerPointsManager().hasPoints(ownerUuid, pointsCost)) {
            plugin.getMessageUtil().sendLang(player, "not-enough-points");
            return;
        }
        if (expCost > 0 && player.getLevel() < expCost) {
            plugin.getMessageUtil().sendLang(player, "not-enough-exp");
            return;
        }
        startUnlockProgress(player, ownerUuid, world.getName(), cx, cz, pointsCost, 0, expCost);
    }

    private String formatRemainingItems(ZoneCost zoneCost) {
        StringBuilder remaining = new StringBuilder();
        for (ItemRequirement req : zoneCost.items) {
            if (!req.isComplete()) {
                if (!remaining.isEmpty()) remaining.append(", ");
                remaining.append(req.remaining()).append("x ").append(formatMaterialName(req.material));
            }
        }
        return remaining.toString();
    }

    public void startUnlockProgress(Player player, UUID ownerUuid, String world, int cx, int cz,
                                    int pointsCost, double moneyCost, int expCost) {
        UnlockProgress progress = new UnlockProgress(player, ownerUuid, world, cx, cz, pointsCost, moneyCost, expCost);
        unlockProgress.put(player.getUniqueId(), progress);
        progress.start();
    }

    public void cancelProgress(UUID playerUuid) {
        UnlockProgress progress = unlockProgress.remove(playerUuid);
        if (progress != null) {
            progress.cancel();
        }
    }

    private void completeUnlockProgress(UnlockProgress p) {
        Player player = p.player;
        unlockProgress.remove(player.getUniqueId());
        if (!player.isOnline()) return;

        // Re-verify and deduct costs
        if (p.pointsCost > 0) {
            if (!plugin.getPlayerPointsManager().hasPoints(p.ownerUuid, p.pointsCost)) {
                plugin.getMessageUtil().sendLang(player, "not-enough-points");
                return;
            }
            plugin.getPlayerPointsManager().removePoints(p.ownerUuid, p.pointsCost);
        }
        if (p.moneyCost > 0 && plugin.getEconomy() != null) {
            if (!plugin.getEconomy().has(player, p.moneyCost)) {
                plugin.getMessageUtil().sendLang(player, "not-enough-money");
                return;
            }
            plugin.getEconomy().withdrawPlayer(player, p.moneyCost);
        }
        if (p.expCost > 0) {
            if (player.getLevel() < p.expCost) {
                plugin.getMessageUtil().sendLang(player, "not-enough-exp");
                return;
            }
            player.setLevel(player.getLevel() - p.expCost);
        }

        unlockChunk(p.world, p.chunkX, p.chunkZ, p.ownerUuid, p.pointsCost);
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.2f);
        plugin.getMessageUtil().sendLang(player, "chunk-unlocked");

        HomeData home = plugin.getHomeManager().getHome(p.ownerUuid);
        if (home != null) {
            plugin.getQuestManager().incrementProgress(p.ownerUuid, "unlock_chunks", 1);
        }
    }

    private static String formatBiomeName(String biome) {
        String[] parts = biome.toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return sb.toString();
    }

    private static String formatMaterialName(Material mat) {
        return formatBiomeName(mat.name());
    }

    public static class ItemRequirement {
        public final Material material;
        public final int required;
        public int deposited;

        public ItemRequirement(Material material, int required, int deposited) {
            this.material = material;
            this.required = required;
            this.deposited = deposited;
        }

        public boolean isComplete() {
            return deposited >= required;
        }

        public int remaining() {
            return Math.max(0, required - deposited);
        }
    }

    public static class ZoneCost {
        public final String zoneName;
        public final double moneyCost;
        public final long moneyDeposited;
        public final List<ItemRequirement> items;

        public ZoneCost(String zoneName, double moneyCost, long moneyDeposited, List<ItemRequirement> items) {
            this.zoneName = zoneName;
            this.moneyCost = moneyCost;
            this.moneyDeposited = moneyDeposited;
            this.items = items;
        }

        public boolean isBlocksComplete() {
            for (ItemRequirement req : items) {
                if (!req.isComplete()) return false;
            }
            return true;
        }

        public long moneyRemaining() {
            return Math.max(0L, (long) moneyCost - moneyDeposited);
        }

        public boolean isMoneyComplete() {
            return moneyRemaining() <= 0;
        }
    }

    private class UnlockProgress {
        private final Player player;
        private final UUID ownerUuid;
        private final String world;
        private final int chunkX;
        private final int chunkZ;
        private final int pointsCost;
        private final double moneyCost;
        private final int expCost;
        private int currentStep = 0;
        private final int totalSteps = 10;
        private BukkitRunnable task;

        UnlockProgress(Player player, UUID ownerUuid, String world, int chunkX, int chunkZ,
                       int pointsCost, double moneyCost, int expCost) {
            this.player = player;
            this.ownerUuid = ownerUuid;
            this.world = world;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.pointsCost = pointsCost;
            this.moneyCost = moneyCost;
            this.expCost = expCost;
        }

        void start() {
            task = new BukkitRunnable() {
                @Override
                public void run() {
                    if (!player.isOnline() || player.isDead()) {
                        cancel();
                        unlockProgress.remove(player.getUniqueId());
                        return;
                    }
                    if (currentStep >= totalSteps) {
                        cancel();
                        completeUnlockProgress(UnlockProgress.this);
                        return;
                    }
                    int filled = (int) ((double) currentStep / totalSteps * 10);
                    String bar = "<green>" + "|".repeat(filled) + "</green><gray>" + "|".repeat(10 - filled) + "</gray>";
                    Component actionBar = plugin.getMessageUtil().parse(
                            "<yellow>Unlocking chunk [" + chunkX + ", " + chunkZ + "] " + bar + " " + (currentStep * 10) + "%</yellow>");
                    player.sendActionBar(actionBar);
                    currentStep++;
                }
            };
            task.runTaskTimer(plugin, 0L, 3L);
        }

        void cancel() {
            if (task != null) {
                task.cancel();
            }
        }
    }
}
