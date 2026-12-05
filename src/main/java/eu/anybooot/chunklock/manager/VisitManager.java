package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import eu.anybooot.chunklock.database.DatabaseManager;
import eu.anybooot.chunklock.model.HomeData;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class VisitManager {

    private final ChunkLockPlugin plugin;
    private final DatabaseManager databaseManager;
    private final Map<UUID, List<String>> visitorBans = new ConcurrentHashMap<>();
    private final Map<String, Integer> homeVisits = new ConcurrentHashMap<>();

    public VisitManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
        this.databaseManager = plugin.getDatabaseManager();
    }

    public void load() {
        loadAllBans();
        plugin.getLogger().info("VisitManager loaded.");
    }

    public void saveAll() {
        saveAllBans();
    }

    public void reload() {
        visitorBans.clear();
        homeVisits.clear();
        loadAllBans();
    }

    private void loadAllBans() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "SELECT home_owner_uuid, banned_uuid FROM visit_bans");
                ResultSet rs = ps.executeQuery();
                while (rs.next()) {
                    UUID homeOwner = UUID.fromString(rs.getString("home_owner_uuid"));
                    UUID banned = UUID.fromString(rs.getString("banned_uuid"));
                    visitorBans.computeIfAbsent(homeOwner, k -> new ArrayList<>()).add(banned.toString());
                }
                rs.close();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to load visit bans: " + e.getMessage());
            }
        });
    }

    private void saveAllBans() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO visit_bans (home_owner_uuid, banned_uuid) VALUES (?, ?) " +
                    "ON CONFLICT(home_owner_uuid, banned_uuid) DO UPDATE SET banned_uuid = excluded.banned_uuid");
                for (Map.Entry<UUID, List<String>> entry : visitorBans.entrySet()) {
                    for (String banned : entry.getValue()) {
                        ps.setString(1, entry.getKey().toString());
                        ps.setString(2, banned);
                        ps.addBatch();
                    }
                }
                ps.executeBatch();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to save visit bans: " + e.getMessage());
            }
        });
    }

    public boolean isBanned(UUID homeOwner, UUID player) {
        List<String> bans = visitorBans.get(homeOwner);
        return bans != null && bans.contains(player.toString());
    }

    public void banPlayer(UUID homeOwner, UUID player) {
        visitorBans.computeIfAbsent(homeOwner, k -> new ArrayList<>()).add(player.toString());
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO visit_bans (home_owner_uuid, banned_uuid) VALUES (?, ?) " +
                    "ON CONFLICT(home_owner_uuid, banned_uuid) DO UPDATE SET banned_uuid = excluded.banned_uuid");
                ps.setString(1, homeOwner.toString());
                ps.setString(2, player.toString());
                ps.executeUpdate();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to ban player: " + e.getMessage());
            }
        });
    }

    public void unbanPlayer(UUID homeOwner, UUID player) {
        List<String> bans = visitorBans.get(homeOwner);
        if (bans != null) bans.remove(player.toString());
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "DELETE FROM visit_bans WHERE home_owner_uuid = ? AND banned_uuid = ?");
                ps.setString(1, homeOwner.toString());
                ps.setString(2, player.toString());
                ps.executeUpdate();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to unban player: " + e.getMessage());
            }
        });
    }

    public List<String> getBans(UUID homeOwner) {
        return visitorBans.getOrDefault(homeOwner, new ArrayList<>());
    }

    public void recordVisit(String homeOwnerName) {
        homeVisits.merge(homeOwnerName, 1, Integer::sum);
    }

    public int getVisitCount(String homeOwnerName) {
        return homeVisits.getOrDefault(homeOwnerName, 0);
    }

    public void kickVisitor(Player visitor, Location spawn) {
        visitor.teleport(spawn);
    }

    public void visitHome(Player visitor, String homeOwnerName) {
        HomeData home = null;
        Player homeOwner = Bukkit.getPlayer(homeOwnerName);
        if (homeOwner != null) {
            home = plugin.getHomeManager().getHome(homeOwner.getUniqueId());
        } else {
            for (HomeData h : plugin.getHomeManager().getAllHomes()) {
                if (h.getPlayerName() != null && h.getPlayerName().equalsIgnoreCase(homeOwnerName)) {
                    home = h;
                    break;
                }
            }
        }
        if (home == null) {
            plugin.getMessageUtil().sendMessage(visitor, "<red>That player doesn't have a chunk!</red>");
            return;
        }
        if (isBanned(home.getUuid(), visitor.getUniqueId())) {
            plugin.getMessageUtil().sendMessage(visitor, "<red>You are banned from visiting this chunk!</red>");
            return;
        }
        Location spawn = plugin.getHomeManager().getResolvedSpawnLocation(home);
        if (spawn == null) {
            plugin.getMessageUtil().sendMessage(visitor, "<red>Chunk world not found!</red>");
            return;
        }
        visitor.teleport(spawn);
        recordVisit(home.getPlayerName() != null ? home.getPlayerName() : homeOwnerName);
        plugin.getMessageUtil().sendMessage(visitor, "<green>Teleported to " + homeOwnerName + "'s chunk!</green>");
    }

    public void kickVisitor(UUID homeOwnerUuid, String visitorName) {
        Player visitor = Bukkit.getPlayer(visitorName);
        if (visitor == null) {
            return;
        }
        HomeData visitorHome = plugin.getHomeManager().getHome(visitor.getUniqueId());
        Location spawn = visitorHome != null && visitorHome.getSpawnLocation() != null
                ? visitorHome.getSpawnLocation()
                : Bukkit.getWorlds().get(0).getSpawnLocation();
        kickVisitor(visitor, spawn);
    }

    public void banVisitor(UUID homeOwnerUuid, String visitorName) {
        Player visitor = Bukkit.getPlayer(visitorName);
        if (visitor == null) {
            plugin.getLogger().warning("Player not found: " + visitorName);
            return;
        }
        banPlayer(homeOwnerUuid, visitor.getUniqueId());
    }

    public void unbanVisitor(UUID homeOwnerUuid, String visitorName) {
        Player visitor = Bukkit.getPlayer(visitorName);
        if (visitor == null) {
            plugin.getLogger().warning("Player not found: " + visitorName);
            return;
        }
        unbanPlayer(homeOwnerUuid, visitor.getUniqueId());
    }
}
