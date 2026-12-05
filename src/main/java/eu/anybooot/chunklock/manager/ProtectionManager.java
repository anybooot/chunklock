package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import eu.anybooot.chunklock.model.TeamMember;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;

import java.util.UUID;

public class ProtectionManager implements Listener {

    private final ChunkLockPlugin plugin;
    private static final String[] MEMBER_PERMISSIONS = {
        "place_blocks", "break_blocks", "unlock_chunks", "set_spawn", "set_warps",
        "delete_warps", "edit_warps", "buy_upgrades", "manage_friends",
        "manage_friend_permissions", "manage_visitors", "manage_visitor_permissions",
        "manage_chunk_settings", "send_chunk_points", "interact", "containers",
        "doors", "redstone", "buckets", "pickup_items", "drop_items",
        "kill_mobs", "pvp", "teleport"
    };

    public ProtectionManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getLogger().info("ProtectionManager loaded.");
    }

    public void reload() {
    }

    private boolean isChunkLockWorld(World world) {
        return plugin.getWorldManager().isChunkLockWorld(world);
    }

    public boolean canAccess(Player player, Location location, String permission, String visitorSetting) {
        if (player == null || location == null || location.getWorld() == null) return true;
        if (player.hasPermission("chunklock.bypass")) return true;
        if (!isChunkLockWorld(location.getWorld())) return true;

        World world = location.getWorld();
        int cx = location.getBlockX() >> 4;
        int cz = location.getBlockZ() >> 4;

        if (!plugin.getChunkManager().isUnlocked(world, cx, cz)) {
            return false;
        }

        UUID owner = plugin.getChunkManager().getChunkOwner(world, cx, cz);
        if (owner == null) return true;
        if (owner.equals(player.getUniqueId())) return true;

        TeamMember member = plugin.getFriendManager().getMember(owner, player.getUniqueId());
        if (member != null) {
            return permission == null || member.hasPermission(permission);
        }

        if (visitorSetting != null) {
            return plugin.getSettingsManager().getBooleanSetting(world, cx, cz, visitorSetting, false);
        }
        return false;
    }

    public boolean canInteract(Player player, Location location) {
        return canAccess(player, location, "interact", "visitor_interact");
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        if (!canAccess(player, event.getBlock().getLocation(), "place_blocks", null)) {
            event.setCancelled(true);
            player.sendActionBar(plugin.getMessageUtil().parse("<red>You cannot place blocks in this chunk!</red>"));
            return;
        }
        if (isChunkLockWorld(event.getBlock().getWorld())) {
            plugin.getQuestManager().incrementProgress(player.getUniqueId(), "place_blocks", 1);
        }
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (!canAccess(player, event.getBlock().getLocation(), "break_blocks", null)) {
            event.setCancelled(true);
            player.sendActionBar(plugin.getMessageUtil().parse("<red>You cannot break blocks in this chunk!</red>"));
            return;
        }
        if (isChunkLockWorld(event.getBlock().getWorld())) {
            plugin.getQuestManager().incrementProgress(player.getUniqueId(), "break_blocks", 1);
        }
    }

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (block == null) return;
        Player player = event.getPlayer();
        String typeName = block.getType().name();
        String perm = "interact";
        String visitorSetting = "visitor_interact";
        if (typeName.contains("DOOR") || typeName.contains("GATE") || typeName.contains("TRAPDOOR")) {
            perm = "doors";
            visitorSetting = "visitor_doors";
        } else if (typeName.contains("BUTTON") || typeName.contains("LEVER") || typeName.contains("PLATE")) {
            perm = "redstone";
            visitorSetting = "visitor_redstone";
        }
        if (!canAccess(player, block.getLocation(), perm, visitorSetting)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        Location loc = event.getInventory().getLocation();
        if (loc == null) return;
        if (!canAccess(player, loc, "containers", "visitor_containers")) {
            event.setCancelled(true);
            player.sendActionBar(plugin.getMessageUtil().parse("<red>You cannot open containers in this chunk!</red>"));
        }
    }

    @EventHandler
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (!isChunkLockWorld(event.getEntity().getWorld())) return;
        if (event.getDamager() instanceof Player attacker && event.getEntity() instanceof Player victim) {
            if (attacker.hasPermission("chunklock.bypass")) return;
            if (!canPvP(attacker, attacker.getLocation()) || !canPvP(victim, victim.getLocation())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onEntitySpawn(CreatureSpawnEvent event) {
        if (!isChunkLockWorld(event.getLocation().getWorld())) return;
        if (!canMobSpawn(event.getEntity(), event.getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onEntityTarget(EntityTargetEvent event) {
        if (!isChunkLockWorld(event.getEntity().getWorld())) return;
        if (event.getTarget() instanceof Player target && !canMobsTarget(target, target.getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockIgnite(BlockIgniteEvent event) {
        if (!isChunkLockWorld(event.getBlock().getWorld())) return;
        Location loc = event.getBlock().getLocation();
        if (!plugin.getSettingsManager().getBooleanSetting(loc.getWorld(), loc.getBlockX() >> 4, loc.getBlockZ() >> 4, "fire_spread", false)) {
            if (event.getCause() == BlockIgniteEvent.IgniteCause.SPREAD) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onEntityExplode(EntityExplodeEvent event) {
        if (!isChunkLockWorld(event.getLocation().getWorld())) return;
        Location loc = event.getLocation();
        if (!plugin.getSettingsManager().getBooleanSetting(loc.getWorld(), loc.getBlockX() >> 4, loc.getBlockZ() >> 4, "explosions", false)) {
            event.blockList().clear();
        }
    }

    @EventHandler
    public void onLeavesDecay(LeavesDecayEvent event) {
        if (!isChunkLockWorld(event.getBlock().getWorld())) return;
        Location loc = event.getBlock().getLocation();
        if (!plugin.getSettingsManager().getBooleanSetting(loc.getWorld(), loc.getBlockX() >> 4, loc.getBlockZ() >> 4, "leaf_decay", true)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onEntityInteract(PlayerInteractEntityEvent event) {
        if (!canAccess(event.getPlayer(), event.getRightClicked().getLocation(), "interact", "visitor_interact")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onVehicleEnter(VehicleEnterEvent event) {
        if (event.getEntered() instanceof Player player) {
            if (!canAccess(player, event.getVehicle().getLocation(), "interact", "visitor_interact")) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onVehicleExit(VehicleExitEvent event) {
        if (event.getExited() instanceof Player player) {
            if (!canAccess(player, event.getVehicle().getLocation(), "interact", "visitor_interact")) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        if (!canAccess(event.getPlayer(), event.getBlockClicked().getLocation(), "buckets", "visitor_buckets")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBucketFill(PlayerBucketFillEvent event) {
        if (!canAccess(event.getPlayer(), event.getBlockClicked().getLocation(), "buckets", "visitor_buckets")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onItemDrop(PlayerDropItemEvent event) {
        if (!canAccess(event.getPlayer(), event.getPlayer().getLocation(), "drop_items", null)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onItemPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player) {
            if (!canAccess(player, player.getLocation(), "pickup_items", null)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onPortal(PlayerPortalEvent event) {
        if (event.getPlayer() != null && !canAccess(event.getPlayer(), event.getFrom(), "teleport", "visitor_interact")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlayerMove(PlayerMoveEvent event) {
        Location to = event.getTo();
        if (to == null || to.getWorld() == null) return;
        Location from = event.getFrom();
        int fromCx = from.getBlockX() >> 4;
        int fromCz = from.getBlockZ() >> 4;
        int toCx = to.getBlockX() >> 4;
        int toCz = to.getBlockZ() >> 4;
        if (fromCx == toCx && fromCz == toCz) {
            return;
        }
        Player player = event.getPlayer();
        if (player.hasPermission("chunklock.bypass")) return;
        if (!isChunkLockWorld(to.getWorld())) return;

        if (!plugin.getChunkManager().isUnlocked(to.getWorld(), toCx, toCz)) {
            Location back = from.clone();
            back.setYaw(to.getYaw());
            back.setPitch(to.getPitch());
            event.setTo(back);
            player.sendActionBar(plugin.getMessageUtil().parse("<red>This chunk is locked! Click the glass wall to unlock it.</red>"));
        }
    }

    @EventHandler
    public void onVehicleMove(VehicleMoveEvent event) {
        Location to = event.getTo();
        Location from = event.getFrom();
        if (to.getWorld() == null || !isChunkLockWorld(to.getWorld())) return;
        int fromCx = from.getBlockX() >> 4;
        int fromCz = from.getBlockZ() >> 4;
        int toCx = to.getBlockX() >> 4;
        int toCz = to.getBlockZ() >> 4;
        if (fromCx == toCx && fromCz == toCz) return;
        if (plugin.getChunkManager().isUnlocked(to.getWorld(), toCx, toCz)) return;

        for (Entity passenger : event.getVehicle().getPassengers()) {
            if (passenger instanceof Player player && !player.hasPermission("chunklock.bypass")) {
                event.getVehicle().teleport(from);
                player.sendActionBar(plugin.getMessageUtil().parse("<red>This chunk is locked! Click the glass wall to unlock it.</red>"));
                return;
            }
        }
    }

    @EventHandler
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        Location to = event.getTo();
        if (to == null || to.getWorld() == null) return;
        if (event.getCause() != PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                && event.getCause() != PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT) {
            return;
        }
        Player player = event.getPlayer();
        if (player.hasPermission("chunklock.bypass")) return;
        if (!isChunkLockWorld(to.getWorld())) return;

        int toCx = to.getBlockX() >> 4;
        int toCz = to.getBlockZ() >> 4;
        if (!plugin.getChunkManager().isUnlocked(to.getWorld(), toCx, toCz)) {
            event.setCancelled(true);
            player.sendActionBar(plugin.getMessageUtil().parse("<red>You cannot teleport into a locked chunk!</red>"));
        }
    }

    private boolean canPvP(Player player, Location location) {
        World world = location.getWorld();
        if (!isChunkLockWorld(world)) return true;
        return plugin.getSettingsManager().getBooleanSetting(world, location.getBlockX() >> 4, location.getBlockZ() >> 4, "pvp", false);
    }

    private boolean canMobSpawn(Entity entity, Location location) {
        World world = location.getWorld();
        if (!isChunkLockWorld(world)) return true;
        return plugin.getSettingsManager().getBooleanSetting(world, location.getBlockX() >> 4, location.getBlockZ() >> 4, "mob_spawning", true);
    }

    private boolean canMobsTarget(Player player, Location location) {
        World world = location.getWorld();
        if (!isChunkLockWorld(world)) return true;
        return plugin.getSettingsManager().getBooleanSetting(world, location.getBlockX() >> 4, location.getBlockZ() >> 4, "mob_spawning", true);
    }

    public String[] getMemberPermissions() {
        return MEMBER_PERMISSIONS;
    }
}
