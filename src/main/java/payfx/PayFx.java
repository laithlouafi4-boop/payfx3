package payfx;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import java.util.*;
import java.util.regex.*;

public class PayFx implements ClientModInitializer {
    // Anchored to the start so players can't fake it by typing in chat
    static final Pattern GOT = Pattern.compile("^([.\\w]{1,17}) paid you \\$ ?([\\d,.]+) ?([KMBT]?)\\.?$", Pattern.CASE_INSENSITIVE);

    record Pay(String who, double amount, String label) {}
    final Deque<Pay> queue = new ArrayDeque<>();
    Pay now;
    long start, boomAt;

    @Override
    public void onInitializeClient() {
        ClientReceiveMessageEvents.GAME.register((msg, overlay) -> {
            if (overlay) return;
            Matcher m = GOT.matcher(msg.getString().replaceAll("§.", "").trim());
            if (m.find()) add(m.group(1), m.group(2) + m.group(3));
        });
        // test with /payfx 1b
        ClientCommandRegistrationCallback.EVENT.register((d, a) -> d.register(
            ClientCommandManager.literal("payfx").then(
                ClientCommandManager.argument("amount", StringArgumentType.word()).executes(c -> {
                    add("TestGuy", StringArgumentType.getString(c, "amount"));
                    return 1;
                }))));
        HudElementRegistry.addLast(Identifier.of("payfx", "anim"), (ctx, tick) -> render(ctx));
    }

    void add(String who, String raw) {
        String s = raw.toUpperCase().replace(",", "");
        double mult = 1;
        int i = s.isEmpty() ? -1 : "KMBT".indexOf(s.charAt(s.length() - 1));
        if (i >= 0) { mult = Math.pow(1000, i + 1); s = s.substring(0, s.length() - 1); }
        try {
            double v = Double.parseDouble(s) * mult;
            if (v >= 10e6 && queue.size() < 20) queue.add(new Pay(who, v, "$" + raw.toUpperCase()));
        } catch (NumberFormatException ignored) {}
    }

    void sound(SoundEvent e, float pitch) {
        var p = MinecraftClient.getInstance().player;
        if (p != null) p.playSound(e, 1f, pitch);
    }

    void render(DrawContext c) {
        long time = System.currentTimeMillis();
        if (now == null) {
            now = queue.poll();
            if (now == null) return;
            start = time;
            boomAt = 0;
            double v = now.amount;
            sound(v >= 1e9 ? SoundEvents.ENTITY_WITHER_SPAWN : v >= 500e6 ? SoundEvents.ENTITY_FIREWORK_ROCKET_LAUNCH
                : v >= 100e6 ? SoundEvents.BLOCK_PORTAL_TRIGGER : v >= 50e6 ? SoundEvents.ENTITY_PLAYER_LEVELUP
                : SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1f);
        }
        float t = (time - start) / 1000f;
        double v = now.amount;
        float length = v >= 1e9 ? 8 : v >= 100e6 ? 6 : 5;
        if (t > length) { now = null; return; }
        int w = c.getScaledWindowWidth(), h = c.getScaledWindowHeight();
        if (v >= 1e9) blackHole(c, w, h, t);
        else if (v >= 500e6) rocket(c, w, h, t);
        else if (v >= 100e6) nuke(c, w, h, t);
        else if (v >= 50e6) slots(c, w, h, t);
        else toast(c, w, t);
    }

    void text(DrawContext c, String s, float x, float y, float scale, int color) {
        var m = c.getMatrices();
        m.pushMatrix();
        m.translate(x, y);
        m.scale(scale, scale);
        c.drawCenteredTextWithShadow(MinecraftClient.getInstance().textRenderer, s, 0, -4, color);
        m.popMatrix();
    }

    void disc(DrawContext c, int x, int y, int r, int color) {
        for (int dy = -r; dy < r; dy += 2) {
            int dx = (int) Math.sqrt(r * r - dy * dy);
            c.fill(x - dx, y + dy, x + dx, y + dy + 2, color);
        }
    }

    void caption(DrawContext c, String title, int w, int h, int color) {
        text(c, title, w / 2f, h * 0.2f, 3, color);
        text(c, now.who + " paid you " + now.label, w / 2f, h * 0.2f + 26, 1.5f, 0xFFFFFFFF);
    }

    void toast(DrawContext c, int w, float t) {
        float slide = Math.min(1, Math.min(t * 4, (5 - t) * 4));
        int x = w - (int) (190 * slide), y = 8;
        c.fill(x, y, x + 182, y + 50, 0xFF55FF55);
        c.fill(x + 2, y + 2, x + 180, y + 48, 0xF0101010);
        text(c, "+" + now.label, x + 91, y + 18, 2, 0xFF55FF55);
        text(c, "from " + now.who, x + 91, y + 37, 1, 0xFFFFFFFF);
    }

