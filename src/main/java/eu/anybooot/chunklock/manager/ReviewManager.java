package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import eu.anybooot.chunklock.database.DatabaseManager;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class ReviewManager {

    private final ChunkLockPlugin plugin;
    private final DatabaseManager databaseManager;
    private final Map<String, Map<UUID, Integer>> reviews = new ConcurrentHashMap<>();

    public ReviewManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
        this.databaseManager = plugin.getDatabaseManager();
    }

    public void load() {
        loadAllReviews();
        plugin.getLogger().info("ReviewManager loaded.");
    }

    public void reload() {
        reviews.clear();
        loadAllReviews();
    }

    private void loadAllReviews() {
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "SELECT home_owner_uuid, voter_uuid, rating FROM reviews");
                ResultSet rs = ps.executeQuery();
                while (rs.next()) {
                    UUID homeOwner = UUID.fromString(rs.getString("home_owner_uuid"));
                    UUID voter = UUID.fromString(rs.getString("voter_uuid"));
                    int rating = rs.getInt("rating");
                    reviews.computeIfAbsent(homeOwner.toString(), k -> new HashMap<>()).put(voter, rating);
                }
                rs.close();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to load reviews: " + e.getMessage());
            }
        });
    }

    public void addReview(UUID homeOwner, UUID voter, int rating) {
        addReview(homeOwner, voter, rating, rating > 0 ? "POSITIVE" : "NEGATIVE", "");
    }

    public void addReview(UUID homeOwner, UUID voter, int rating, String voteType, String comment) {
        reviews.computeIfAbsent(homeOwner.toString(), k -> new HashMap<>()).put(voter, rating);
        String sql = "INSERT INTO reviews (home_owner_uuid, voter_uuid, rating, vote_type, comment, created_at) VALUES (?, ?, ?, ?, ?, ?) " +
                databaseManager.upsertTail(
                        "ON CONFLICT(home_owner_uuid, voter_uuid) DO UPDATE SET rating = excluded.rating, vote_type = excluded.vote_type, comment = excluded.comment",
                        "ON DUPLICATE KEY UPDATE rating = VALUES(rating), vote_type = VALUES(vote_type), comment = VALUES(comment)");
        databaseManager.runAsync(() -> {
            try (Connection conn = databaseManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, homeOwner.toString());
                ps.setString(2, voter.toString());
                ps.setInt(3, rating);
                ps.setString(4, voteType);
                ps.setString(5, comment != null ? comment : "");
                ps.setLong(6, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to save review: " + e.getMessage());
            }
        });
    }

    public int getVote(UUID homeOwner, UUID voter) {
        Map<UUID, Integer> voterMap = reviews.get(homeOwner.toString());
        if (voterMap == null) return 0;
        Integer v = voterMap.get(voter);
        return v == null ? 0 : v;
    }

    public int getPositiveVotes(UUID homeOwner) {
        Map<UUID, Integer> voterMap = reviews.get(homeOwner.toString());
        if (voterMap == null) return 0;
        int count = 0;
        for (int v : voterMap.values()) if (v > 0) count++;
        return count;
    }

    public int getNegativeVotes(UUID homeOwner) {
        Map<UUID, Integer> voterMap = reviews.get(homeOwner.toString());
        if (voterMap == null) return 0;
        int count = 0;
        for (int v : voterMap.values()) if (v < 0) count++;
        return count;
    }

    public boolean hasVoted(UUID homeOwner, UUID voter) {
        Map<UUID, Integer> voterMap = reviews.get(homeOwner.toString());
        return voterMap != null && voterMap.containsKey(voter);
    }
}
