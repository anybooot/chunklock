package eu.anybooot.chunklock.placeholder;

import eu.anybooot.chunklock.ChunkLockPlugin;
import eu.anybooot.chunklock.model.HomeData;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.UUID;

public class ChunkLockExpansion extends PlaceholderExpansion {

    private final ChunkLockPlugin plugin;

    public ChunkLockExpansion(ChunkLockPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "chunklock";
    }

    @Override
    public String getAuthor() {
        return "eu.anybooot";
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public String onRequest(OfflinePlayer offlinePlayer, String params) {
        if (offlinePlayer == null || params == null || params.isEmpty()) {
            return "";
        }

        UUID uuid = offlinePlayer.getUniqueId();
        Player player = offlinePlayer.getPlayer();
        String lower = params.toLowerCase(Locale.ROOT);

        switch (lower) {
            case "points":
                return plugin.getPlayerPointsManager() != null
                        ? String.valueOf(plugin.getPlayerPointsManager().getPoints(uuid))
                        : "0";
            case "homes":
                return plugin.getHomeManager() != null
                        ? String.valueOf(plugin.getHomeManager().getHome(uuid) != null ? 1 : 0)
                        : "0";
            case "home_biome": {
                HomeData home = plugin.getHomeManager() != null ? plugin.getHomeManager().getHome(uuid) : null;
                return home != null && home.getBiome() != null ? home.getBiome() : "None";
            }
            case "home_world": {
                HomeData home = plugin.getHomeManager() != null ? plugin.getHomeManager().getHome(uuid) : null;
                return home != null && home.getWorld() != null ? home.getWorld() : "None";
            }
            case "home_x": {
                HomeData home = plugin.getHomeManager() != null ? plugin.getHomeManager().getHome(uuid) : null;
                return home != null ? String.valueOf(home.getChunkX()) : "0";
            }
            case "home_z": {
                HomeData home = plugin.getHomeManager() != null ? plugin.getHomeManager().getHome(uuid) : null;
                return home != null ? String.valueOf(home.getChunkZ()) : "0";
            }
            case "warps":
                return plugin.getWarpManager() != null
                        ? String.valueOf(plugin.getWarpManager().getPlayerWarps(uuid).size())
                        : "0";
            case "friends":
                return plugin.getFriendManager() != null
                        ? String.valueOf(plugin.getFriendManager().getFriendCount(uuid))
                        : "0";
            case "chunks":
            case "unlocked_chunks":
            case "unlockedchunks":
                return plugin.getChunkManager() != null
                        ? String.valueOf(plugin.getChunkManager().getUnlockedCount(uuid))
                        : "0";
            case "max_chunks": {
                if (plugin.getChunkManager() == null) return "0";
                int limit = plugin.getChunkManager().getChunkLimit(uuid);
                return limit == Integer.MAX_VALUE || limit <= 0 ? "Unlimited" : String.valueOf(limit);
            }
            case "quests":
                return plugin.getQuestManager() != null
                        ? String.valueOf(plugin.getQuestManager().getProgress(uuid, "default"))
                        : "0";
            case "visits": {
                String name = offlinePlayer.getName();
                return plugin.getVisitManager() != null && name != null
                        ? String.valueOf(plugin.getVisitManager().getVisitCount(name))
                        : "0";
            }
            case "level":
                return plugin.getUpgradeManager() != null
                        ? String.valueOf(plugin.getUpgradeManager().getLevel(uuid, "player_level"))
                        : "1";
            case "nether":
                return player != null && plugin.getUpgradeManager() != null
                        ? (plugin.getUpgradeManager().hasNetherAccess(player) ? "true" : "false")
                        : "false";
            case "difficulty":
                return plugin.getChunkUnlockManager() != null
                        ? plugin.getChunkUnlockManager().getDifficultyName()
                        : "MEDIUM";
            case "balance":
                if (plugin.getEconomy() != null) {
                    return plugin.getEconomy().format(plugin.getEconomy().getBalance(offlinePlayer));
                }
                return "0";
            case "chunk_unlocked":
                if (player == null || plugin.getChunkManager() == null) return "false";
                return plugin.getChunkManager().isUnlocked(
                        player.getWorld(),
                        player.getLocation().getBlockX() >> 4,
                        player.getLocation().getBlockZ() >> 4) ? "true" : "false";
            case "chunk_owner": {
                if (player == null || plugin.getChunkManager() == null) return "None";
                UUID owner = plugin.getChunkManager().getChunkOwner(
                        player.getWorld(),
                        player.getLocation().getBlockX() >> 4,
                        player.getLocation().getBlockZ() >> 4);
                if (owner == null) return "Locked";
                String ownerName = Bukkit.getOfflinePlayer(owner).getName();
                return ownerName != null ? ownerName : owner.toString();
            }
            case "chunk_biome": {
                if (player == null) return "Unknown";
                return player.getLocation().getBlock().getBiome().name();
            }
            case "chunk_cost_money": {
                if (player == null || plugin.getChunkUnlockManager() == null || plugin.getChunkManager() == null) {
                    return "0";
                }
                Chunk chunk = player.getLocation().getChunk();
                if (plugin.getChunkManager().isUnlocked(player.getWorld(), chunk.getX(), chunk.getZ())) {
                    return "0";
                }
                UUID adjOwner = plugin.getChunkManager().getAdjacentOwner(player.getWorld(), chunk.getX(), chunk.getZ());
                UUID costOwner = adjOwner != null ? adjOwner : uuid;
                var cost = plugin.getChunkUnlockManager().getZoneCost(
                        player.getWorld(), chunk.getX(), chunk.getZ(), player, costOwner);
                return String.valueOf((long) cost.moneyCost);
            }
            case "rank":
                return offlinePlayer.getName() != null ? offlinePlayer.getName() : "";
            default:
                String[] parts = lower.split("_", 2);
                if (parts.length > 1) {
                    String key = parts[0];
                    String subKey = parts[1];
                    switch (key) {
                        case "home":
                            return plugin.getHomeManager() != null
                                    ? (plugin.getHomeManager().getHome(uuid) != null ? "set" : "none")
                                    : "";
                        case "warp":
                            return plugin.getWarpManager() != null
                                    ? (plugin.getWarpManager().getWarp(subKey) != null ? "set" : "none")
                                    : "";
                    }
                }
                return "";
        }
    }

    @Override
    public String onPlaceholderRequest(Player player, String params) {
        return onRequest(player, params);
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public boolean canRegister() {
        return true;
    }
}

