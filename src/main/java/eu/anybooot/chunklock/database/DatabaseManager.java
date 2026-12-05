package eu.anybooot.chunklock.database;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import eu.anybooot.chunklock.ChunkLockPlugin;
import org.bukkit.Bukkit;

import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class DatabaseManager {

    private final ChunkLockPlugin plugin;
    private HikariDataSource dataSource;
    private ExecutorService asyncExecutor;
    private boolean useMySQL;

    public DatabaseManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
    }

    public void initialize() {
        asyncExecutor = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "chunklock-db-async");
            t.setDaemon(true);
            return t;
        });

        String type = plugin.getConfigManager().getDatabaseConfig().getString("type", "sqlite");
        useMySQL = type.equalsIgnoreCase("mysql");

        if (useMySQL) {
            initMySQL();
        } else {
            initSQLite();
        }

        createSchema();
    }

    private void initSQLite() {
        String fileName = plugin.getConfigManager().getDatabaseConfig().getString("sqlite.file", "data.db");
        String path = plugin.getDataFolder().getAbsolutePath() + File.separator + fileName;
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + path);
        config.setMaximumPoolSize(1);
        config.setMinimumIdle(1);
        config.setConnectionTimeout(30000);
        config.setIdleTimeout(600000);
        config.setMaxLifetime(1800000);
        dataSource = new HikariDataSource(config);
        plugin.getLogger().info("SQLite database initialized at " + path);
    }

    private void initMySQL() {
        var dbConfig = plugin.getConfigManager().getDatabaseConfig();
        String host = dbConfig.getString("host", "localhost");
        int port = dbConfig.getInt("port", 3306);
        String database = dbConfig.getString("database", "chunklock");
        String username = dbConfig.getString("username", "root");
        String password = dbConfig.getString("password", "");

        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:mysql://" + host + ":" + port + "/" + database + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC");
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(10);
        config.setMinimumIdle(5);
        config.setConnectionTimeout(30000);
        config.setIdleTimeout(600000);
        config.setMaxLifetime(1800000);
        config.addDataSourceProperty("cachePrepStmts", "true");
        config.addDataSourceProperty("prepStmtCacheSize", "250");
        config.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
        dataSource = new HikariDataSource(config);
        plugin.getLogger().info("MySQL database initialized: " + host + ":" + port + "/" + database);
    }

    private void createSchema() {
        String autoInc = useMySQL ? "INT PRIMARY KEY AUTO_INCREMENT" : "INTEGER PRIMARY KEY AUTOINCREMENT";
        try (Connection conn = getConnection()) {
                // Players table
                conn.prepareStatement(
                    "CREATE TABLE IF NOT EXISTS players (" +
                    "uuid VARCHAR(36) PRIMARY KEY," +
                    "name VARCHAR(32) NOT NULL," +
                    "first_join BIGINT NOT NULL," +
                    "last_seen BIGINT NOT NULL," +
                    "play_time BIGINT DEFAULT 0," +
                    "points BIGINT DEFAULT 0," +
                    "home_limit INT DEFAULT 3," +
                    "warp_limit INT DEFAULT 5," +
                    "visit_count INT DEFAULT 0," +
                    "review_count INT DEFAULT 0," +
                    "review_score DOUBLE DEFAULT 0," +
                    "last_review BIGINT DEFAULT 0," +
                    "last_login BIGINT DEFAULT 0," +
                    "is_banned INTEGER DEFAULT 0," +
                    "ban_reason VARCHAR(255)," +
                    "ban_expires BIGINT DEFAULT 0," +
                    "data TEXT" +
                    ")").execute();

                // Unlocked chunks table
                conn.prepareStatement(
                    "CREATE TABLE IF NOT EXISTS unlocked_chunks (" +
                    "id " + autoInc + "," +
                    "player_uuid VARCHAR(36) NOT NULL," +
                    "world VARCHAR(64) NOT NULL," +
                    "chunk_x INT NOT NULL," +
                    "chunk_z INT NOT NULL," +
                    "unlocked_at BIGINT NOT NULL," +
                    "cost INT DEFAULT 0," +
                    "UNIQUE (world, chunk_x, chunk_z)" +
                    ")").execute();

                // Partial chunk unlock progress table (deposited blocks)
                conn.prepareStatement(
                    "CREATE TABLE IF NOT EXISTS chunk_unlock_progress (" +
                    "world VARCHAR(64) NOT NULL," +
                    "chunk_x INT NOT NULL," +
                    "chunk_z INT NOT NULL," +
                    "material VARCHAR(64) NOT NULL," +
                    "deposited INT NOT NULL DEFAULT 0," +
                    "PRIMARY KEY (world, chunk_x, chunk_z, material)" +
                    ")").execute();

                // Homes table
                conn.prepareStatement(
                    "CREATE TABLE IF NOT EXISTS homes (" +
                    "id " + autoInc + "," +
                    "uuid VARCHAR(36) NOT NULL," +
                    "player_name VARCHAR(32) NOT NULL," +
                    "world VARCHAR(64) NOT NULL," +
                    "chunk_x INT NOT NULL," +
                    "chunk_z INT NOT NULL," +
                    "biome VARCHAR(64) NOT NULL," +
                    "created_at BIGINT NOT NULL," +
                    "last_seen BIGINT NOT NULL," +
                    "spawn_x DOUBLE DEFAULT 0," +
                    "spawn_y DOUBLE DEFAULT 0," +
                    "spawn_z DOUBLE DEFAULT 0," +
                    "friend_limit INT DEFAULT 5," +
                    "warp_limit INT DEFAULT 5," +
                    "nether_access INTEGER DEFAULT 0," +
                    "UNIQUE (uuid, player_name)" +
                    ")").execute();

                // Warps table
                conn.prepareStatement(
                    "CREATE TABLE IF NOT EXISTS warps (" +
                    "id " + autoInc + "," +
                    "owner_uuid VARCHAR(36) NOT NULL," +
                    "name VARCHAR(32) NOT NULL," +
                    "owner_name VARCHAR(32) NOT NULL," +
                    "world VARCHAR(64) NOT NULL," +
                    "x DOUBLE NOT NULL," +
                    "y DOUBLE NOT NULL," +
                    "z DOUBLE NOT NULL," +
                    "yaw FLOAT DEFAULT 0," +
                    "pitch FLOAT DEFAULT 0," +
                    "created_at BIGINT NOT NULL," +
                    "is_public INTEGER DEFAULT 1," +
                    "cost INT DEFAULT 0," +
                    "icon VARCHAR(64)," +
                    "UNIQUE (owner_uuid, name)" +
                    ")").execute();
                try {
                    conn.prepareStatement("ALTER TABLE warps ADD COLUMN icon VARCHAR(64)").execute();
                } catch (SQLException ignored) {}

                // Visits table
                conn.prepareStatement(
                    "CREATE TABLE IF NOT EXISTS visits (" +
                    "id " + autoInc + "," +
                    "visitor_uuid VARCHAR(36) NOT NULL," +
                    "owner_uuid VARCHAR(36) NOT NULL," +
                    "visited_at BIGINT NOT NULL," +
                    "duration BIGINT DEFAULT 0," +
                    "UNIQUE (visitor_uuid, owner_uuid)" +
                    ")").execute();

                // Team members table (friends)
                conn.prepareStatement(
                    "CREATE TABLE IF NOT EXISTS team_members (" +
                    "id " + autoInc + "," +
                    "owner_uuid VARCHAR(36) NOT NULL," +
                    "friend_uuid VARCHAR(36) NOT NULL," +
                    "joined_at BIGINT NOT NULL," +
                    "place_blocks INTEGER DEFAULT 1," +
                    "break_blocks INTEGER DEFAULT 1," +
                    "unlock_chunks INTEGER DEFAULT 1," +
                    "set_spawn INTEGER DEFAULT 0," +
                    "set_warps INTEGER DEFAULT 0," +
                    "delete_warps INTEGER DEFAULT 0," +
                    "edit_warps INTEGER DEFAULT 0," +
                    "buy_upgrades INTEGER DEFAULT 1," +
                    "manage_friends INTEGER DEFAULT 0," +
                    "manage_friend_permissions INTEGER DEFAULT 0," +
                    "manage_visitors INTEGER DEFAULT 0," +
                    "manage_visitor_permissions INTEGER DEFAULT 0," +
                    "manage_chunk_settings INTEGER DEFAULT 0," +
                    "send_chunk_points INTEGER DEFAULT 0," +
                    "interact INTEGER DEFAULT 1," +
                    "containers INTEGER DEFAULT 1," +
                    "doors INTEGER DEFAULT 1," +
                    "redstone INTEGER DEFAULT 1," +
                    "buckets INTEGER DEFAULT 1," +
                    "pickup_items INTEGER DEFAULT 1," +
                    "drop_items INTEGER DEFAULT 1," +
                    "kill_mobs INTEGER DEFAULT 1," +
                    "pvp INTEGER DEFAULT 1," +
                    "teleport INTEGER DEFAULT 1," +
                    "UNIQUE (owner_uuid, friend_uuid)" +
                    ")").execute();

                // Quest progress table
                conn.prepareStatement(
                    "CREATE TABLE IF NOT EXISTS quest_progress (" +
                    "id " + autoInc + "," +
                    "player_uuid VARCHAR(36) NOT NULL," +
                    "quest_key VARCHAR(64) NOT NULL," +
                    "progress INT DEFAULT 0," +
                    "completed INTEGER DEFAULT 0," +
                    "claimed INTEGER DEFAULT 0," +
                    "UNIQUE (player_uuid, quest_key)" +
                    ")").execute();

                // Quest rotation table
                conn.prepareStatement(
                    "CREATE TABLE IF NOT EXISTS quest_rotation (" +
                    "category VARCHAR(32) PRIMARY KEY," +
                    "period_key VARCHAR(32) NOT NULL," +
                    "quest_keys TEXT NOT NULL" +
                    ")").execute();

                // Upgrades table
                conn.prepareStatement(
                    "CREATE TABLE IF NOT EXISTS player_upgrades (" +
                    "id " + autoInc + "," +
                    "player_uuid VARCHAR(36) NOT NULL," +
                    "upgrade_key VARCHAR(64) NOT NULL," +
                    "level INT DEFAULT 1," +
                    "purchased_at BIGINT NOT NULL," +
                    "UNIQUE (player_uuid, upgrade_key)" +
                    ")").execute();

                // Reviews table
                conn.prepareStatement(
                    "CREATE TABLE IF NOT EXISTS reviews (" +
                    "id " + autoInc + "," +
                    "home_owner_uuid VARCHAR(36) NOT NULL," +
                    "voter_uuid VARCHAR(36) NOT NULL," +
                    "rating INT NOT NULL," +
                    "vote_type VARCHAR(16) NOT NULL," +
                    "comment VARCHAR(512)," +
                    "created_at BIGINT NOT NULL," +
                    "UNIQUE (home_owner_uuid, voter_uuid)" +
                    ")").execute();

                // Biome research table
                conn.prepareStatement(
                    "CREATE TABLE IF NOT EXISTS biome_research (" +
                    "id " + autoInc + "," +
                    "uuid VARCHAR(36) NOT NULL," +
                    "biome VARCHAR(64) NOT NULL," +
                    "researched_at BIGINT NOT NULL," +
                    "UNIQUE (uuid, biome)" +
                    ")").execute();

                // Nether portals table
                conn.prepareStatement(
                    "CREATE TABLE IF NOT EXISTS nether_portals (" +
                    "id " + autoInc + "," +
                    "uuid VARCHAR(36) NOT NULL," +
                    "overworld_x INT NOT NULL," +
                    "overworld_z INT NOT NULL," +
                    "nether_x INT NOT NULL," +
                    "nether_z INT NOT NULL," +
                    "created_at BIGINT NOT NULL," +
                    "UNIQUE (overworld_x, overworld_z)" +
                    ")").execute();

                // Visit bans table
                conn.prepareStatement(
                    "CREATE TABLE IF NOT EXISTS visit_bans (" +
                    "id " + autoInc + "," +
                    "home_owner_uuid VARCHAR(36) NOT NULL," +
                    "banned_uuid VARCHAR(36) NOT NULL," +
                    "UNIQUE (home_owner_uuid, banned_uuid)" +
                    ")").execute();

                // Player points table
                conn.prepareStatement(
                    "CREATE TABLE IF NOT EXISTS player_points (" +
                    "id " + autoInc + "," +
                    "player_uuid VARCHAR(36) NOT NULL UNIQUE," +
                    "points BIGINT DEFAULT 0" +
                    ")").execute();

                // Chunk settings table
                conn.prepareStatement(
                    "CREATE TABLE IF NOT EXISTS chunk_settings (" +
                    "id " + autoInc + "," +
                    "world VARCHAR(64) NOT NULL," +
                    "chunk_x INT NOT NULL," +
                    "chunk_z INT NOT NULL," +
                    "setting_key VARCHAR(64) NOT NULL," +
                    "setting_value TEXT," +
                    "UNIQUE (world, chunk_x, chunk_z, setting_key)" +
                    ")").execute();

                plugin.getLogger().info("Database schema created/verified.");
            } catch (SQLException e) {
                plugin.getLogger().severe("Failed to create database schema: " + e.getMessage());
                e.printStackTrace();
            }
    }

    public Connection getConnection() throws SQLException {
        return dataSource.getConnection();
    }

    public CompletableFuture<Void> runAsync(Runnable task) {
        return CompletableFuture.runAsync(task, asyncExecutor);
    }

    public ExecutorService getAsyncExecutor() {
        return asyncExecutor;
    }

    public CompletableFuture<Connection> getConnectionAsync() {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return getConnection();
            } catch (SQLException e) {
                throw new RuntimeException(e);
            }
        }, asyncExecutor);
    }

    public void close() {
        if (asyncExecutor != null) {
            asyncExecutor.shutdown();
        }
        if (dataSource != null) {
            dataSource.close();
        }
    }

    public boolean isMySQL() {
        return useMySQL;
    }

    public String upsertTail(String sqliteTail, String mysqlTail) {
        return useMySQL ? mysqlTail : sqliteTail;
    }

    public HikariDataSource getDataSource() {
        return dataSource;
    }
}
