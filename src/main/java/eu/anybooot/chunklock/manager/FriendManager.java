package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import eu.anybooot.chunklock.database.DatabaseManager;
import eu.anybooot.chunklock.model.TeamMember;
import org.bukkit.Bukkit;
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

public class FriendManager {

    private final ChunkLockPlugin plugin;
    private final DatabaseManager databaseManager;
    private final Map<UUID, List<TeamMember>> friends = new ConcurrentHashMap<>();
    private final Map<UUID, Map<UUID, Long>> pendingRequests = new ConcurrentHashMap<>();

    public FriendManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
        this.databaseManager = plugin.getDatabaseManager();
    }

    public void load() {
        loadAllFriends();
        plugin.getLogger().info("FriendManager loaded.");
    }

    public void saveAll() {
        saveAllFriends();
    }

    public void reload() {
        friends.clear();
        pendingRequests.clear();
        loadAllFriends();
    }

    public void cleanupExpiredRequests() {
        long now = System.currentTimeMillis();
        long expiry = 24 * 60 * 60 * 1000L; // 24 hours
        for (Map.Entry<UUID, Map<UUID, Long>> entry : pendingRequests.entrySet()) {
            entry.getValue().entrySet().removeIf(e -> now - e.getValue() > expiry);
        }
    }

    private void loadAllFriends() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "SELECT owner_uuid, friend_uuid, joined_at, place_blocks, break_blocks, unlock_chunks, " +
                    "set_spawn, set_warps, delete_warps, edit_warps, buy_upgrades, manage_friends, " +
                    "manage_friend_permissions, manage_visitors, manage_visitor_permissions, " +
                    "manage_chunk_settings, send_chunk_points, interact, containers, doors, redstone, " +
                    "buckets, pickup_items, drop_items, kill_mobs, pvp, teleport FROM team_members");
                ResultSet rs = ps.executeQuery();
                while (rs.next()) {
                    UUID ownerUuid = UUID.fromString(rs.getString("owner_uuid"));
                    UUID friendUuid = UUID.fromString(rs.getString("friend_uuid"));
                    long joinedAt = rs.getLong("joined_at");

                    TeamMember member = new TeamMember(friendUuid, joinedAt);
                    member.setPlaceBlocks(rs.getBoolean("place_blocks"));
                    member.setBreakBlocks(rs.getBoolean("break_blocks"));
                    member.setUnlockChunks(rs.getBoolean("unlock_chunks"));
                    member.setSetSpawn(rs.getBoolean("set_spawn"));
                    member.setSetWarps(rs.getBoolean("set_warps"));
                    member.setDeleteWarps(rs.getBoolean("delete_warps"));
                    member.setEditWarps(rs.getBoolean("edit_warps"));
                    member.setBuyUpgrades(rs.getBoolean("buy_upgrades"));
                    member.setManageFriends(rs.getBoolean("manage_friends"));
                    member.setManageFriendPermissions(rs.getBoolean("manage_friend_permissions"));
                    member.setManageVisitors(rs.getBoolean("manage_visitors"));
                    member.setManageVisitorPermissions(rs.getBoolean("manage_visitor_permissions"));
                    member.setManageChunkSettings(rs.getBoolean("manage_chunk_settings"));
                    member.setSendChunkPoints(rs.getBoolean("send_chunk_points"));
                    member.setInteract(rs.getBoolean("interact"));
                    member.setContainers(rs.getBoolean("containers"));
                    member.setDoors(rs.getBoolean("doors"));
                    member.setRedstone(rs.getBoolean("redstone"));
                    member.setBuckets(rs.getBoolean("buckets"));
                    member.setPickupItems(rs.getBoolean("pickup_items"));
                    member.setDropItems(rs.getBoolean("drop_items"));
                    member.setKillMobs(rs.getBoolean("kill_mobs"));
                    member.setPvp(rs.getBoolean("pvp"));
                    member.setTeleport(rs.getBoolean("teleport"));

                    friends.computeIfAbsent(ownerUuid, k -> new ArrayList<>()).add(member);
                }
                rs.close();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to load friends: " + e.getMessage());
            }
        });
    }

    private void saveAllFriends() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO team_members (owner_uuid, friend_uuid, joined_at, place_blocks, break_blocks, " +
                    "unlock_chunks, set_spawn, set_warps, delete_warps, edit_warps, buy_upgrades, manage_friends, " +
                    "manage_friend_permissions, manage_visitors, manage_visitor_permissions, " +
                    "manage_chunk_settings, send_chunk_points, interact, containers, doors, redstone, " +
                    "buckets, pickup_items, drop_items, kill_mobs, pvp, teleport) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                    "ON CONFLICT(owner_uuid, friend_uuid) DO UPDATE SET joined_at = excluded.joined_at, place_blocks = excluded.place_blocks, " +
                    "break_blocks = excluded.break_blocks, unlock_chunks = excluded.unlock_chunks, " +
                    "set_spawn = excluded.set_spawn, set_warps = excluded.set_warps, " +
                    "delete_warps = excluded.delete_warps, edit_warps = excluded.edit_warps, " +
                    "buy_upgrades = excluded.buy_upgrades, manage_friends = excluded.manage_friends, " +
                    "manage_friend_permissions = excluded.manage_friend_permissions, " +
                    "manage_visitors = excluded.manage_visitors, manage_visitor_permissions = excluded.manage_visitor_permissions, " +
                    "manage_chunk_settings = excluded.manage_chunk_settings, send_chunk_points = excluded.send_chunk_points, " +
                    "interact = excluded.interact, containers = excluded.containers, doors = excluded.doors, " +
                    "redstone = excluded.redstone, buckets = excluded.buckets, pickup_items = excluded.pickup_items, " +
                    "drop_items = excluded.drop_items, kill_mobs = excluded.kill_mobs, pvp = excluded.pvp, " +
                    "teleport = excluded.teleport");
                for (Map.Entry<UUID, List<TeamMember>> entry : friends.entrySet()) {
                    for (TeamMember member : entry.getValue()) {
                        ps.setString(1, entry.getKey().toString());
                        ps.setString(2, member.getUuid().toString());
                        ps.setLong(3, member.getJoinedAt());
                        ps.setBoolean(4, member.isPlaceBlocks());
                        ps.setBoolean(5, member.isBreakBlocks());
                        ps.setBoolean(6, member.isUnlockChunks());
                        ps.setBoolean(7, member.isSetSpawn());
                        ps.setBoolean(8, member.isSetWarps());
                        ps.setBoolean(9, member.isDeleteWarps());
                        ps.setBoolean(10, member.isEditWarps());
                        ps.setBoolean(11, member.isBuyUpgrades());
                        ps.setBoolean(12, member.isManageFriends());
                        ps.setBoolean(13, member.isManageFriendPermissions());
                        ps.setBoolean(14, member.isManageVisitors());
                        ps.setBoolean(15, member.isManageVisitorPermissions());
                        ps.setBoolean(16, member.isManageChunkSettings());
                        ps.setBoolean(17, member.isSendChunkPoints());
                        ps.setBoolean(18, member.isInteract());
                        ps.setBoolean(19, member.isContainers());
                        ps.setBoolean(20, member.isDoors());
                        ps.setBoolean(21, member.isRedstone());
                        ps.setBoolean(22, member.isBuckets());
                        ps.setBoolean(23, member.isPickupItems());
                        ps.setBoolean(24, member.isDropItems());
                        ps.setBoolean(25, member.isKillMobs());
                        ps.setBoolean(26, member.isPvp());
                        ps.setBoolean(27, member.isTeleport());
                        ps.addBatch();
                    }
                }
                ps.executeBatch();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to save friends: " + e.getMessage());
            }
        });
    }

    public List<TeamMember> getFriends(UUID ownerUuid) {
        return friends.getOrDefault(ownerUuid, new ArrayList<>());
    }

    public boolean isFriend(UUID ownerUuid, UUID friendUuid) {
        List<TeamMember> list = friends.get(ownerUuid);
        if (list == null) return false;
        for (TeamMember m : list) {
            if (m.getUuid().equals(friendUuid)) return true;
        }
        return false;
    }

    public TeamMember getMember(UUID ownerUuid, UUID friendUuid) {
        List<TeamMember> list = friends.get(ownerUuid);
        if (list == null) return null;
        for (TeamMember m : list) {
            if (m.getUuid().equals(friendUuid)) return m;
        }
        return null;
    }

    public void addFriend(UUID ownerUuid, UUID friendUuid) {
        friends.computeIfAbsent(ownerUuid, k -> new ArrayList<>())
            .add(new TeamMember(friendUuid, System.currentTimeMillis()));
    }

    public void removeFriend(UUID ownerUuid, UUID friendUuid) {
        List<TeamMember> list = friends.get(ownerUuid);
        if (list != null) {
            list.removeIf(m -> m.getUuid().equals(friendUuid));
        }
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "DELETE FROM team_members WHERE owner_uuid = ? AND friend_uuid = ?")) {
                ps.setString(1, ownerUuid.toString());
                ps.setString(2, friendUuid.toString());
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to remove friend from DB: " + e.getMessage());
            }
        });
    }

    public boolean hasPendingRequest(UUID from, UUID to) {
        Map<UUID, Long> requests = pendingRequests.get(to);
        return requests != null && requests.containsKey(from);
    }

    public void addPendingRequest(UUID from, UUID to) {
        pendingRequests.computeIfAbsent(to, k -> new HashMap<>()).put(from, System.currentTimeMillis());
    }

    public void removePendingRequest(UUID from, UUID to) {
        Map<UUID, Long> requests = pendingRequests.get(to);
        if (requests != null) {
            requests.remove(from);
        }
    }

    public int getFriendCount(UUID ownerUuid) {
        List<TeamMember> list = friends.get(ownerUuid);
        return list == null ? 0 : list.size();
    }

    public Player getOnlineFriend(UUID ownerUuid, String name) {
        List<TeamMember> list = friends.get(ownerUuid);
        if (list == null) return null;
        for (TeamMember m : list) {
            Player p = Bukkit.getPlayer(m.getUuid());
            if (p != null && p.getName().equalsIgnoreCase(name)) return p;
        }
        return null;
    }

    public void addFriend(UUID ownerUuid, String friendName) {
        Player friend = Bukkit.getPlayer(friendName);
        if (friend == null) {
            Player owner = Bukkit.getPlayer(ownerUuid);
            if (owner != null) plugin.getMessageUtil().sendLang(owner, "player-not-found");
            return;
        }
        if (friend.getUniqueId().equals(ownerUuid)) return;
        if (isFriend(ownerUuid, friend.getUniqueId())) {
            Player owner = Bukkit.getPlayer(ownerUuid);
            if (owner != null) plugin.getMessageUtil().sendLang(owner, "friend-already-friends", Map.of("player", friend.getName()));
            return;
        }
        addPendingRequest(ownerUuid, friend.getUniqueId());
        Player owner = Bukkit.getPlayer(ownerUuid);
        String ownerName = owner != null ? owner.getName() : "Someone";
        plugin.getMessageUtil().sendLang(friend, "friend-request-received", Map.of("player", ownerName));
    }

    public void removeFriend(UUID ownerUuid, String friendName) {
        Player friend = Bukkit.getPlayer(friendName);
        if (friend == null) {
            return;
        }
        removeFriend(ownerUuid, friend.getUniqueId());
    }

    public void acceptFriendRequest(UUID playerUuid, String fromName) {
        Player from = Bukkit.getPlayer(fromName);
        if (from == null) {
            return;
        }
        if (hasPendingRequest(from.getUniqueId(), playerUuid)) {
            addFriend(from.getUniqueId(), playerUuid);
            removePendingRequest(from.getUniqueId(), playerUuid);
            saveAll();
        }
    }

    public void declineFriendRequest(UUID playerUuid, String fromName) {
        Player from = Bukkit.getPlayer(fromName);
        if (from == null) {
            return;
        }
        removePendingRequest(from.getUniqueId(), playerUuid);
    }

    public void leaveTeam(UUID playerUuid) {
        for (Map.Entry<UUID, List<TeamMember>> entry : friends.entrySet()) {
            entry.getValue().removeIf(m -> m.getUuid().equals(playerUuid));
        }
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement("DELETE FROM team_members WHERE friend_uuid = ?")) {
                ps.setString(1, playerUuid.toString());
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to remove team member on leave: " + e.getMessage());
            }
        });
    }

    public void forceAddFriend(String ownerName, String friendName) {
        Player owner = Bukkit.getPlayer(ownerName);
        Player friend = Bukkit.getPlayer(friendName);
        if (owner == null || friend == null) {
            plugin.getLogger().warning("Player not found: " + ownerName + " or " + friendName);
            return;
        }
        addFriend(owner.getUniqueId(), friend.getUniqueId());
    }

    public void forceRemoveFriend(String ownerName, String friendName) {
        Player owner = Bukkit.getPlayer(ownerName);
        Player friend = Bukkit.getPlayer(friendName);
        if (owner == null || friend == null) {
            plugin.getLogger().warning("Player not found: " + ownerName + " or " + friendName);
            return;
        }
        removeFriend(owner.getUniqueId(), friend.getUniqueId());
    }
}