    void slots(DrawContext c, int w, int h, float t) {
        String[] sym = {"7", "$", "♦", "★", "♣"};
        c.fill(w / 2 - 100, h / 2 - 40, w / 2 + 100, h / 2 + 40, 0xFFFFC400);
        for (int i = 0; i < 3; i++) {
            int x = w / 2 + (i - 1) * 62;
            boolean stopped = t > 1.2f + i * 0.6f;
            c.fill(x - 27, h / 2 - 32, x + 27, h / 2 + 32, 0xFFFFFFFF);
            text(c, stopped ? "7" : sym[((int) (t * 18) + i * 2) % sym.length], x, h / 2f, 5, 0xFFDD0000);
        }
        if (t > 2.4f) {
            caption(c, "JACKPOT!", w, h, (int) (t * 8) % 2 == 0 ? 0xFFFFFF00 : 0xFFFF55FF);
            for (int i = 0; i < 60; i++) {
                int x = (i * 97) % w, y = (int) ((t - 2.4f) * (90 + i % 7 * 25) + i * 13) % h;
                disc(c, x, y, 4, 0xFFFFD700);
            }
        }
    }

    void nuke(DrawContext c, int w, int h, float t) {
        int cx = w / 2, ground = h * 3 / 4;
        if (t < 1.5f) {
            int y = (int) (ground * (t / 1.5f) * (t / 1.5f));
            c.fill(cx - 7, y - 30, cx + 7, y, 0xFF333333);
            c.fill(cx - 13, y - 38, cx + 13, y - 30, 0xFF555555);
            return;
        }
        if (boomAt == 0) { boomAt = 1; sound(SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, 0.6f); }
        float e = t - 1.5f, g = Math.min(1, e / 2);
        int top = ground - (int) (g * h * 0.35f);
        c.fill(cx - 15, top, cx + 15, ground, 0xDDCC5500);
        disc(c, cx, ground, (int) (30 + g * 50), 0xBBFF7700);
        disc(c, cx - 35, top + 8, (int) (20 + g * 30), 0xEEDD4400);
        disc(c, cx + 35, top + 8, (int) (20 + g * 30), 0xEEDD4400);
        disc(c, cx, top, (int) (30 + g * 40), 0xFFFF8800);
        disc(c, cx, top, (int) (15 + g * 20), 0xFFFFDD55);
        int flash = (int) (255 * Math.max(0, 1 - e));
        c.fill(0, 0, w, h, flash << 24 | 0xFFFFFF);
        if (e > 0.8f) caption(c, "NUKE!", w, h, 0xFFFF5533);
    }

    void rocket(DrawContext c, int w, int h, float t) {
        c.fill(0, 0, w, h, 0x99000022);
        for (int i = 0; i < 70; i++) {
            int x = (i * 83) % w, y = (int) (i * 47 + t * t * 40) % h;
            c.fill(x, y, x + 2, y + 2, 0xFFFFFFFF);
        }
        int x = w / 2 + (t < 1.5f ? (int) (Math.sin(t * 60) * 3) : 0);
        int y = h - 70 - (t < 1.5f ? 0 : (int) ((t - 1.5f) * (t - 1.5f) * h / 12));
        for (int i = 0; i < 12; i++)
            disc(c, x + (int) (Math.sin(t * 30 + i) * i), y + 45 + i * 9, 14 - i, i < 4 ? 0xFFFFEE44 : 0xCCFF6600);
        c.fill(x - 16, y - 30, x + 16, y + 40, 0xFFEEEEEE);
        for (int i = 0; i < 16; i++) c.fill(x - i, y - 62 + i * 2, x + i, y - 60 + i * 2, 0xFFDD2222);
        c.fill(x - 28, y + 20, x - 16, y + 44, 0xFFDD2222);
        c.fill(x + 16, y + 20, x + 28, y + 44, 0xFFDD2222);
        disc(c, x, y - 8, 9, 0xFF3399FF);
        caption(c, "TO THE MOON!", w, h, 0xFF55FFFF);
    }

    void blackHole(DrawContext c, int w, int h, float t) {
        int cx = w / 2, cy = h / 2;
        float g = Math.min(1, t / 2) * Math.min(1, (8 - t) * 2);
        c.fill(0, 0, w, h, (int) (190 * g) << 24 | 0x08001A);
        for (int i = 0; i < 260; i++) {
            float p = (i * 0.0137f + t * 0.25f) % 1;
            float r = (1 - p) * w * 0.6f + 45 * g;
            double a = i * 2.4 + t * 2 + p * p * 9;
            int x = cx + (int) (Math.cos(a) * r), y = cy + (int) (Math.sin(a) * r * 0.55);
            c.fill(x, y, x + 3, y + 3, i % 3 == 0 ? 0xFFFFAA33 : i % 3 == 1 ? 0xFFAA55FF : 0xFFFFFFFF);
        }
        disc(c, cx, cy, (int) (52 * g), 0xFFFF9922);
        disc(c, cx, cy, (int) (46 * g), 0xFF000000);
        if (t > 1.5f) caption(c, "BLACK HOLE!!!", w, h, 0xFFDD88FF);
    }
}
