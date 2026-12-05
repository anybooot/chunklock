package eu.anybooot.chunklock.util;

import eu.anybooot.chunklock.ChunkLockPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MessageUtil {

    private static final Pattern HEX_AMPERSAND = Pattern.compile("&#([0-9a-fA-F]{6})");
    private final ChunkLockPlugin plugin;
    private final MiniMessage miniMessage;

    public MessageUtil(ChunkLockPlugin plugin) {
        this.plugin = plugin;
        this.miniMessage = MiniMessage.miniMessage();
    }

    public String getRaw(String key) {
        if (plugin.getConfigManager() == null) return key;
        FileConfiguration lang = plugin.getConfigManager().getLangConfig();
        if (lang != null && lang.contains(key)) {
            return lang.getString(key, key);
        }
        FileConfiguration def = plugin.getConfigManager().getDefaultLangConfig();
        if (def != null && def.contains(key)) {
            return def.getString(key, key);
        }
        return key;
    }

    public String getPrefix() {
        return getRaw("prefix");
    }

    public void sendLang(CommandSender sender, String key) {
        sendLang(sender, key, Map.of());
    }

    public void sendLang(CommandSender sender, String key, Map<String, String> placeholders) {
        if (sender == null) return;
        String msg = getRaw(key);
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            String k = entry.getKey();
            String v = entry.getValue() != null ? entry.getValue() : "";
            msg = msg.replace("{" + k + "}", v).replace("%" + k + "%", v);
        }
        String prefix = getPrefix();
        if (!msg.startsWith(prefix) && !key.equals("prefix")) {
            msg = prefix + msg;
        }
        sender.sendMessage(parse(msg));
    }

    public void sendMessage(CommandSender sender, String message) {
        if (sender == null || message == null) {
            return;
        }
        sender.sendMessage(parse(message));
    }

    public void sendMessage(Player player, String message) {
        sendMessage((CommandSender) player, message);
    }

    public Component parse(String message) {
        if (message == null || message.isEmpty()) {
            return Component.empty();
        }
        String converted = convertLegacyToMiniMessage(message);
        return miniMessage.deserialize(converted).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    public Component parseTitle(String message) {
        if (message == null || message.isEmpty()) {
            return Component.empty();
        }
        return miniMessage.deserialize(convertLegacyToMiniMessage(message));
    }

    public static String convertLegacyToMiniMessage(String input) {
        if (input == null) return "";
        String text = input.replace('§', '&');
        Matcher matcher = HEX_AMPERSAND.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(sb, "<#" + matcher.group(1) + ">");
        }
        matcher.appendTail(sb);
        text = sb.toString();

        return text
                .replace("&0", "<black>")
                .replace("&1", "<dark_blue>")
                .replace("&2", "<dark_green>")
                .replace("&3", "<dark_aqua>")
                .replace("&4", "<dark_red>")
                .replace("&5", "<dark_purple>")
                .replace("&6", "<gold>")
                .replace("&7", "<gray>")
                .replace("&8", "<dark_gray>")
                .replace("&9", "<blue>")
                .replace("&a", "<green>")
                .replace("&b", "<aqua>")
                .replace("&c", "<red>")
                .replace("&d", "<light_purple>")
                .replace("&e", "<yellow>")
                .replace("&f", "<white>")
                .replace("&k", "<obfuscated>")
                .replace("&l", "<bold>")
                .replace("&m", "<strikethrough>")
                .replace("&n", "<underlined>")
                .replace("&o", "<italic>")
                .replace("&r", "<reset>");
    }

    public void reload() {
    }
}
