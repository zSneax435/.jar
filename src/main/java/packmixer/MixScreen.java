package packmixer;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public class MixScreen extends Screen {
    private static final Map<String, String> mix = new LinkedHashMap<>();
    private static final int WHITE = 0xFFFFFFFF, GRAY = 0xFFA8909E, DARK = 0xFF120A10;
    private static final String[] THEMES = {"Pink", "Lila", "Blau", "Grün", "Rot"};
    /** Akzent, Hintergrund, Karte, Hover */
    private static final int[][] COLORS = {
            {0xFFFF9EC4, 0xF0241620, 0xFF332230, 0xFF5A3A50},
            {0xFFC49EFF, 0xF01B1626, 0xFF2A2338, 0xFF4A3A62},
            {0xFF8ECBFF, 0xF0141C26, 0xFF1F2B3A, 0xFF324A66},
            {0xFF8EF0A8, 0xF0141F18, 0xFF1F3026, 0xFF325240},
            {0xFFFF8080, 0xF0241414, 0xFF332020, 0xFF5C3434}};
    private static int theme, PINK, BG, CARD, HOVER;
    static { setTheme(0); }

    private static void setTheme(int i) {
        theme = Math.floorMod(i, THEMES.length);
        PINK = COLORS[theme][0];
        BG = COLORS[theme][1];
        CARD = COLORS[theme][2];
        HOVER = COLORS[theme][3];
    }

    private static final String CRYSTAL = "entity/end_crystal/end_crystal.png";

    private record Tex(Identifier id, int w, int h) {}
    private record Hit(int x, int y, int w, int h, Runnable action) {}
    private record Face(float depth, Matrix3x2f matrix, Tex tex, int u, int v, int size, int tw, int th, int color) {}

    private final Map<String, Map<String, Map<String, Tex>>> cache = new HashMap<>();
    private final List<Hit> hits = new ArrayList<>();
    private final List<Face> faces = new ArrayList<>();
    private String category = "Crystal", status = "", hovered;
    private EditBox search;
    private int scroll, maxScroll, textureCount;
    private float smooth;
    private long opened = System.currentTimeMillis();

    public MixScreen() {
        super(Component.literal("Pack Mixer"));
        load();
    }

    @Override
    protected void init() {
        String old = search == null ? "" : search.getValue();
        search = new EditBox(font, 14, 0, width - 144, 16, Component.literal("Pack suchen"));
        search.setBordered(false);
        search.setHint(Component.literal("Pack suchen ..."));
        search.setValue(old);
        search.setResponder(s -> scroll = 0);
        addRenderableWidget(search);
    }

    /** Alle Packs mit Texturen für die Kategorie (einmal geladen). */
    private Map<String, Map<String, Tex>> packs(String cat) {
        Map<String, Map<String, Tex>> result = cache.get(cat);
        if (result != null) return result;
        result = new LinkedHashMap<>();
        for (String pack : Packs.list()) {
            Map<String, Tex> textures = new TreeMap<>();
            try {
                Packs.forEach(pack, cat, (rel, file) -> {
                    if (!rel.endsWith(".png")) return;
                    try (InputStream in = Files.newInputStream(file)) {
                        NativeImage image = NativeImage.read(in);
                        Identifier id = Identifier.fromNamespaceAndPath("packmixer", "preview/" + textureCount++);
                        minecraft.getTextureManager().register(id, new DynamicTexture(id::toString, image));
                        textures.put(rel, new Tex(id, image.getWidth(), image.getHeight()));
                    }
                });
            } catch (Exception e) { /* kaputtes Pack überspringen */ }
            if (!textures.isEmpty()) result.put(pack, textures);
        }
        cache.put(cat, result);
        return result;
    }

    @Override
    public void removed() {
        for (var c : cache.values())
            for (var p : c.values())
                for (Tex t : p.values()) minecraft.getTextureManager().release(t.id());
        cache.clear();
    }

    private static void box(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x + 2, y, x + w - 2, y + h, color);
        g.fill(x, y + 2, x + 2, y + h - 2, color);
        g.fill(x + w - 2, y + 2, x + w, y + h - 2, color);
    }

    /** Weiches Leuchten um ein Rechteck. */
    private static void glow(GuiGraphics g, int x, int y, int w, int h, float strength) {
        for (int i = 3; i >= 1; i--) {
            int alpha = (int) (strength * (80 - i * 20));
            box(g, x - i, y - i, w + i * 2, h + i * 2, alpha << 24 | (PINK & 0xFFFFFF));
        }
    }

    private static float pulse() {
        return 0.75f + 0.25f * (float) Math.sin(System.currentTimeMillis() / 250.0);
    }

    /** Aufsteigende pinke Funken im Hintergrund. */
    private void particles(GuiGraphics g) {
        double time = System.currentTimeMillis() / 1000.0;
        for (int i = 0; i < 60; i++) {
            double rise = (time * (6 + i % 7 * 3) + i * 53) % (height - 16);
            int px = 8 + (int) ((i * 97 + Math.sin(time + i) * 6 + width) % (width - 18));
            int py = height - 8 - (int) rise;
            int alpha = (int) (130 * Math.sin(Math.PI * rise / (height - 16)));
            int size = i % 5 == 0 ? 2 : 1;
            g.fill(px, py, px + size, py + size, alpha << 24 | (PINK & 0xFFFFFF));
        }
    }

    private void sound(float pitch) {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, pitch));
    }

    private void text(GuiGraphics g, String s, int x, int y, int maxWidth, int color) {
        g.drawString(font, font.plainSubstrByWidth(s, maxWidth), x, y, color);
    }

    private static String clean(String pack) {
        return pack.replace(".zip", "").replaceAll("[§&].", "");
    }

    private void button(GuiGraphics g, String label, int x, int y, int w, boolean active, int mx, int my, Runnable action) {
        boolean over = mx >= x && mx < x + w && my >= y && my < y + 14;
        if (over || active) glow(g, x, y, w, 14, active ? pulse() * 0.8f : 0.6f);
        box(g, x, y, w, 14, active ? PINK : over ? HOVER : CARD);
        g.drawString(font, font.plainSubstrByWidth(label, w - 4), x + (w - Math.min(w - 4, font.width(label))) / 2, y + 3,
                active ? DARK : WHITE, !active);
        hits.add(new Hit(x, y, w, 14, action));
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        hits.clear();
        int right = width - 116, areaW = right - 16;
        box(g, 4, 4, width - 8, height - 8, BG);
        g.fillGradient(6, 6, width - 6, height / 2, 0x40000000 | (PINK & 0xFFFFFF), PINK & 0xFFFFFF);
        particles(g);
        Map<String, Map<String, Tex>> all = packs(category);
        String brand = "Sneax´s Essentials";
        g.drawString(font, brand, 12, 10, PINK);
        int after = 24 + font.width(brand);
        text(g, category, after, 10, areaW, WHITE);
        text(g, all.size() + " Packs dafür", after + 8 + font.width(category), 10, areaW, GRAY);

        button(g, "Theme: " + THEMES[theme], right - 90, 7, 82, false, mx, my, () -> {
            setTheme(theme + 1);
            try { save(); } catch (IOException ex) { status = "Fehler: " + ex.getMessage(); }
        });

        int x = 10, y = 23;
        for (String c : Packs.CATEGORIES.keySet()) {
            int w = font.width(c) + 10;
            if (x + w > right - 6) { x = 10; y += 16; }
            button(g, c, x, y, w, c.equals(category), mx, my, () -> {
                category = c; scroll = 0; smooth = 0; hovered = null; opened = System.currentTimeMillis();
            });
            x += w + 3;
        }

        // Große Vorschau
        y += 19;
        String shown = hovered != null && all.containsKey(hovered) ? hovered : mix.get(category);
        box(g, 10, y, areaW, 58, CARD);
        box(g, 14, y + 4, 50, 50, DARK);
        if (shown != null && all.containsKey(shown)) {
            preview(g, all.get(shown), 14, y + 4, 50);
            text(g, clean(shown), 72, y + 16, areaW - 70, WHITE);
            text(g, shown.endsWith(".zip") ? "Zip-Datei" : "Ordner", 72, y + 30, areaW - 70, GRAY);
        } else {
            text(g, "Fahr mit der Maus über ein Pack", 72, y + 25, areaW - 70, GRAY);
        }

        y += 62;
        glow(g, 10, y - 1, areaW, 15, search.isFocused() ? 0.9f : 0.25f);
        box(g, 10, y - 1, areaW, 15, DARK);
        search.setY(y + 3);
        y += 20;

        // Raster
        List<String> list = all.keySet().stream()
                .filter(p -> p.toLowerCase().contains(search.getValue().toLowerCase())).toList();
        int cols = Math.max(1, areaW / 68), bottom = height - 10;
        maxScroll = Math.max(0, (list.size() + cols - 1) / cols * 72 - (bottom - y));
        scroll = Math.min(scroll, maxScroll);
        hovered = null;
        smooth += (scroll - smooth) * 0.25f;
        g.enableScissor(6, y - 1, right - 4, bottom);
        for (int i = 0; i < list.size(); i++) {
            String pack = list.get(i);
            float in = Math.max(0, Math.min(1, (System.currentTimeMillis() - opened - i * 25L) / 250f));
            int slide = (int) ((1 - in) * (1 - in) * 30);
            int tx = 10 + i % cols * 68, ty = y + 4 + i / cols * 72 - Math.round(smooth) + slide;
            if (ty > bottom || ty + 68 < y) continue;
            boolean over = mx >= tx && mx < tx + 64 && my >= Math.max(ty, y) && my < Math.min(ty + 68, bottom);
            boolean selected = pack.equals(mix.get(category));
            if (over) hovered = pack;
            if (over) ty -= 2;
            if (selected) glow(g, tx, ty, 64, 68, pulse());
            else if (over) glow(g, tx, ty, 64, 68, 0.7f);
            box(g, tx, ty, 64, 68, selected ? PINK : over ? HOVER : CARD);
            box(g, tx + 4, ty + 3, 56, 52, DARK);
            preview(g, all.get(pack), tx + 6, ty + 3, 52);
            g.drawString(font, font.plainSubstrByWidth(clean(pack), 58), tx + 4, ty + 58, selected ? DARK : WHITE, !selected);
            if (selected) g.drawString(font, "✔", tx + 50, ty + 6, PINK);
            int top = Math.max(ty, y);
            hits.add(new Hit(tx, top, 64, Math.min(ty + 68, bottom) - top, () -> {
                if (selected) mix.remove(category); else mix.put(category, pack);
            }));
        }
        g.disableScissor();

        // Seitenleiste
        box(g, right, 10, 106, height - 62, CARD);
        text(g, "Dein Mix (" + mix.size() + ")", right + 8, 17, 94, PINK);
        int line = 34;
        for (var e : mix.entrySet()) {
            if (line > height - 76) break;
            text(g, e.getKey(), right + 8, line, 94, WHITE);
            text(g, clean(e.getValue()), right + 8, line + 8, 94, GRAY);
            line += 17;
        }
        text(g, status, right + 8, height - 64, 94, PINK);
        button(g, "Übernehmen", right, height - 46, 106, !mix.isEmpty(), mx, my, () -> {
            try { save(); Packs.apply(mix); status = "Fertig!";
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.PLAYER_LEVELUP, 1.2f)); }
            catch (Exception ex) { status = "Fehler: " + ex.getMessage(); }
        });
        button(g, "Reset", right, height - 29, 52, false, mx, my, mix::clear);
        button(g, "Fertig", right + 54, height - 29, 52, false, mx, my, this::onClose);
        super.render(g, mx, my, delta);
    }

    private void preview(GuiGraphics g, Map<String, Tex> t, int x, int y, int size) {
        float cx = x + size / 2f, cy = y + size / 2f;
        Matrix4f view = new Matrix4f().rotateX(0.45f);
        if (category.equals("Crystal")) {
            float time = (System.currentTimeMillis() % 1_000_000) / 1000f;
            // Obsidian: aus deinem Mix, sonst die Textur aus dem Spiel
            Tex obsidian = new Tex(Identifier.withDefaultNamespace("textures/block/obsidian.png"), 16, 16);
            String chosen = mix.get("Obsidian");
            if (chosen != null) {
                var own = packs("Obsidian").get(chosen);
                if (own != null) obsidian = own.getOrDefault("block/obsidian.png", obsidian);
            }
            block(new Matrix4f(view).rotateY(0.785f), obsidian, cx, cy + size * 0.24f, size * 0.36f);
            flush(g);

            Tex crystal = t.getOrDefault(CRYSTAL,
                    new Tex(Identifier.withDefaultNamespace("textures/" + CRYSTAL), 64, 32));
            float bob = (float) Math.sin(time * 2) * size * 0.025f;
            float cyc = cy - size * 0.17f + bob, s = size * 0.3f, axis = 0.7071f;
            Matrix4f m = new Matrix4f(view).rotateY(time * 1.5f).rotate(1.047f, axis, 0, axis);
            cube(m, crystal, 0, cx, cyc, s, false);
            m.scale(0.875f).rotate(1.047f, axis, 0, axis).rotateY(time * 1.5f);
            cube(m, crystal, 0, cx, cyc, s, false);
            m.scale(0.875f).rotate(1.047f, axis, 0, axis).rotateY(time * 1.5f);
            cube(m, crystal, 32, cx, cyc, s, true);
            flush(g);
        } else if (category.equals("Obsidian")) {
            block(new Matrix4f(view).rotateY(0.785f), t.values().iterator().next(), cx, cy, size * 0.55f);
            flush(g);
        } else if (category.equals("Feuer")) {
            Tex fire = t.getOrDefault("block/fire_1.png",
                    t.getOrDefault("block/fire_0.png", t.values().iterator().next()));
            int frame = fire.w(), count = Math.max(1, fire.h() / frame);
            int now = (int) (System.currentTimeMillis() / 50 % count); // ein Bild pro Tick
            g.blit(RenderPipelines.GUI_TEXTURED, fire.id(), x + 2, y + 2, 0, now * frame,
                    size - 4, size - 4, frame, frame, fire.w(), fire.h());
        } else if (category.equals("Hotbar")) {
            Tex hotbar = t.get("gui/sprites/hud/hotbar.png");
            if (hotbar != null) { // die ersten drei Slots
                g.blit(RenderPipelines.GUI_TEXTURED, hotbar.id(), x + 1, y + size / 2 - (size - 2) * 11 / 62,
                        0, 0, size - 2, (size - 2) * 22 / 62, 62, 22, 182, 22);
            } else {
                Tex first = t.values().iterator().next();
                g.blit(RenderPipelines.GUI_TEXTURED, first.id(), x + 2, y + 2, 0, 0,
                        size - 4, size - 4, first.w(), first.h(), first.w(), first.h());
            }
        } else if (category.equals("Inventar") || category.equals("Kisten") || category.equals("Menüs")) {
            boolean chest = category.equals("Kisten");
            Tex menu = t.getOrDefault(chest ? "gui/container/generic_54.png"
                    : category.equals("Inventar") ? "gui/container/inventory.png" : "gui/container/crafting_table.png",
                    t.values().iterator().next());
            int high = chest ? 222 : 166, w = (size - 2) * 176 / high; // sichtbarer Teil der 256x256-Datei
            w = Math.min(w, size - 2);
            g.blit(RenderPipelines.GUI_TEXTURED, menu.id(), x + (size - w) / 2, y + 1, 0, 0,
                    w, size - 2, 176, high, 256, 256);
        } else if (category.equals("Buttons")) {
            Tex widget = t.getOrDefault("gui/sprites/widget/button.png", t.values().iterator().next());
            g.blit(RenderPipelines.GUI_TEXTURED, widget.id(), x + 1, y + size / 2 - 7, 0, 0,
                    size - 2, 14, widget.w(), widget.h(), widget.w(), widget.h());
        } else if (category.equals("Rüstung")) {
            armor(g, t, x, y, size);
        } else if (category.equals("Glint")) {
            Tex glint = t.getOrDefault("misc/enchanted_glint_item.png", t.values().iterator().next());
            int s = size - 4, off = (int) (System.currentTimeMillis() / 60 % s);
            // läuft durch: rechter Teil, dahinter wieder der Anfang
            g.blit(RenderPipelines.GUI_TEXTURED, glint.id(), x + 2, y + 2, off, 0, s - off, s, s - off, s, s, s);
            if (off > 0)
                g.blit(RenderPipelines.GUI_TEXTURED, glint.id(), x + 2 + s - off, y + 2, 0, 0, off, s, off, s, s, s);
        } else {
            String wanted = switch (category) {
                case "Anchor" -> "block/respawn_anchor_side4.png"; // gerade von vorne
                case "Glowstone" -> "block/glowstone.png";
                default -> "item/";
            };
            Tex tex = t.getOrDefault(wanted, t.entrySet().stream().filter(e -> e.getKey().startsWith("item/"))
                    .map(Map.Entry::getValue).reduce((a, b) -> b).orElse(t.values().iterator().next()));
            int s = size * 3 / 4, frame = Math.min(tex.w(), tex.h());
            g.blit(RenderPipelines.GUI_TEXTURED, tex.id(), x + (size - s) / 2, y + (size - s) / 2,
                    0, 0, s, s, frame, frame, tex.w(), tex.h());
        }
    }

    /** Ganze Rüstung von vorne (16 x 32 Modellpixel). */
    private void armor(GuiGraphics g, Map<String, Tex> t, int x, int y, int size) {
        Tex top = layer(t, "humanoid"), legs = layer(t, "humanoid_leggings");
        if (top == null && legs == null) { // Pack hat nur Item-Bilder: alle vier zeigen
            String[] pieces = {"helmet", "chestplate", "leggings", "boots"};
            int s = size / 2 - 2;
            for (int i = 0; i < 4; i++) {
                Tex item = t.getOrDefault("item/netherite_" + pieces[i] + ".png",
                        t.get("item/diamond_" + pieces[i] + ".png"));
                if (item == null) continue;
                g.blit(RenderPipelines.GUI_TEXTURED, item.id(), x + 2 + i % 2 * s, y + 2 + i / 2 * s,
                        0, 0, s, s, item.w(), item.w(), item.w(), item.h());
            }
            return;
        }
        float scale = (size - 4) / 32f;
        g.pose().pushMatrix();
        g.pose().translate(x + size / 2f - 8 * scale, y + 2);
        g.pose().scale(scale, scale);
        if (legs != null) {
            part(g, legs, 4, 20, 4, 12, 4, 20, false);   // Beine
            part(g, legs, 4, 20, 4, 12, 8, 20, true);
            part(g, legs, 20, 20, 8, 12, 4, 8, false);   // Hüfte
        }
        if (top != null) {
            part(g, top, 4, 20, 4, 12, 4, 20, false);    // Stiefel
            part(g, top, 4, 20, 4, 12, 8, 20, true);
            part(g, top, 20, 20, 8, 12, 4, 8, false);    // Brustplatte
            part(g, top, 44, 20, 4, 12, 0, 8, false);    // Arme
            part(g, top, 44, 20, 4, 12, 12, 8, true);
            part(g, top, 8, 8, 8, 8, 4, 0, false);       // Helm
            part(g, top, 40, 8, 8, 8, 4, 0, false);
        }
        g.pose().popMatrix();
    }

    private static Tex layer(Map<String, Tex> t, String folder) {
        String base = "entity/equipment/" + folder + "/";
        return t.getOrDefault(base + "netherite.png", t.get(base + "diamond.png"));
    }

    /** u/v/w/h sind Pixel der 64x32-Rüstungstextur. */
    private static void part(GuiGraphics g, Tex tex, int u, int v, int w, int h, int x, int y, boolean mirror) {
        g.blit(RenderPipelines.GUI_TEXTURED, tex.id(), x, y, mirror ? u + w : u, v, w, h,
                mirror ? -w : w, h, 64, 32);
    }

    private void block(Matrix4f m, Tex tex, float cx, float cy, float s) {
        int th = 16 * tex.h() / tex.w(); // animierte Texturen: erstes Bild
        for (int i = 0; i < 6; i++) face(m, i, tex, 0, 0, 16, 16, th, cx, cy, s, true);
    }

    private void cube(Matrix4f m, Tex tex, int u, float cx, float cy, float s, boolean cull) {
        int[][] uv = {{8, 8}, {16, 8}, {24, 8}, {0, 8}, {8, 0}, {16, 0}};
        for (int i = 0; i < 6; i++) face(m, i, tex, u + uv[i][0], uv[i][1], 8, 64, 32, cx, cy, s, cull);
    }

    /** Ecke oben links, Richtung rechts, Richtung unten: vorne, rechts, hinten, links, oben, unten. */
    private static final float[][] SIDES = {
            {-.5f, .5f, .5f, 1, 0, 0, 0, -1, 0}, {.5f, .5f, .5f, 0, 0, -1, 0, -1, 0},
            {.5f, .5f, -.5f, -1, 0, 0, 0, -1, 0}, {-.5f, .5f, -.5f, 0, 0, 1, 0, -1, 0},
            {-.5f, .5f, -.5f, 1, 0, 0, 0, 0, 1}, {-.5f, -.5f, .5f, 1, 0, 0, 0, 0, -1}};

    private void face(Matrix4f m, int i, Tex tex, int u, int v, int size, int tw, int th,
                      float cx, float cy, float s, boolean cull) {
        float[] f = SIDES[i];
        Vector3f o = m.transformPosition(new Vector3f(f[0], f[1], f[2]));
        Vector3f a = m.transformDirection(new Vector3f(f[3], f[4], f[5]));
        Vector3f b = m.transformDirection(new Vector3f(f[6], f[7], f[8]));
        float ux = a.x * s / 16, uy = -a.y * s / 16, vx = b.x * s / 16, vy = -b.y * s / 16;
        boolean back = ux * vy - uy * vx < 0;
        if (back && cull) return;
        float ox = cx + o.x * s, oy = cy - o.y * s;
        // Rückseiten gespiegelt zeichnen, sonst blendet die Grafikkarte sie aus
        Matrix3x2f matrix = back
                ? new Matrix3x2f(-ux, -uy, vx, vy, ox + ux * 16, oy + uy * 16)
                : new Matrix3x2f(ux, uy, vx, vy, ox, oy);
        int color = i == 4 ? 0xFFFFFFFF : i % 2 == 0 ? 0xFFD8D8D8 : 0xFFB0B0B0;
        float depth = o.z + (a.z + b.z) / 2;
        faces.add(new Face(depth, matrix, tex, back ? u + size : u, v, back ? -size : size, tw, th, color));
    }

    /** Von hinten nach vorne zeichnen. */
    private void flush(GuiGraphics g) {
        faces.sort(Comparator.comparingDouble(Face::depth));
        for (Face f : faces) {
            g.pose().pushMatrix();
            g.pose().mul(f.matrix());
            g.blit(RenderPipelines.GUI_TEXTURED, f.tex().id(), 0, 0, f.u(), f.v(), 16, 16,
                    f.size(), Math.abs(f.size()), f.tw(), f.th(), f.color());
            g.pose().popMatrix();
        }
        faces.clear();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        for (Hit h : hits) {
            if (event.x() >= h.x() && event.x() < h.x() + h.w() && event.y() >= h.y() && event.y() < h.y() + h.h()) {
                sound(1.0f);
                h.action().run();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (dy * 24)));
        return true;
    }

    private static Path config() { return Packs.dir().resolveSibling("packmixer.properties"); }

    private static void load() {
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(config())) { p.load(r); } catch (IOException e) { return; }
        try { setTheme(Integer.parseInt(p.getProperty("theme", "0"))); }
        catch (NumberFormatException e) { setTheme(0); }
        mix.clear();
        for (String c : Packs.CATEGORIES.keySet()) {
            String pack = p.getProperty(c);
            if (pack != null && Files.exists(Packs.dir().resolve(pack))) mix.put(c, pack);
        }
    }

    private static void save() throws IOException {
        Properties p = new Properties();
        p.putAll(mix);
        p.setProperty("theme", String.valueOf(theme));
        try (Writer w = Files.newBufferedWriter(config())) { p.store(w, null); }
    }
}
