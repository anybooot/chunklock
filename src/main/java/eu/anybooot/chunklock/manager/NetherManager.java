package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

public class NetherManager implements Listener {

    private final ChunkLockPlugin plugin;
    private final Map<UUID, Long> portalCooldowns = new HashMap<>();
    private final Executor asyncExecutor;

    public NetherManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
        this.asyncExecutor = plugin.getDatabaseManager().getAsyncExecutor();
    }

    public void load() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getLogger().info("NetherManager loaded.");
    }

    public void reload() {
        portalCooldowns.clear();
    }

    public void maintainPortalLinks() {
        // Portal links are maintained dynamically on portal use
    }

    @EventHandler
    public void onPortal(PlayerPortalEvent event) {
        if (!plugin.getModuleManager().isEnabled("nether")) {
            return;
        }
        Player player = event.getPlayer();
        World from = event.getFrom().getWorld();
        World to = event.getTo().getWorld();

        World overworld = plugin.getWorldManager().getOverworld();
        World nether = plugin.getWorldManager().getNetherWorld();

        if (overworld == null || nether == null) {
            return;
        }

        if (from.equals(overworld) && to.equals(nether)) {
            event.setCancelled(true);
            handlePortalTravel(player, event.getFrom(), nether, true);
        } else if (from.equals(nether) && to.equals(overworld)) {
            event.setCancelled(true);
            handlePortalTravel(player, event.getFrom(), overworld, false);
        }
    }

    @EventHandler
    public void onPortalClick(PlayerInteractEvent event) {
        if (!plugin.getModuleManager().isEnabled("nether")) {
            return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null) {
            return;
        }
        if (block.getType() != org.bukkit.Material.NETHER_PORTAL &&
            block.getType() != org.bukkit.Material.END_PORTAL) {
            return;
        }

        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        long now = System.currentTimeMillis();
        Long last = portalCooldowns.get(uuid);
        if (last != null && now - last < 1000) {
            return;
        }
        portalCooldowns.put(uuid, now);

        World current = player.getWorld();
        World overworld = plugin.getWorldManager().getOverworld();
        World nether = plugin.getWorldManager().getNetherWorld();

        if (overworld == null || nether == null) {
            return;
        }

        if (current.equals(overworld)) {
            if (requiresNetherAccess()) {
                boolean hasAccess = plugin.getUpgradeManager() != null &&
                    plugin.getUpgradeManager().hasNetherAccess(player);
                if (!hasAccess && !player.hasPermission("chunklock.bypass")) {
                    plugin.getMessageUtil().sendMessage(player,
                        "<red>Trebuie să cumpărați upgrade-ul nether_access pentru a intra în Nether!</red>");
                    event.setCancelled(true);
                    return;
                }
            }
            handlePortalTravel(player, player.getLocation(), nether, true);
        } else if (current.equals(nether)) {
            handlePortalTravel(player, player.getLocation(), overworld, false);
        }
    }

    private boolean requiresNetherAccess() {
        return plugin.getConfigManager().getConfig().getBoolean("nether.require-upgrade", true);
    }

    private void handlePortalTravel(Player player, Location from, World targetWorld, boolean toNether) {
        UUID uuid = player.getUniqueId();
        int fromX = from.getBlockX();
        int fromZ = from.getBlockZ();

        CompletableFuture.supplyAsync(() -> {
            try (Connection conn = plugin.getDatabaseManager().getConnection()) {
                PreparedStatement ps;
                if (toNether) {
                    ps = conn.prepareStatement(
                        "SELECT nether_x, nether_z FROM nether_portals WHERE overworld_x = ? AND overworld_z = ?");
                } else {
                    ps = conn.prepareStatement(
                        "SELECT overworld_x, overworld_z FROM nether_portals WHERE nether_x = ? AND nether_z = ?");
                }
                ps.setInt(1, fromX >> 4);
                ps.setInt(2, fromZ >> 4);
                ResultSet rs = ps.executeQuery();
                if (rs.next()) {
                    int tx = rs.getInt(1);
                    int tz = rs.getInt(2);
                    rs.close();
                    ps.close();
                    return new int[]{tx, tz};
                }
                rs.close();
                ps.close();
                return null;
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to look up portal link: " + e.getMessage());
                return null;
            }
        }, plugin.getDatabaseManager().getAsyncExecutor()).thenAcceptAsync(link -> {
            int targetX, targetZ;
            if (link != null) {
                targetX = link[0];
                targetZ = link[1];
            } else {
                targetX = toNether ? (fromX >> 3) : (fromX << 3);
                targetZ = toNether ? (fromZ >> 3) : (fromZ << 3);
                savePortalLink(player.getUniqueId(), fromX >> 4, fromZ >> 4, targetX >> 4, targetZ >> 4);
            }

            final int fx = targetX;
            final int fz = targetZ;
            Bukkit.getScheduler().runTask(plugin, () -> {
                Location target = new Location(targetWorld, fx * 16 + 8, 64, fz * 16 + 8);
                Location safeTarget = findSafeLocation(targetWorld, target);
                player.teleport(safeTarget, TeleportCause.NETHER_PORTAL);
            });
        }, asyncExecutor);
    }

    private Location findSafeLocation(World world, Location location) {
        for (int y = location.getBlockY(); y < location.getBlockY() + 64; y++) {
            Location check = new Location(world, location.getX(), y, location.getZ());
            Block block = check.getBlock();
            Location aboveLoc = check.clone();
            aboveLoc.add(0, 1, 0);
            Block above = aboveLoc.getBlock();
            Location above2Loc = check.clone();
            above2Loc.add(0, 2, 0);
            Block above2 = above2Loc.getBlock();
            if (block.getType().isSolid() &&
                above.getType() == org.bukkit.Material.AIR &&
                above2.getType() == org.bukkit.Material.AIR) {
                check.add(0.5, 1, 0.5);
                return check;
            }
        }
        return location;
    }

    private void savePortalLink(UUID uuid, int owX, int owZ, int nhX, int nhZ) {
        String sql = "INSERT INTO nether_portals (uuid, overworld_x, overworld_z, nether_x, nether_z, created_at) " +
                "VALUES (?, ?, ?, ?, ?, ?) " +
                plugin.getDatabaseManager().upsertTail(
                        "ON CONFLICT(overworld_x, overworld_z) DO UPDATE SET nether_x = excluded.nether_x, nether_z = excluded.nether_z",
                        "ON DUPLICATE KEY UPDATE nether_x = VALUES(nether_x), nether_z = VALUES(nether_z)");
        plugin.getDatabaseManager().runAsync(() -> {
            try (Connection conn = plugin.getDatabaseManager().getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.setInt(2, owX);
                ps.setInt(3, owZ);
                ps.setInt(4, nhX);
                ps.setInt(5, nhZ);
                ps.setLong(6, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to save portal link: " + e.getMessage());
            }
        });
    }

    public void removePortalLink(int overworldX, int overworldZ) {
        plugin.getDatabaseManager().runAsync(() -> {
            try (Connection conn = plugin.getDatabaseManager().getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "DELETE FROM nether_portals WHERE overworld_x = ? AND overworld_z = ?");
                ps.setInt(1, overworldX);
                ps.setInt(2, overworldZ);
                ps.executeUpdate();
                ps.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to remove portal link: " + e.getMessage());
            }
        });
    }
}
