package eu.anybooot.chunklock.model;

import java.util.UUID;

public class TeamMember {

    private UUID uuid;
    private String name;
    private String role;
    private long joinedAt;
    private boolean placeBlocks;
    private boolean breakBlocks;
    private boolean unlockChunks;
    private boolean setSpawn;
    private boolean setWarps;
    private boolean deleteWarps;
    private boolean editWarps;
    private boolean buyUpgrades;
    private boolean manageFriends;
    private boolean manageFriendPermissions;
    private boolean manageVisitors;
    private boolean manageVisitorPermissions;
    private boolean manageChunkSettings;
    private boolean sendChunkPoints;
    private boolean interact;
    private boolean containers;
    private boolean doors;
    private boolean redstone;
    private boolean buckets;
    private boolean pickupItems;
    private boolean dropItems;
    private boolean killMobs;
    private boolean pvp;
    private boolean teleport;

    public TeamMember() {
    }

    public TeamMember(UUID uuid, long joinedAt) {
        this.uuid = uuid;
        this.joinedAt = joinedAt;
        // Default permissions
        this.placeBlocks = true;
        this.breakBlocks = true;
        this.unlockChunks = false;
        this.setSpawn = false;
        this.setWarps = false;
        this.deleteWarps = false;
        this.editWarps = false;
        this.buyUpgrades = false;
        this.manageFriends = false;
        this.manageFriendPermissions = false;
        this.manageVisitors = false;
        this.manageVisitorPermissions = false;
        this.manageChunkSettings = false;
        this.sendChunkPoints = false;
        this.interact = true;
        this.containers = false;
        this.doors = true;
        this.redstone = false;
        this.buckets = false;
        this.pickupItems = true;
        this.dropItems = true;
        this.killMobs = false;
        this.pvp = false;
        this.teleport = false;
    }

    public UUID getUuid() {
        return uuid;
    }

