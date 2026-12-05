package eu.anybooot.chunklock.gui;

import com.destroystokyo.paper.profile.PlayerProfile;
import eu.anybooot.chunklock.util.MessageUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.profile.PlayerTextures;

import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Represents a single configurable item in a GUI menu.
 * Loaded from guis/*.yml configuration files.
 * Supports MiniMessage + legacy '&' formatting, custom-model-data,
 * base64 skull textures, texture-url, multi-slot placement, and placeholders.
 */
public class MenuItem {

    private final String id;
    private final int slot;
    private final List<Integer> slots;
    private final Material material;
    private final String rawName;
    private final List<String> rawLore;
    private final String skullBase64;
    private final String textureUrl;
    private final Integer customModelData;
    private final String action;
    private final String actionData;
    private final boolean glow;
    private final ItemStack cachedItem;

    public MenuItem(String id, int slot, List<Integer> slots, Material material, String displayName,
                    List<String> lore, String skullBase64, String textureUrl, Integer customModelData,
                    String action, String actionData, boolean glow) {
        this.id = id;
        this.slot = slot;
        this.slots = slots != null && !slots.isEmpty() ? List.copyOf(slots) : (slot >= 0 ? List.of(slot) : List.of());
        this.material = material != null ? material : Material.STONE;
        this.rawName = displayName;
        this.rawLore = lore != null ? List.copyOf(lore) : List.of();
        this.skullBase64 = skullBase64;
        this.textureUrl = textureUrl;
        this.customModelData = customModelData;
        this.action = action;
        this.actionData = actionData;
        this.glow = glow;
        this.cachedItem = buildItem(Map.of());
    }

    public MenuItem(String id, int slot, Material material, String displayName,
                    List<String> lore, String skullBase64, String action,
                    String actionData, boolean glow) {
        this(id, slot, null, material, displayName, lore, skullBase64, null, null, action, actionData, glow);
    }

    public ItemStack render(Map<String, String> placeholders) {
        if (placeholders == null || placeholders.isEmpty()) {
            return cachedItem.clone();
        }
        return buildItem(placeholders);
    }

    private ItemStack buildItem(Map<String, String> placeholders) {
        if (material == Material.AIR) {
            return new ItemStack(Material.AIR);
        }

        ItemStack item;
        if ((textureUrl != null && !textureUrl.isEmpty()) || (skullBase64 != null && !skullBase64.isEmpty())) {
            item = new ItemStack(Material.PLAYER_HEAD);
            applyHeadTexture(item);
        } else {
            item = new ItemStack(material);
        }

        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            if (rawName != null && !rawName.isEmpty()) {
                meta.displayName(parseText(applyPlaceholders(rawName, placeholders)));
            }
            if (!rawLore.isEmpty()) {
                List<Component> loreComponents = new ArrayList<>(rawLore.size());
                for (String line : rawLore) {
                    loreComponents.add(parseText(applyPlaceholders(line, placeholders)));
                }
                meta.lore(loreComponents);
            }
            if (customModelData != null && customModelData > 0) {
                meta.setCustomModelData(customModelData);
            }
            if (glow) {
                meta.addEnchant(Enchantment.DURABILITY, 1, true);
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            }
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            item.setItemMeta(meta);
        }
        return item;
    }

    private static String applyPlaceholders(String text, Map<String, String> placeholders) {
        if (text == null || placeholders.isEmpty()) return text;
        String result = text;
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            String k = entry.getKey();
            String v = entry.getValue() != null ? entry.getValue() : "";
            result = result.replace("%" + k + "%", v).replace("{" + k + "}", v);
        }
        return result;
    }

    private static Component parseText(String text) {
        return net.kyori.adventure.text.minimessage.MiniMessage.miniMessage()
                .deserialize(MessageUtil.convertLegacyToMiniMessage(text))
                .decorationIfAbsent(net.kyori.adventure.text.format.TextDecoration.ITALIC,
                        net.kyori.adventure.text.format.TextDecoration.State.FALSE);
    }

    private void applyHeadTexture(ItemStack item) {
        try {
            ItemMeta meta = item.getItemMeta();
            if (!(meta instanceof SkullMeta skullMeta)) {
                return;
            }
            PlayerProfile profile = Bukkit.createProfile(UUID.randomUUID(), null);
            PlayerTextures textures = profile.getTextures();

            if (textureUrl != null && !textureUrl.isEmpty()) {
                String url = textureUrl.startsWith("http")
                        ? textureUrl
                        : "https://textures.minecraft.net/texture/" + textureUrl;
                textures.setSkin(new URL(url));
                profile.setTextures(textures);
                skullMeta.setPlayerProfile(profile);
                item.setItemMeta(skullMeta);
                return;
            }

            if (skullBase64 != null && !skullBase64.isEmpty()) {
                String decoded = new String(Base64.getDecoder().decode(skullBase64), StandardCharsets.UTF_8);
                int idx = decoded.indexOf("http");
                if (idx != -1) {
                    int end = decoded.indexOf('"', idx);
                    String url = end != -1 ? decoded.substring(idx, end) : decoded.substring(idx);
                    textures.setSkin(new URL(url));
                    profile.setTextures(textures);
                    skullMeta.setPlayerProfile(profile);
                    item.setItemMeta(skullMeta);
                }
            }
        } catch (Exception ignored) {
        }
    }

    public String getId() {
        return id;
    }

    public int getSlot() {
        return slot;
    }

    public List<Integer> getSlots() {
        return slots;
    }

    public ItemStack getItemStack() {
        return cachedItem.clone();
    }

    public Material getMaterial() {
        return material;
    }

    public String getAction() {
        return action;
    }

    public String getActionData() {
        return actionData;
    }

    public boolean isGlow() {
        return glow;
    }
}
