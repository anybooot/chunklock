package eu.anybooot.chunklock.manager;

import eu.anybooot.chunklock.ChunkLockPlugin;
import io.papermc.paper.event.packet.PlayerChunkLoadEvent;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Display;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class BorderManager implements Listener {

    private static final int[][] CARDINAL = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private final ChunkLockPlugin plugin;
    // Edge key -> TextDisplay attached to that wall
    private final Map<String, TextDisplay> wallDisplays = new ConcurrentHashMap<>();
    // Player UUID -> set of edge keys currently visible to that player
    private final Map<UUID, Set<String>> playerVisibleEdges = new ConcurrentHashMap<>();
    // Player UUID -> set of block locations currently showing client-side glass wall
    private final Map<UUID, Set<Location>> playerFakeWalls = new ConcurrentHashMap<>();
    private BukkitTask refreshTask;

    public BorderManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        int interval = Math.max(10, plugin.getConfigManager().getConfig().getInt("chunk-unlock.hologram-update-interval", 20));
        refreshTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                refreshBordersForPlayer(player);
            }
        }, 20L, interval);
        plugin.getLogger().info("BorderManager loaded.");
    }

    public void reload() {
        if (refreshTask != null) {
            refreshTask.cancel();
            refreshTask = null;
        }
        removeAllDisplays();
        load();
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (event.getPlayer().isOnline()) {
                refreshBordersForPlayer(event.getPlayer(), true);
            }
        }, 15L);
    }

    @EventHandler
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (event.getPlayer().isOnline()) {
                refreshBordersForPlayer(event.getPlayer(), true);
            }
        }, 2L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (event.getPlayer().isOnline()) {
                refreshBordersForPlayer(event.getPlayer(), true);
            }
        }, 15L);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        clearFakeWallsForPlayer(event.getPlayer());
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (event.getPlayer().isOnline()) {
                refreshBordersForPlayer(event.getPlayer(), true);
            }
        }, 5L);
    }

    @EventHandler
    public void onPlayerChunkLoad(PlayerChunkLoadEvent event) {
        Player player = event.getPlayer();
        if (!plugin.getWorldManager().isChunkLockWorld(event.getWorld())) return;
        int cx = event.getChunk().getX();
        int cz = event.getChunk().getZ();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline() || !player.getWorld().equals(event.getWorld())) return;
            refreshBordersForPlayer(player, false);
            Set<Location> walls = playerFakeWalls.get(player.getUniqueId());
            if (walls == null || walls.isEmpty()) return;
            BlockData glassData = getBorderBlockData();
            Map<Location, BlockData> chunkUpdates = new HashMap<>();
            for (Location loc : walls) {
                if (loc.getWorld() != null && loc.getWorld().equals(event.getWorld())
                        && (loc.getBlockX() >> 4) == cx && (loc.getBlockZ() >> 4) == cz) {
                    chunkUpdates.put(loc, glassData);
                }
            }
            if (!chunkUpdates.isEmpty()) {
                player.sendMultiBlockChange(chunkUpdates);
            }
        }, 1L);
    }

    @EventHandler
    public void onPlayerMove(PlayerMoveEvent event) {
        if (event.getTo() == null) return;
        if (event.getFrom().getBlockX() == event.getTo().getBlockX()
                && event.getFrom().getBlockY() == event.getTo().getBlockY()
                && event.getFrom().getBlockZ() == event.getTo().getBlockZ()) {
            return;
        }
        // Refresh walls when crossing chunk boundaries or moving significantly
        if (event.getFrom().getChunk().getX() != event.getTo().getChunk().getX()
                || event.getFrom().getChunk().getZ() != event.getTo().getChunk().getZ()
                || Math.abs(event.getFrom().getBlockY() - event.getTo().getBlockY()) >= 3) {
            refreshBordersForPlayer(event.getPlayer(), false);
        }
    }

    public void refreshBordersForPlayer(Player player) {
        refreshBordersForPlayer(player, false);
    }

    public void refreshBordersForPlayer(Player player, boolean forceResend) {
        if (player == null || !player.isOnline()) return;
        World world = player.getWorld();
        if (!isChunkLockWorld(world)) {
            clearFakeWallsForPlayer(player);
            return;
        }

        boolean bordersEnabled = plugin.getConfigManager().getChunksConfig().getBoolean("borders.enabled", true);
        boolean showHolograms = plugin.getConfigManager().getConfig().getBoolean("chunk-unlock.show-holograms", true);
        int viewRange = plugin.getConfigManager().getConfig().getInt("chunk-unlock.hologram-view-range", 32);
        int chunkRadius = Math.max(1, Math.min(2, viewRange / 16));

        int pChunkX = player.getLocation().getBlockX() >> 4;
        int pChunkZ = player.getLocation().getBlockZ() >> 4;

        BlockData glassData = getBorderBlockData();

        Set<Location> newWallBlocks = new HashSet<>();
        Set<String> newEdges = new HashSet<>();
        Map<String, EdgeInfo> edgeInfos = new HashMap<>();

        for (int ux = pChunkX - chunkRadius; ux <= pChunkX + chunkRadius; ux++) {
            for (int uz = pChunkZ - chunkRadius; uz <= pChunkZ + chunkRadius; uz++) {
                if (!plugin.getChunkManager().isUnlocked(world, ux, uz)) {
                    continue;
                }
                UUID ownerUuid = plugin.getChunkManager().getChunkOwner(world, ux, uz);
                if (ownerUuid == null) continue;

                for (int[] d : CARDINAL) {
                    int nx = ux + d[0];
                    int nz = uz + d[1];
                    if (plugin.getChunkManager().isUnlocked(world, nx, nz)) {
                        continue;
                    }

                    String edgeKey = edgeKey(world.getName(), ux, uz, nx, nz);
                    newEdges.add(edgeKey);
                    edgeInfos.put(edgeKey, new EdgeInfo(ux, uz, nx, nz, d[0], d[1], ownerUuid));

                    if (bordersEnabled) {
                        collectEdgeWallBlocks(world, nx, nz, d[0], d[1], newWallBlocks);
                    }
                }
            }
        }

        // Restore any old fake blocks no longer on an active border
        Set<Location> oldWallBlocks = playerFakeWalls.getOrDefault(player.getUniqueId(), Set.of());
        Map<Location, BlockData> restoreBlocks = new HashMap<>();
        for (Location oldLoc : oldWallBlocks) {
            if (!newWallBlocks.contains(oldLoc) && oldLoc.getWorld() != null && oldLoc.getWorld().equals(world)) {
                restoreBlocks.put(oldLoc, oldLoc.getBlock().getBlockData());
            }
        }
        if (!restoreBlocks.isEmpty()) {
            player.sendMultiBlockChange(restoreBlocks);
        }

        // Send newly added fake glass wall blocks (or all when forceResend is true)
        Map<Location, BlockData> sendBlocks = new HashMap<>();
        for (Location loc : newWallBlocks) {
            if (forceResend || !oldWallBlocks.contains(loc)) {
                sendBlocks.put(loc, glassData);
            }
        }
        if (!sendBlocks.isEmpty()) {
            player.sendMultiBlockChange(sendBlocks);
        }
        playerFakeWalls.put(player.getUniqueId(), newWallBlocks);

        // Update wall-attached holograms
        if (showHolograms) {
            for (Map.Entry<String, EdgeInfo> entry : edgeInfos.entrySet()) {
                EdgeInfo info = entry.getValue();
                String text = plugin.getChunkUnlockManager().buildWallHologramText(
                        world, info.nx, info.nz, player, info.ownerUuid);
                spawnOrUpdateWallHologram(world, entry.getKey(), info, player, text);
            }
        }

        playerVisibleEdges.put(player.getUniqueId(), newEdges);
        cleanupUnusedWallDisplays();
    }

    public void refreshClickedBlock(Player player, Location loc) {
        if (player == null || !player.isOnline() || loc == null) return;
        Set<Location> walls = playerFakeWalls.get(player.getUniqueId());
        if (walls != null && walls.contains(loc)) {
            BlockData glassData = getBorderBlockData();
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) {
                    Set<Location> currentWalls = playerFakeWalls.get(player.getUniqueId());
                    if (currentWalls != null && currentWalls.contains(loc)) {
                        player.sendBlockChange(loc, glassData);
                    }
                }
            }, 1L);
        }
    }

    private void collectEdgeWallBlocks(World world, int nx, int nz, int dx, int dz, Set<Location> out) {
        int baseX = nx << 4;
        int baseZ = nz << 4;
        int minY = world.getMinHeight();
        int maxY = world.getMaxHeight();

        for (int i = 0; i < 16; i++) {
            int bx;
            int bz;
            if (dx == 1) {
                bx = baseX;
                bz = baseZ + i;
            } else if (dx == -1) {
                bx = baseX + 15;
                bz = baseZ + i;
            } else if (dz == 1) {
                bx = baseX + i;
                bz = baseZ;
            } else {
                bx = baseX + i;
                bz = baseZ + 15;
            }

            if (!world.isChunkLoaded(bx >> 4, bz >> 4)) continue;

            for (int y = minY; y < maxY; y++) {
                Block block = world.getBlockAt(bx, y, bz);
                Material type = block.getType();
                if (type.isAir() || block.isPassable()) {
                    out.add(block.getLocation());
                }
            }
        }
    }

    private void spawnOrUpdateWallHologram(World world, String edgeKey, EdgeInfo info, Player viewer, String hologramText) {
        TextDisplay existing = wallDisplays.get(edgeKey);
        if (existing != null && existing.isValid()) {
            existing.text(plugin.getMessageUtil().parse(hologramText));
            return;
        }

        double hx;
        double hz;
        float yaw;
        int sampleX;
        int sampleZ;

        if (info.dx == 1) {
            hx = (info.nx << 4) - 0.02;
            hz = (info.uz << 4) + 8.0;
            yaw = 90.0f;
            sampleX = info.nx << 4;
            sampleZ = (info.uz << 4) + 8;
        } else if (info.dx == -1) {
            hx = (info.nx << 4) + 16.02;
            hz = (info.uz << 4) + 8.0;
            yaw = -90.0f;
            sampleX = (info.nx << 4) + 15;
            sampleZ = (info.uz << 4) + 8;
        } else if (info.dz == 1) {
            hx = (info.ux << 4) + 8.0;
            hz = (info.nz << 4) - 0.02;
            yaw = 180.0f;
            sampleX = (info.ux << 4) + 8;
            sampleZ = info.nz << 4;
        } else {
            hx = (info.ux << 4) + 8.0;
            hz = (info.nz << 4) + 16.02;
            yaw = 0.0f;
            sampleX = (info.ux << 4) + 8;
            sampleZ = (info.nz << 4) + 15;
        }

        int groundY = world.getHighestBlockYAt(sampleX, sampleZ);
        int playerY = viewer.getLocation().getBlockY();
        double hy = (playerY < groundY - 2 ? playerY + 1.8 : groundY + 2.4);

        Location loc = new Location(world, hx, hy, hz, yaw, 0.0f);
        TextDisplay display = (TextDisplay) world.spawnEntity(loc, EntityType.TEXT_DISPLAY);
        display.text(plugin.getMessageUtil().parse(hologramText));
        display.setBillboard(Display.Billboard.FIXED);
        display.setPersistent(false);
        display.setSeeThrough(false);
        display.setShadowed(true);
        display.setDefaultBackground(false);
        display.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));

        wallDisplays.put(edgeKey, display);
    }

    private void cleanupUnusedWallDisplays() {
        Set<String> active = new HashSet<>();
        for (Set<String> set : playerVisibleEdges.values()) {
            active.addAll(set);
        }
        wallDisplays.entrySet().removeIf(entry -> {
            if (!active.contains(entry.getKey())) {
                TextDisplay d = entry.getValue();
                if (d != null && d.isValid()) {
                    d.remove();
                }
                return true;
            }
            return false;
        });
    }

    public void onChunkUnlocked(World world, int chunkX, int chunkZ) {
        if (world == null) return;
        removeBorderDisplay(world, chunkX, chunkZ);
        for (Player player : world.getPlayers()) {
            refreshBordersForPlayer(player);
        }
    }

    public void spawnBorderDisplay(World world, int chunkX, int chunkZ, Player viewer, String hologramText) {
        if (world == null || viewer == null) return;
        refreshBordersForPlayer(viewer);
        spawnBorderParticles(world, chunkX, chunkZ, viewer);
    }

    public void spawnBorderParticles(World world, int chunkX, int chunkZ, Player viewer) {
        if (!plugin.getConfigManager().getConfig().getBoolean("chunk-unlock.use-particles", true)) return;
        String particleName = plugin.getConfigManager().getConfig().getString("chunk-unlock.particle-type", "END_ROD");
        Particle particle;
        try {
            particle = Particle.valueOf(particleName.toUpperCase());
        } catch (IllegalArgumentException e) {
            particle = Particle.END_ROD;
        }
        int minX = chunkX << 4;
        int minZ = chunkZ << 4;
        int baseY = viewer.getLocation().getBlockY() + 1;
        for (int i = 0; i <= 16; i += 2) {
            viewer.spawnParticle(particle, minX + i, baseY, minZ, 1, 0, 0, 0, 0);
            viewer.spawnParticle(particle, minX + i, baseY, minZ + 16, 1, 0, 0, 0, 0);
            viewer.spawnParticle(particle, minX, baseY, minZ + i, 1, 0, 0, 0, 0);
            viewer.spawnParticle(particle, minX + 16, baseY, minZ + i, 1, 0, 0, 0, 0);
        }
    }

    public void removeBorderDisplay(World world, int chunkX, int chunkZ) {
        if (world == null) return;
        String suffix = "->" + chunkX + ":" + chunkZ;
        String prefix = world.getName() + ":";
        wallDisplays.entrySet().removeIf(entry -> {
            if (entry.getKey().startsWith(prefix) && entry.getKey().endsWith(suffix)) {
                TextDisplay d = entry.getValue();
                if (d != null && d.isValid()) {
                    d.remove();
                }
                return true;
            }
            return false;
        });
    }

    public void removeAllDisplaysForPlayer(Player player) {
        if (player != null) {
            clearFakeWallsForPlayer(player);
            removeAllDisplaysForPlayer(player.getUniqueId());
        }
    }

    public void removeAllDisplaysForPlayer(UUID uuid) {
        Player p = Bukkit.getPlayer(uuid);
        if (p != null) {
            clearFakeWallsForPlayer(p);
        } else {
            playerFakeWalls.remove(uuid);
        }
        playerVisibleEdges.remove(uuid);
        cleanupUnusedWallDisplays();
    }

    private void clearFakeWallsForPlayer(Player player) {
        Set<Location> walls = playerFakeWalls.remove(player.getUniqueId());
        if (walls != null && player.isOnline()) {
            Map<Location, BlockData> restore = new HashMap<>();
            for (Location loc : walls) {
                if (loc.getWorld() != null && loc.getWorld().equals(player.getWorld())) {
                    restore.put(loc, loc.getBlock().getBlockData());
                }
            }
            if (!restore.isEmpty()) {
                player.sendMultiBlockChange(restore);
            }
        }
    }

    public void removeAllDisplays() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            clearFakeWallsForPlayer(p);
        }
        for (TextDisplay display : wallDisplays.values()) {
            if (display != null && display.isValid()) {
                display.remove();
            }
        }
        wallDisplays.clear();
        playerVisibleEdges.clear();
        playerFakeWalls.clear();
    }

    private BlockData getBorderBlockData() {
        String matName = plugin.getConfigManager().getConfig().getString("chunk-unlock.border-material",
                plugin.getConfigManager().getChunksConfig().getString("borders.material", "GRAY_STAINED_GLASS"));
        Material mat = Material.matchMaterial(matName);
        if (mat == null || !mat.isBlock()) {
            mat = Material.GRAY_STAINED_GLASS;
        }
        return Bukkit.createBlockData(mat);
    }

    private boolean isChunkLockWorld(World world) {
        return plugin.getWorldManager().isChunkLockWorld(world);
    }

    private static String edgeKey(String world, int ux, int uz, int nx, int nz) {
        return world + ":" + ux + ":" + uz + "->" + nx + ":" + nz;
    }

    private record EdgeInfo(int ux, int uz, int nx, int nz, int dx, int dz, UUID ownerUuid) {
    }
}