    public void setUuid(UUID uuid) {
        this.uuid = uuid;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public long getJoinedAt() {
        return joinedAt;
    }

    public void setJoinedAt(long joinedAt) {
        this.joinedAt = joinedAt;
    }

    public boolean isPlaceBlocks() {
        return placeBlocks;
    }

    public void setPlaceBlocks(boolean placeBlocks) {
        this.placeBlocks = placeBlocks;
    }

    public boolean isBreakBlocks() {
        return breakBlocks;
    }

    public void setBreakBlocks(boolean breakBlocks) {
        this.breakBlocks = breakBlocks;
    }

    public boolean isUnlockChunks() {
        return unlockChunks;
    }

    public void setUnlockChunks(boolean unlockChunks) {
        this.unlockChunks = unlockChunks;
    }

    public boolean isSetSpawn() {
        return setSpawn;
    }

    public void setSetSpawn(boolean setSpawn) {
        this.setSpawn = setSpawn;
    }

    public boolean isSetWarps() {
        return setWarps;
    }

    public void setSetWarps(boolean setWarps) {
        this.setWarps = setWarps;
    }

    public boolean isDeleteWarps() {
        return deleteWarps;
    }

    public void setDeleteWarps(boolean deleteWarps) {
        this.deleteWarps = deleteWarps;
    }

    public boolean isEditWarps() {
        return editWarps;
    }

    public void setEditWarps(boolean editWarps) {
        this.editWarps = editWarps;
    }

    public boolean isBuyUpgrades() {
        return buyUpgrades;
    }

    public void setBuyUpgrades(boolean buyUpgrades) {
        this.buyUpgrades = buyUpgrades;
    }

    public boolean isManageFriends() {
        return manageFriends;
    }

    public void setManageFriends(boolean manageFriends) {
        this.manageFriends = manageFriends;
    }

    public boolean isManageFriendPermissions() {
        return manageFriendPermissions;
    }

    public void setManageFriendPermissions(boolean manageFriendPermissions) {
        this.manageFriendPermissions = manageFriendPermissions;
    }

    public boolean isManageVisitors() {
        return manageVisitors;
    }

    public void setManageVisitors(boolean manageVisitors) {
        this.manageVisitors = manageVisitors;
    }

    public boolean isManageVisitorPermissions() {
        return manageVisitorPermissions;
    }

    public void setManageVisitorPermissions(boolean manageVisitorPermissions) {
        this.manageVisitorPermissions = manageVisitorPermissions;
    }

    public boolean isManageChunkSettings() {
        return manageChunkSettings;
    }

    public void setManageChunkSettings(boolean manageChunkSettings) {
        this.manageChunkSettings = manageChunkSettings;
    }

    public boolean isSendChunkPoints() {
        return sendChunkPoints;
    }

    public void setSendChunkPoints(boolean sendChunkPoints) {
        this.sendChunkPoints = sendChunkPoints;
    }

    public boolean isInteract() {
        return interact;
    }

    public void setInteract(boolean interact) {
        this.interact = interact;
    }

    public boolean isContainers() {
        return containers;
    }

    public void setContainers(boolean containers) {
        this.containers = containers;
    }

    public boolean isDoors() {
        return doors;
    }

    public void setDoors(boolean doors) {
        this.doors = doors;
    }

    public boolean isRedstone() {
        return redstone;
    }

    public void setRedstone(boolean redstone) {
        this.redstone = redstone;
    }

    public boolean isBuckets() {
        return buckets;
    }

    public void setBuckets(boolean buckets) {
        this.buckets = buckets;
    }

    public boolean isPickupItems() {
        return pickupItems;
    }

    public void setPickupItems(boolean pickupItems) {
        this.pickupItems = pickupItems;
    }

    public boolean isDropItems() {
        return dropItems;
    }

    public void setDropItems(boolean dropItems) {
        this.dropItems = dropItems;
    }

    public boolean isKillMobs() {
        return killMobs;
    }

    public void setKillMobs(boolean killMobs) {
        this.killMobs = killMobs;
    }

    public boolean isPvp() {
        return pvp;
    }

    public void setPvp(boolean pvp) {
        this.pvp = pvp;
    }

    public boolean isTeleport() {
        return teleport;
    }

    public void setTeleport(boolean teleport) {
        this.teleport = teleport;
    }

    public UUID getFriendUuid() {
        return uuid;
    }

    public boolean hasPermission(String permission) {
        if (permission == null) return false;
        return switch (permission.toLowerCase()) {
            case "place_blocks" -> placeBlocks;
            case "break_blocks" -> breakBlocks;
            case "unlock_chunks" -> unlockChunks;
            case "set_spawn" -> setSpawn;
            case "set_warps" -> setWarps;
            case "delete_warps" -> deleteWarps;
            case "edit_warps" -> editWarps;
            case "buy_upgrades" -> buyUpgrades;
            case "manage_friends" -> manageFriends;
            case "manage_friend_permissions" -> manageFriendPermissions;
            case "manage_visitors" -> manageVisitors;
            case "manage_visitor_permissions" -> manageVisitorPermissions;
            case "manage_chunk_settings" -> manageChunkSettings;
            case "send_chunk_points" -> sendChunkPoints;
            case "interact" -> interact;
            case "containers" -> containers;
            case "doors" -> doors;
            case "redstone" -> redstone;
            case "buckets" -> buckets;
            case "pickup_items" -> pickupItems;
            case "drop_items" -> dropItems;
            case "kill_mobs" -> killMobs;
            case "pvp" -> pvp;
            case "teleport" -> teleport;
            default -> false;
        };
    }

    public void setPermission(String permission, boolean value) {
        if (permission == null) return;
        switch (permission.toLowerCase()) {
            case "place_blocks" -> this.placeBlocks = value;
            case "break_blocks" -> this.breakBlocks = value;
            case "unlock_chunks" -> this.unlockChunks = value;
            case "set_spawn" -> this.setSpawn = value;
            case "set_warps" -> this.setWarps = value;
            case "delete_warps" -> this.deleteWarps = value;
            case "edit_warps" -> this.editWarps = value;
            case "buy_upgrades" -> this.buyUpgrades = value;
            case "manage_friends" -> this.manageFriends = value;
            case "manage_friend_permissions" -> this.manageFriendPermissions = value;
            case "manage_visitors" -> this.manageVisitors = value;
            case "manage_visitor_permissions" -> this.manageVisitorPermissions = value;
            case "manage_chunk_settings" -> this.manageChunkSettings = value;
            case "send_chunk_points" -> this.sendChunkPoints = value;
            case "interact" -> this.interact = value;
            case "containers" -> this.containers = value;
            case "doors" -> this.doors = value;
            case "redstone" -> this.redstone = value;
            case "buckets" -> this.buckets = value;
            case "pickup_items" -> this.pickupItems = value;
            case "drop_items" -> this.dropItems = value;
            case "kill_mobs" -> this.killMobs = value;
            case "pvp" -> this.pvp = value;
            case "teleport" -> this.teleport = value;
        }
    }

    @Override
    public String toString() {
        return "TeamMember{uuid=" + uuid + ", name='" + name + "', role='" + role + "'}";
    }
}
