package eu.anybooot.chunklock.command;

import eu.anybooot.chunklock.ChunkLockPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.List;

public class CommandManager implements CommandExecutor, TabCompleter {

    private final ChunkLockPlugin plugin;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();

    public CommandManager(ChunkLockPlugin plugin) {
        this.plugin = plugin;
    }

    public void registerCommands() {
        var chunkCmd = plugin.getCommand("chunk");
        if (chunkCmd != null) {
            chunkCmd.setExecutor(this);
            chunkCmd.setTabCompleter(this);
        }
        plugin.getLogger().info("CommandManager loaded.");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(miniMessage.deserialize("<red>This command can only be used by players.</red>"));
            return true;
        }

        Player player = (Player) sender;

        if (args.length == 0) {
            plugin.getGuiManager().openMenu(player, "main_menu");
            return true;
        }

        String subCommand = args[0].toLowerCase();

        switch (subCommand) {
            case "create":
                return handleCreate(player, args);
            case "remove":
                return handleRemove(player);
            case "spawn":
                return handleSpawn(player, args);
            case "setspawn":
                plugin.getHomeManager().setHomeSpawn(player);
                return true;
            case "warp":
                return handleWarp(player, args);
            case "setwarp":
                if (args.length < 2) {
                    plugin.getMessageUtil().sendMessage(player, "<red>Usage: /chunk setwarp <name></red>");
                    return true;
                }
                plugin.getWarpManager().createWarp(player, args[1], true);
                plugin.getMessageUtil().sendLang(player, "warp-created", java.util.Map.of("name", args[1]));
                return true;
            case "delwarp":
                if (args.length < 2) {
                    plugin.getMessageUtil().sendMessage(player, "<red>Usage: /chunk delwarp <name></red>");
                    return true;
                }
                plugin.getWarpManager().deleteWarp(args[1], player.getUniqueId());
                plugin.getMessageUtil().sendLang(player, "warp-deleted", java.util.Map.of("name", args[1]));
                return true;
            case "friend":
            case "friends":
            case "team":
                return handleFriend(player, args);
            case "visit":
            case "visits":
                return handleVisit(player, args);
            case "review":
            case "reviews":
                plugin.getGuiManager().openMenu(player, "reviews");
                return true;
            case "quest":
            case "quests":
                return handleQuest(player, args);
            case "upgrade":
            case "upgrades":
                return handleUpgrade(player, args);
            case "points":
                return handlePoints(player, args);
            case "top":
                return handleTop(player, args);
            case "info":
                return handleInfo(player);
            case "list":
                return handleList(player);
            case "help":
                return handleHelp(player);
            case "version":
                return handleVersion(player);
            case "settings":
                plugin.getGuiManager().openMenu(player, "chunk_settings");
                return true;
            case "admin":
                return handleAdmin(player, args);
            default:
                player.sendMessage(miniMessage.deserialize("<red>Unknown command. Use <yellow>/chunk help</yellow> for help.</red>"));
                return true;
        }
    }

    private boolean handleCreate(Player player, String[] args) {
        if (args.length < 2) {
            plugin.getGuiManager().openMenu(player, "biomes");
            return true;
        }
        String arg = args[1].toLowerCase();
        if (arg.equals("stop")) {
            plugin.getHomeCreationManager().cancelSearch(player.getUniqueId());
            plugin.getMessageUtil().sendLang(player, "create-stopped");
            return true;
        }
        plugin.getHomeCreationManager().startSearch(player.getUniqueId(), arg);
        plugin.getMessageUtil().sendMessage(player, "<yellow>Searching location for biome: <green>" + arg + "</green>...</yellow>");
        return true;
    }

    private boolean handleRemove(Player player) {
        if (!plugin.getHomeManager().hasHome(player.getUniqueId())) {
            player.sendMessage(miniMessage.deserialize("<red>You don't have a home to remove.</red>"));
            return true;
        }
        plugin.getHomeManager().deleteChunkAndHome(player);
        return true;
    }

    private boolean handleSpawn(Player player, String[] args) {
        if (args.length < 2) {
            plugin.getHomeManager().teleportToHome(player);
            return true;
        }
        String action = args[1].toLowerCase();
        if ("set".equals(action)) {
            plugin.getHomeManager().setHomeSpawn(player);
        } else {
            player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk spawn [set]</red>"));
        }
        return true;
    }

    private boolean handleWarp(Player player, String[] args) {
        if (args.length < 2) {
            plugin.getGuiManager().openMenu(player, "warps");
            return true;
        }
        String action = args[1].toLowerCase();
        switch (action) {
            case "create":
                if (args.length < 3) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk warp create <name></red>"));
                    return true;
                }
                plugin.getWarpManager().createWarp(player, args[2]);
                player.sendMessage(miniMessage.deserialize("<green>Warp <yellow>" + args[2] + "</green> created.</green>"));
                break;
            case "delete":
                if (args.length < 3) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk warp delete <name></red>"));
                    return true;
                }
                plugin.getWarpManager().deleteWarp(args[2]);
                player.sendMessage(miniMessage.deserialize("<green>Warp <yellow>" + args[2] + "</green> deleted.</green>"));
                break;
            case "list":
                plugin.getGuiManager().openMenu(player, "warps");
                break;
            case "public":
                plugin.getGuiManager().openMenu(player, "warps");
                break;
            default:
                player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk warp <create|delete|list|public> [name]</red>"));
        }
        return true;
    }

    private boolean handleFriend(Player player, String[] args) {
        if (args.length < 2) {
            plugin.getGuiManager().openMenu(player, "friends");
            return true;
        }
        String action = args[1].toLowerCase();
        switch (action) {
            case "add":
                if (args.length < 3) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk friend add <player></red>"));
                    return true;
                }
                plugin.getFriendManager().addFriend(player.getUniqueId(), args[2]);
                player.sendMessage(miniMessage.deserialize("<green>Friend request sent to <yellow>" + args[2] + "</green>.</green>"));
                break;
            case "remove":
                if (args.length < 3) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk friend remove <player></red>"));
                    return true;
                }
                plugin.getFriendManager().removeFriend(player.getUniqueId(), args[2]);
                player.sendMessage(miniMessage.deserialize("<green>Friend <yellow>" + args[2] + "</green> removed.</green>"));
                break;
            case "list":
                plugin.getGuiManager().openMenu(player, "friends");
                break;
            case "accept":
                if (args.length < 3) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk friend accept <player></red>"));
                    return true;
                }
                plugin.getFriendManager().acceptFriendRequest(player.getUniqueId(), args[2]);
                player.sendMessage(miniMessage.deserialize("<green>Friend request from <yellow>" + args[2] + "</green> accepted.</green>"));
                break;
            case "decline":
                if (args.length < 3) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk friend decline <player></red>"));
                    return true;
                }
                plugin.getFriendManager().declineFriendRequest(player.getUniqueId(), args[2]);
                player.sendMessage(miniMessage.deserialize("<yellow>Friend request from <yellow>" + args[2] + "</yellow> declined.</yellow>"));
                break;
            case "leave":
                plugin.getFriendManager().leaveTeam(player.getUniqueId());
                player.sendMessage(miniMessage.deserialize("<green>You left the team.</green>"));
                break;
            default:
                player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk friend <add|remove|list|accept|decline|leave> [player]</red>"));
        }
        return true;
    }

    private boolean handleVisit(Player player, String[] args) {
        if (args.length < 2) {
            plugin.getGuiManager().openMenu(player, "visits");
            return true;
        }
        String action = args[1].toLowerCase();
        switch (action) {
            case "home":
                if (args.length < 3) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk visit home <player></red>"));
                    return true;
                }
                plugin.getVisitManager().visitHome(player, args[2]);
                break;
            case "kick":
                if (args.length < 3) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk visit kick <player></red>"));
                    return true;
                }
                plugin.getVisitManager().kickVisitor(player.getUniqueId(), args[2]);
                player.sendMessage(miniMessage.deserialize("<green>Visitor <yellow>" + args[2] + "</green> kicked.</green>"));
                break;
            case "ban":
                if (args.length < 3) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk visit ban <player></red>"));
                    return true;
                }
                plugin.getVisitManager().banVisitor(player.getUniqueId(), args[2]);
                player.sendMessage(miniMessage.deserialize("<green>Visitor <yellow>" + args[2] + "</green> banned.</green>"));
                break;
            case "unban":
                if (args.length < 3) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk visit unban <player></red>"));
                    return true;
                }
                plugin.getVisitManager().unbanVisitor(player.getUniqueId(), args[2]);
                player.sendMessage(miniMessage.deserialize("<green>Visitor <yellow>" + args[2] + "</green> unbanned.</green>"));
                break;
            case "bans":
                plugin.getGuiManager().openMenu(player, "visits_bans");
                break;
            case "list":
                plugin.getGuiManager().openMenu(player, "visits");
                break;
            default:
                player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk visit <home|kick|ban|unban|bans|list> [player]</red>"));
        }
        return true;
    }

    private boolean handleQuest(Player player, String[] args) {
        if (args.length < 2) {
            plugin.getGuiManager().openMenu(player, "quests");
            return true;
        }
        String action = args[1].toLowerCase();
        switch (action) {
            case "daily":
                plugin.getGuiManager().openMenu(player, "quests_daily");
                break;
            case "weekly":
                plugin.getGuiManager().openMenu(player, "quests_weekly");
                break;
            case "monthly":
            case "general":
                plugin.getGuiManager().openMenu(player, "quests_monthly");
                break;
            case "list":
                plugin.getGuiManager().openMenu(player, "quests");
                break;
            default:
                player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk quest <daily|weekly|monthly|list></red>"));
        }
        return true;
    }

    private boolean handleUpgrade(Player player, String[] args) {
        if (args.length < 2) {
            plugin.getGuiManager().openMenu(player, "upgrades");
            return true;
        }
        String action = args[1].toLowerCase();
        switch (action) {
            case "buy":
                if (args.length < 3) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk upgrade buy <upgrade></red>"));
                    return true;
                }
                plugin.getUpgradeManager().buyUpgrade(player.getUniqueId(), args[2]);
                player.sendMessage(miniMessage.deserialize("<green>Upgrade <yellow>" + args[2] + "</green> purchased.</green>"));
                break;
            case "list":
                plugin.getGuiManager().openMenu(player, "upgrades");
                break;
            default:
                player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk upgrade <buy|list> [upgrade]</red>"));
        }
        return true;
    }

    private boolean handlePoints(Player player, String[] args) {
        if (args.length < 2) {
            long points = plugin.getPlayerPointsManager().getPoints(player.getUniqueId());
            player.sendMessage(miniMessage.deserialize("<gradient:#00ff88:#00ccff>Chunk Points: <yellow>" + points + "</yellow></gradient>"));
            return true;
        }
        String action = args[1].toLowerCase();
        switch (action) {
            case "send":
                if (args.length < 4) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk points send <player> <amount></red>"));
                    return true;
                }
                plugin.getPlayerPointsManager().sendPoints(player.getUniqueId(), args[2], Long.parseLong(args[3]));
                player.sendMessage(miniMessage.deserialize("<green>Sent <yellow>" + args[3] + "</green> points to <yellow>" + args[2] + "</green>.</green>"));
                break;
            case "top":
                plugin.getGuiManager().openMenu(player, "points_top");
                break;
            default:
                player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk points [send|top] [player] [amount]</red>"));
        }
        return true;
    }

    private boolean handleTop(Player player, String[] args) {
        plugin.getGuiManager().openMenu(player, "top");
        return true;
    }

    private boolean handleInfo(Player player) {
        plugin.getHomeManager().showHomeInfo(player);
        return true;
    }

    private boolean handleList(Player player) {
        plugin.getHomeManager().listHomes(player);
        return true;
    }

    private boolean handleHelp(Player player) {
        player.sendMessage(miniMessage.deserialize("<gradient:#00ff88:#00ccff>=== ChunkLock Help ===</gradient>"));
        player.sendMessage(miniMessage.deserialize("<yellow>/chunk</yellow> <gray>- Open main menu</gray>"));
        player.sendMessage(miniMessage.deserialize("<yellow>/chunk create [biome]</yellow> <gray>- Create a home (opens biome menu)</gray>"));
        player.sendMessage(miniMessage.deserialize("<yellow>/chunk remove</yellow> <gray>- Remove your home</gray>"));
        player.sendMessage(miniMessage.deserialize("<yellow>/chunk spawn [set]</yellow> <gray>- Teleport to home spawn / set spawn</gray>"));
        player.sendMessage(miniMessage.deserialize("<yellow>/chunk warp <create|delete|list|public> [name]</yellow> <gray>- Warp management</gray>"));
        player.sendMessage(miniMessage.deserialize("<yellow>/chunk friend <add|remove|list|accept|decline|leave> [player]</yellow> <gray>- Friend management</gray>"));
        player.sendMessage(miniMessage.deserialize("<yellow>/chunk visit <home|kick|ban|unban|bans|list> [player]</yellow> <gray>- Visit management</gray>"));
        player.sendMessage(miniMessage.deserialize("<yellow>/chunk quest <daily|weekly|monthly|list></yellow> <gray>- Quest management</gray>"));
        player.sendMessage(miniMessage.deserialize("<yellow>/chunk upgrade <buy|list> [upgrade]</yellow> <gray>- Upgrade management</gray>"));
        player.sendMessage(miniMessage.deserialize("<yellow>/chunk points [send|top] [player] [amount]</yellow> <gray>- Points management</gray>"));
        player.sendMessage(miniMessage.deserialize("<yellow>/chunk top</yellow> <gray>- View leaderboards</gray>"));
        player.sendMessage(miniMessage.deserialize("<yellow>/chunk info</yellow> <gray>- View home info</gray>"));
        player.sendMessage(miniMessage.deserialize("<yellow>/chunk list</yellow> <gray>- List homes</gray>"));
        player.sendMessage(miniMessage.deserialize("<yellow>/chunk settings</yellow> <gray>- Chunk settings menu</gray>"));
        player.sendMessage(miniMessage.deserialize("<yellow>/chunk version</yellow> <gray>- Show plugin version</gray>"));
        player.sendMessage(miniMessage.deserialize("<yellow>/chunk help</yellow> <gray>- Show this help</gray>"));
        return true;
    }

    private boolean handleVersion(Player player) {
        player.sendMessage(miniMessage.deserialize("<gradient:#00ff88:#00ccff>ChunkLock v" + plugin.getDescription().getVersion() + "</gradient>"));
        player.sendMessage(miniMessage.deserialize("<gray>by anybooot | Paper/Spigot 26.3+</gray>"));
        return true;
    }

    private boolean handleAdmin(Player player, String[] args) {
        if (!player.hasPermission("chunklock.admin")) {
            player.sendMessage(miniMessage.deserialize("<red>You do not have admin permission.</red>"));
            return true;
        }
        if (args.length < 2) {
            player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk admin <reload|research|points|unlock|lock|reset|setspawn|upgrade|friend> [args]</red>"));
            return true;
        }
        String action = args[1].toLowerCase();
        switch (action) {
            case "reload":
                plugin.reloadConfig();
                plugin.getConfigManager().reload();
                plugin.getGuiManager().reload();
                player.sendMessage(miniMessage.deserialize("<green>Configuration reloaded.</green>"));
                break;
            case "research":
                if (args.length < 3) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk admin research <size> [stop]</red>"));
                    return true;
                }
                if (args.length > 3 && "stop".equalsIgnoreCase(args[3])) {
                    plugin.getBiomeResearchManager().stopResearch();
                    player.sendMessage(miniMessage.deserialize("<yellow>Biome research stopped.</yellow>"));
                } else {
                    plugin.getBiomeResearchManager().startResearch(Integer.parseInt(args[2]));
                    player.sendMessage(miniMessage.deserialize("<green>Biome research started with size <yellow>" + args[2] + "</green>.</green>"));
                }
                break;
            case "points":
                if (args.length < 4) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk admin points <give|take|check> <player> [amount]</red>"));
                    return true;
                }
                String pointsAction = args[2].toLowerCase();
                String targetName = args[3];
                Player targetPlayer = Bukkit.getPlayer(targetName);
                if (targetPlayer == null) {
                    player.sendMessage(miniMessage.deserialize("<red>Player not found: " + targetName + "</red>"));
                    return true;
                }
                long amount = args.length > 4 ? Long.parseLong(args[4]) : 1000;
                switch (pointsAction) {
                    case "give":
                        plugin.getPlayerPointsManager().addPoints(targetPlayer.getUniqueId(), (int) amount);
                        player.sendMessage(miniMessage.deserialize("<green>Gave <yellow>" + amount + "</green> points to <yellow>" + targetName + "</green>.</green>"));
                        break;
                    case "take":
                        plugin.getPlayerPointsManager().removePoints(targetPlayer.getUniqueId(), (int) amount);
                        player.sendMessage(miniMessage.deserialize("<green>Took <yellow>" + amount + "</green> points from <yellow>" + targetName + "</green>.</green>"));
                        break;
                    case "check":
                        long points = plugin.getPlayerPointsManager().getPoints(targetPlayer.getUniqueId());
                        player.sendMessage(miniMessage.deserialize("<gradient:#00ff88:#00ccff><yellow>" + targetName + "</yellow> has <yellow>" + points + "</yellow> points.</gradient>"));
                        break;
                }
                break;
            case "unlock":
                if (args.length < 5) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk admin unlock <player> <world> <x> <z></red>"));
                    return true;
                }
                Player unlockPlayer = Bukkit.getPlayer(args[2]);
                if (unlockPlayer == null) {
                    player.sendMessage(miniMessage.deserialize("<red>Player not found: " + args[2] + "</red>"));
                    return true;
                }
                World world = Bukkit.getWorld(args[3]);
                if (world == null) {
                    player.sendMessage(miniMessage.deserialize("<red>World not found: " + args[3] + "</red>"));
                    return true;
                }
                plugin.getChunkManager().unlockChunk(unlockPlayer.getUniqueId(), world.getName(), Integer.parseInt(args[4]), Integer.parseInt(args[5]), 0);
                player.sendMessage(miniMessage.deserialize("<green>Chunk unlocked for <yellow>" + args[2] + "</green>.</green>"));
                break;
            case "lock":
                if (args.length < 5) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk admin lock <player> <world> <x> <z></red>"));
                    return true;
                }
                Player lockPlayer = Bukkit.getPlayer(args[2]);
                if (lockPlayer == null) {
                    player.sendMessage(miniMessage.deserialize("<red>Player not found: " + args[2] + "</red>"));
                    return true;
                }
                World lockWorld = Bukkit.getWorld(args[3]);
                if (lockWorld == null) {
                    player.sendMessage(miniMessage.deserialize("<red>World not found: " + args[3] + "</red>"));
                    return true;
                }
                plugin.getChunkManager().lockChunk(lockWorld, Integer.parseInt(args[4]), Integer.parseInt(args[5]));
                player.sendMessage(miniMessage.deserialize("<green>Chunk locked for <yellow>" + args[2] + "</green>.</green>"));
                break;
            case "reset":
                if (args.length < 3) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk admin reset <player></red>"));
                    return true;
                }
                Player resetPlayer = Bukkit.getPlayer(args[2]);
                if (resetPlayer == null) {
                    player.sendMessage(miniMessage.deserialize("<red>Player not found: " + args[2] + "</red>"));
                    return true;
                }
                plugin.getHomeManager().removeHome(resetPlayer.getUniqueId());
                player.sendMessage(miniMessage.deserialize("<green>Home reset for <yellow>" + args[2] + "</green>.</green>"));
                break;
            case "setspawn":
                plugin.getHomeManager().setGlobalSpawn(player.getLocation());
                player.sendMessage(miniMessage.deserialize("<green>Global spawn set.</green>"));
                break;
            case "upgrade":
                if (args.length < 5) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk admin upgrade <add|remove> <player> <upgrade> [level]</red>"));
                    return true;
                }
                String upgradeAction = args[2].toLowerCase();
                String upgradeTargetName = args[3];
                Player upgradeTarget = Bukkit.getPlayer(upgradeTargetName);
                if (upgradeTarget == null) {
                    player.sendMessage(miniMessage.deserialize("<red>Player not found: " + upgradeTargetName + "</red>"));
                    return true;
                }
                String upgradeKey = args[4];
                int level = args.length > 5 ? Integer.parseInt(args[5]) : 1;
                if ("add".equals(upgradeAction)) {
                    plugin.getUpgradeManager().addUpgrade(upgradeTargetName, upgradeKey, level);
                    player.sendMessage(miniMessage.deserialize("<green>Upgrade <yellow>" + upgradeKey + "</green> added to <yellow>" + upgradeTargetName + "</green>.</green>"));
                } else if ("remove".equals(upgradeAction)) {
                    plugin.getUpgradeManager().removeUpgrade(upgradeTargetName, upgradeKey);
                    player.sendMessage(miniMessage.deserialize("<green>Upgrade <yellow>" + upgradeKey + "</green> removed from <yellow>" + upgradeTargetName + "</green>.</green>"));
                }
                break;
            case "friend":
                if (args.length < 4) {
                    player.sendMessage(miniMessage.deserialize("<red>Usage: /chunk admin friend <add|remove> <owner> <player></red>"));
                    return true;
                }
                String friendAction = args[2].toLowerCase();
                String friendOwnerName = args[3];
                String friendTargetName = args[4];
                if ("add".equals(friendAction)) {
                    plugin.getFriendManager().forceAddFriend(friendOwnerName, friendTargetName);
                    player.sendMessage(miniMessage.deserialize("<green>Friend <yellow>" + friendTargetName + "</green> added to <yellow>" + friendOwnerName + "</green>.</green>"));
                } else if ("remove".equals(friendAction)) {
                    plugin.getFriendManager().forceRemoveFriend(friendOwnerName, friendTargetName);
                    player.sendMessage(miniMessage.deserialize("<green>Friend <yellow>" + friendTargetName + "</green> removed from <yellow>" + friendOwnerName + "</green>.</green>"));
                }
                break;
            default:
                player.sendMessage(miniMessage.deserialize("<red>Unknown admin command.</red>"));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> completions = new ArrayList<>();
        if (args.length == 1) {
            completions.add("create");
            completions.add("remove");
            completions.add("spawn");
            completions.add("warp");
            completions.add("friend");
            completions.add("visit");
            completions.add("quest");
            completions.add("upgrade");
            completions.add("points");
            completions.add("top");
            completions.add("info");
            completions.add("list");
            completions.add("help");
            completions.add("version");
            completions.add("settings");
            if (sender.hasPermission("chunklock.admin")) {
                completions.add("admin");
            }
        } else if (args.length == 2) {
            String sub = args[0].toLowerCase();
            switch (sub) {
                case "spawn":
                    completions.add("set");
                    break;
                case "warp":
                    completions.add("create");
                    completions.add("delete");
                    completions.add("list");
                    completions.add("public");
                    break;
                case "friend":
                    completions.add("add");
                    completions.add("remove");
                    completions.add("list");
                    completions.add("accept");
                    completions.add("decline");
                    completions.add("leave");
                    break;
                case "visit":
                    completions.add("home");
                    completions.add("kick");
                    completions.add("ban");
                    completions.add("unban");
                    completions.add("bans");
                    completions.add("list");
                    break;
                case "quest":
                    completions.add("daily");
                    completions.add("weekly");
                    completions.add("monthly");
                    completions.add("list");
                    break;
                case "upgrade":
                    completions.add("buy");
                    completions.add("list");
                    break;
                case "points":
                    completions.add("send");
                    completions.add("top");
                    break;
                case "admin":
                    completions.add("reload");
                    completions.add("research");
                    completions.add("points");
                    completions.add("unlock");
                    completions.add("lock");
                    completions.add("reset");
                    completions.add("setspawn");
                    completions.add("upgrade");
                    completions.add("friend");
                    break;
            }
        } else if (args.length == 3) {
            String sub = args[0].toLowerCase();
            String sub2 = args[1].toLowerCase();
            if ("warp".equals(sub) && ("create".equals(sub2) || "delete".equals(sub2))) {
                // Could add warp names here
            } else if ("friend".equals(sub) && ("add".equals(sub2) || "remove".equals(sub2) || "accept".equals(sub2) || "decline".equals(sub2))) {
                // Could add online player names here
            } else if ("visit".equals(sub) && ("home".equals(sub2) || "kick".equals(sub2) || "ban".equals(sub2) || "unban".equals(sub2))) {
                // Could add online player names here
            } else if ("upgrade".equals(sub) && "buy".equals(sub2)) {
                completions.add("chunk_size");
                completions.add("friend_limit");
                completions.add("warp_limit");
                completions.add("nether_access");
            } else if ("admin".equals(sub)) {
                String adminSub = args[1].toLowerCase();
                if ("points".equals(adminSub)) {
                    completions.add("give");
                    completions.add("take");
                    completions.add("check");
                } else if ("upgrade".equals(adminSub)) {
                    completions.add("add");
                    completions.add("remove");
                } else if ("friend".equals(adminSub)) {
                    completions.add("add");
                    completions.add("remove");
                }
            }
        }
        return completions;
    }
}
