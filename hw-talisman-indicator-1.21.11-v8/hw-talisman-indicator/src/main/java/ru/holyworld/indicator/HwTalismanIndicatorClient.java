package ru.holyworld.indicator;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

public class HwTalismanIndicatorClient implements ClientModInitializer {

    public record Badge(String id, String label, int color, Identifier modelId) {}

    private record CacheEntry(int componentHash, Badge badge) {}

    public static final String MOD_ID = "hw_talisman_indicator";

    private static final double MAX_WORLD_DISTANCE_SQ = 48.0 * 48.0;
    private static final Matrix4f LAST_VIEW_PROJ = new Matrix4f();
    private static final Vector4f TEMP_CLIP = new Vector4f();
    private static Vec3 lastCameraPos = Vec3.ZERO;
    private static boolean hasCameraMatrix = false;

    private static final Map<ItemStack, CacheEntry> MATCH_CACHE = new WeakHashMap<>();

    private static final String SMALL_CAPS_FROM = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀsᴛᴜᴠᴡxʏᴢꜱ";
    private static final String SMALL_CAPS_TO   = "abcdefghijklmnopqrstuvwxyzs";

    @Override
    public void onInitializeClient() {
        WorldRenderEvents.END_MAIN.register(context -> {
            Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
            if (camera == null) {
                hasCameraMatrix = false;
                return;
            }
            lastCameraPos = camera.position();
            LAST_VIEW_PROJ.set(context.matrices().last().pose());
            hasCameraMatrix = true;
        });

        HudRenderCallback.EVENT.register((graphics, deltaTracker) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null || mc.options.hideGui) {
                return;
            }
            renderSelfHandHud(graphics, mc);
            renderOtherPlayersHandBadges(graphics, mc, deltaTracker.getGameTimeDeltaPartialTick(true));
        });
    }

    private static Badge makeBadge(String id, String label, int color) {
        return new Badge(id, label, color, Identifier.fromNamespaceAndPath(MOD_ID, "talisman_" + id));
    }

    public static void applyVisualModel(ItemStack stack, Badge badge) {
        if (badge == null) {
            return;
        }
        Identifier current = stack.get(DataComponents.ITEM_MODEL);
        if (!badge.modelId().equals(current)) {
            stack.set(DataComponents.ITEM_MODEL, badge.modelId());
        }
    }

    private static void renderSelfHandHud(GuiGraphics graphics, Minecraft mc) {
        Font font = mc.font;
        int w = graphics.guiWidth();
        int h = graphics.guiHeight();

        ItemStack mainStack = mc.player.getMainHandItem();
        ItemStack offStack = mc.player.getOffhandItem();

        Badge main = match(mainStack);
        Badge off = match(offStack);
        applyVisualModel(mainStack, main);
        applyVisualModel(offStack, off);

        if (main != null) {
            drawHandPill(graphics, font, w - 12, h - 54, "R: " + main.label(), main.color(), true);
        }
        if (off != null) {
            drawHandPill(graphics, font, 12, h - 54, "L: " + off.label(), off.color(), false);
        }
    }

    private static void drawHandPill(GuiGraphics graphics, Font font, int anchorX, int y, String text, int color, boolean rightAlign) {
        int tw = font.width(text);
        int pw = tw + 8;
        int ph = 13;
        int x = rightAlign ? anchorX - pw : anchorX;

        graphics.fill(x, y, x + pw, y + ph, 0xAA0B0F17);
        graphics.fill(x, y, x + pw, y + 1, color);
        graphics.fill(x, y + ph - 1, x + pw, y + ph, color);
        graphics.fill(x, y, x + 1, y + ph, color);
        graphics.fill(x + pw - 1, y, x + pw, y + ph, color);
        graphics.drawString(font, text, x + 4, y + 3, color, true);
    }

    private static void renderOtherPlayersHandBadges(GuiGraphics graphics, Minecraft mc, float partialTick) {
        if (!hasCameraMatrix) {
            return;
        }
        Font font = mc.font;
        int w = graphics.guiWidth();
        int h = graphics.guiHeight();

        for (AbstractClientPlayer other : mc.level.players()) {
            if (other == mc.player || other.isSpectator() || !other.isAlive()) {
                continue;
            }
            if (other.distanceToSqr(mc.player) > MAX_WORLD_DISTANCE_SQ) {
                continue;
            }

            ItemStack mainStack = other.getMainHandItem();
            ItemStack offStack = other.getOffhandItem();
            Badge main = match(mainStack);
            Badge off = match(offStack);
            if (main == null && off == null) {
                continue;
            }

            applyVisualModel(mainStack, main);
            applyVisualModel(offStack, off);

            double px = Mth.lerp(partialTick, other.xo, other.getX());
            double py = Mth.lerp(partialTick, other.yo, other.getY()) + 1.05;
            double pz = Mth.lerp(partialTick, other.zo, other.getZ());
            float yawRad = (float) Math.toRadians(Mth.lerp(partialTick, other.yBodyRotO, other.yBodyRot));
            double rightX = -Math.cos(yawRad) * 0.42;
            double rightZ = -Math.sin(yawRad) * 0.42;

            boolean rightMain = other.getMainArm() == HumanoidArm.RIGHT;
            if (main != null) {
                double s = rightMain ? 1.0 : -1.0;
                drawProjectedTag(graphics, font, px + rightX * s, py, pz + rightZ * s, w, h, main);
            }
            if (off != null) {
                double s = rightMain ? -1.0 : 1.0;
                drawProjectedTag(graphics, font, px + rightX * s, py, pz + rightZ * s, w, h, off);
            }
        }
    }

    private static void drawProjectedTag(GuiGraphics graphics, Font font, double wx, double wy, double wz, int w, int h, Badge badge) {
        TEMP_CLIP.set(
            (float) (wx - lastCameraPos.x),
            (float) (wy - lastCameraPos.y),
            (float) (wz - lastCameraPos.z),
            1.0f
        );
        TEMP_CLIP.mul(LAST_VIEW_PROJ);
        if (TEMP_CLIP.w <= 0.05f) {
            return;
        }
        float ndcX = TEMP_CLIP.x / TEMP_CLIP.w;
        float ndcY = TEMP_CLIP.y / TEMP_CLIP.w;
        if (ndcX < -1.05f || ndcX > 1.05f || ndcY < -1.05f || ndcY > 1.05f) {
            return;
        }
        int sx = Math.round((ndcX * 0.5f + 0.5f) * w);
        int sy = Math.round((1.0f - (ndcY * 0.5f + 0.5f)) * h);
        int tw = font.width(badge.label());
        int x = sx - tw / 2 - 3;
        int y = sy - 6;
        int color = badge.color();

        graphics.fill(x, y, x + tw + 6, y + 11, 0xB80B0F17);
        graphics.fill(x, y, x + tw + 6, y + 1, color);
        graphics.fill(x, y + 10, x + tw + 6, y + 11, color);
        graphics.drawString(font, badge.label(), x + 3, y + 2, color, true);
    }

    private static String normalizeText(String s) {
        int len = s.length();
        StringBuilder out = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (c == '§' && i + 1 < len) {
                i++;
                continue;
            }
            int idx = SMALL_CAPS_FROM.indexOf(c);
            out.append(idx >= 0 ? SMALL_CAPS_TO.charAt(idx) : Character.toLowerCase(c));
        }
        return out.toString();
    }

    private static String extractRomanTier(String name) {
        int len = name.length();
        int end = len;
        while (end > 0 && name.charAt(end - 1) == ' ') {
            end--;
        }
        String trimmed = name.substring(0, end);
        if (trimmed.endsWith(" III") || trimmed.endsWith(" 3")) return "3";
        if (trimmed.endsWith(" II") || trimmed.endsWith(" 2")) return "2";
        if (trimmed.endsWith(" I") || trimmed.endsWith(" 1")) return "1";
        return "";
    }

    private static boolean hasSpeedOneOnly(String loreText) {
        return (loreText.contains("скорость i") || loreText.contains("скорость 1"))
            && !loreText.contains("скорость ii")
            && !loreText.contains("скорость iii")
            && !loreText.contains("скорость 2")
            && !loreText.contains("скорость 3");
    }

    private static boolean hasHealthStat(String loreText) {
        return loreText.contains("здоров") || loreText.contains("хп") || loreText.contains("hp");
    }

    public static Badge match(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.is(Items.TOTEM_OF_UNDYING)) {
            return null;
        }

        Component customName = stack.get(DataComponents.CUSTOM_NAME);
        ItemLore lore = stack.get(DataComponents.LORE);
        if (customName == null && lore == null) {
            return null;
        }

        int hash = 31 * (customName != null ? customName.hashCode() : 0)
            + (lore != null ? lore.hashCode() : 0);

        CacheEntry cached = MATCH_CACHE.get(stack);
        if (cached != null && cached.componentHash == hash) {
            return cached.badge;
        }

        Badge result = computeMatch(stack, lore);
        if (MATCH_CACHE.size() > 512) {
            MATCH_CACHE.clear();
        }
        MATCH_CACHE.put(stack, new CacheEntry(hash, result));
        return result;
    }

    private static Badge computeMatch(ItemStack stack, ItemLore lore) {
        String rawName = stack.getHoverName().getString();
        String nameText = normalizeText(rawName);
        String tier = extractRomanTier(nameText.toUpperCase(Locale.ROOT));

        StringBuilder loreBuf = new StringBuilder();
        if (lore != null) {
            for (Component line : lore.lines()) {
                loreBuf.append(line.getString()).append(' ');
            }
        }
        String loreText = normalizeText(loreBuf.toString());
        String text = nameText + " " + loreText;

        // 1. Infinity / Infinite — ЗЕЛЁНЫЙ
        if (text.contains("infinity") || text.contains("infinite") || text.contains("инфинити")
                || text.contains("инфините") || text.contains("∞")
                || (loreText.contains("урон") && loreText.contains("броня") && loreText.contains("скорость") && hasHealthStat(loreText))) {
            return makeBadge("infinity", "INF" + tier, 0xFF22C55E);
        }

        // 2. Stinger — КРАСНЫЙ
        if (text.contains("stinger") || text.contains("стингер") || text.contains("стингера")
                || (loreText.contains("урон") && loreText.contains("броня") && hasSpeedOneOnly(loreText))) {
            return makeBadge("stinger", "STG" + tier, 0xFFEF4444);
        }

        // 3. Eternity / Enternity — РОЗОВЫЙ
        if (text.contains("eternity") || text.contains("enternity") || text.contains("этернити")
                || (loreText.contains("урон ii") && loreText.contains("броня ii") && loreText.contains("скорость ii") && !hasHealthStat(loreText))) {
            return makeBadge("eternity", "ETR" + tier, 0xFFFF4DA6);
        }

        // 4. Талисман Сатиры — ГОЛУБОЙ
        if (text.contains("сатир") || text.contains("satir") || text.contains("satyr")
                || (loreText.contains("урон iii") && loreText.contains("спешка ii"))) {
            return makeBadge("satira", "SAT" + tier, 0xFF38BDF8);
        }

        // 5. Эпический талисман — ФИОЛЕТОВЫЙ
        if (text.contains("эпическ") || text.contains("epic")) {
            return makeBadge("epic", "EPC" + tier, 0xFF9333EA);
        }
     // Игнорируем Талисман Крушителя и другие линейки FunTime
     if (text.contains("крушител")
             || text.contains("карател")
             || text.contains("мрака")
             || text.contains("вихря")
             || text.contains("раздора")
             || text.contains("тирана")
             || text.contains("ярости")
             || text.contains("демона")) {
         return null;
     }

        // 6. Легендарный талисман — СИНИЙ
        if (text.contains("легендарн") || text.contains("legendary")) {
            return makeBadge("legendary", "LEG" + tier, 0xFF2563EB);
        }

        // 7. Обычный талисман — СЕРЫЙ
        if (text.contains("обычный талисман") || (text.contains("обычн") && text.contains("талисман"))) {
            return makeBadge("common", "CMN" + tier, 0xFF9CA3AF);
        }

        return null;
    }
}
