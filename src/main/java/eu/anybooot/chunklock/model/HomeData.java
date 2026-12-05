package eu.anybooot.chunklock.model;

import org.bukkit.Location;
import org.bukkit.World;

import java.util.UUID;

public class HomeData {

    private int id;
    private UUID uuid;
    private String playerName;
    private String world;
    private int chunkX;
    private int chunkZ;
    private String biome;
    private long createdAt;
    private long lastSeen;
    private Location spawnLocation;
    private int friendLimit;
    private int warpLimit;
    private boolean netherAccess;

    public HomeData() {
    }

    public HomeData(UUID uuid, String playerName, String world, int chunkX, int chunkZ, String biome) {
        this.uuid = uuid;
        this.playerName = playerName;
        this.world = world;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.biome = biome;
        this.createdAt = System.currentTimeMillis();
        this.lastSeen = System.currentTimeMillis();
        this.friendLimit = 5;
        this.warpLimit = 5;
        this.netherAccess = false;
    }

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public UUID getUuid() {
        return uuid;
    }

    public void setUuid(UUID uuid) {
        this.uuid = uuid;
    }

    public String getPlayerName() {
        return playerName;
    }

    public void setPlayerName(String playerName) {
        this.playerName = playerName;
    }

    public String getWorld() {
        return world;
    }

    public void setWorld(String world) {
        this.world = world;
    }

    public int getChunkX() {
        return chunkX;
    }

    public void setChunkX(int chunkX) {
        this.chunkX = chunkX;
    }

    public int getChunkZ() {
        return chunkZ;
    }

    public void setChunkZ(int chunkZ) {
        this.chunkZ = chunkZ;
    }

    public String getBiome() {
        return biome;
    }

    public void setBiome(String biome) {
        this.biome = biome;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public long getLastSeen() {
        return lastSeen;
    }

    public void setLastSeen(long lastSeen) {
        this.lastSeen = lastSeen;
    }

    public Location getSpawnLocation() {
        return spawnLocation;
    }

    public void setSpawnLocation(Location spawnLocation) {
        this.spawnLocation = spawnLocation;
    }

    public int getFriendLimit() {
        return friendLimit;
    }

    public void setFriendLimit(int friendLimit) {
        this.friendLimit = friendLimit;
    }

    public int getWarpLimit() {
        return warpLimit;
    }

    public void setWarpLimit(int warpLimit) {
        this.warpLimit = warpLimit;
    }

    public boolean isNetherAccess() {
        return netherAccess;
    }

    public void setNetherAccess(boolean netherAccess) {
        this.netherAccess = netherAccess;
    }

    @Override
    public String toString() {
        return "HomeData{id=" + id + ", playerName='" + playerName + "', world='" + world + "', chunkX=" + chunkX + ", chunkZ=" + chunkZ + "}";
    }
}
