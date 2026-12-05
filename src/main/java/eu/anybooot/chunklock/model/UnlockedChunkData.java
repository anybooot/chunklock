package eu.anybooot.chunklock.model;

import java.util.UUID;

public class UnlockedChunkData {

    private int id;
    private UUID uuid;
    private String world;
    private int chunkX;
    private int chunkZ;
    private long unlockedAt;
    private int cost;

    public UnlockedChunkData() {
    }

    public UnlockedChunkData(int id, UUID uuid, String world, int chunkX, int chunkZ,
                             long unlockedAt, int cost) {
        this.id = id;
        this.uuid = uuid;
        this.world = world;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.unlockedAt = unlockedAt;
        this.cost = cost;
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

    public long getUnlockedAt() {
        return unlockedAt;
    }

    public void setUnlockedAt(long unlockedAt) {
        this.unlockedAt = unlockedAt;
    }

    public int getCost() {
        return cost;
    }

    public void setCost(int cost) {
        this.cost = cost;
    }

    @Override
    public String toString() {
        return "UnlockedChunkData{id=" + id + ", uuid=" + uuid + ", world='" + world + "', chunkX=" + chunkX + ", chunkZ=" + chunkZ + "}";
    }
}
