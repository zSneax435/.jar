package packmixer;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public class MixScreen extends Screen {
    private static final Map<String, String> mix = new LinkedHashMap<>();
    private final Map<String, Preview> previews = new LinkedHashMap<>(); // Pack -> Vorschaubild
    private final List<Tile> tiles = new ArrayList<>();
    private List<String> packs;
    private String category = "Crystal", search = "", status = "";
    private int page;

    private record Preview(Identifier id, int width, int height) {}
    private record Tile(Preview preview, int x, int y) {}

    public MixScreen() {
        super(Component.literal("Pack Mixer"));
        load();
    }

    @Override
    protected void init() {
        if (packs == null) scan();
        tiles.clear();
        int y = 30;
        for (String c : Packs.CATEGORIES.keySet()) {
            String label = (c.equals(category) ? "> " : "") + c + (mix.containsKey(c) ? " *" : "");
            button(label, 8, y, 90, () -> { category = c; page = 0; previews.clear(); packs = null; rebuildWidgets(); });
            y += 22;
        }

        EditBox box = new EditBox(font, 108, 8, 160, 18, Component.literal("Suchen"));
        box.setValue(search);
        box.setResponder(s -> {
            search = s; page = 0; rebuildWidgets();
            children().stream().filter(w -> w instanceof EditBox).findFirst().ifPresent(this::setFocused);
        });
        addRenderableWidget(box);

        List<String> shown = packs.stream()
                .filter(p -> p.toLowerCase().contains(search.toLowerCase())).toList();
        int cols = Math.max(1, (width - 112) / 100);
        int rows = Math.max(1, (height - 70) / 58);
        int perPage = cols * rows;
        int pages = Math.max(1, (shown.size() + perPage - 1) / perPage);
        page = Math.floorMod(page, pages);
        for (int i = page * perPage; i < Math.min(shown.size(), (page + 1) * perPage); i++) {
            String pack = shown.get(i);
            int x = 108 + (i % perPage % cols) * 100, top = 32 + (i % perPage / cols) * 58;
            tiles.add(new Tile(previews.get(pack), x + 32, top));
            String name = pack.replace(".zip", "").replaceAll("[§&].", "");
            boolean selected = pack.equals(mix.get(category));
            button((selected ? "✔ " : "") + font.plainSubstrByWidth(name, 76), x, top + 34, 96, () -> {
                if (selected) mix.remove(category); else mix.put(category, pack);
                rebuildWidgets();
            });
        }

        int bottom = height - 26;
        button("<", 108, bottom, 20, () -> { page--; rebuildWidgets(); });
        button(">", 132, bottom, 20, () -> { page++; rebuildWidgets(); });
        button("Zurücksetzen", width - 196, bottom, 90, () -> { mix.clear(); rebuildWidgets(); });
        button("Übernehmen", width - 100, bottom, 92, () -> {
            try { save(); Packs.apply(mix); status = "Fertig!"; }
            catch (Exception e) { status = "Fehler: " + e.getMessage(); }
        });
    }

    private void button(String text, int x, int y, int w, Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(text), b -> action.run()).bounds(x, y, w, 20).build());
    }

    /** Nur Packs anzeigen, die für die Kategorie etwas haben; Vorschau laden. */
    private void scan() {
        packs = new ArrayList<>();
        for (String pack : Packs.list()) {
            Map<String, byte[]> images = new TreeMap<>();
            try {
                Packs.forEach(pack, category, (rel, file) -> {
                    if (rel.endsWith(".png")) images.put(rel, Files.readAllBytes(file));
                });
                if (images.isEmpty()) continue;
                packs.add(pack);
                // "item/..." sortiert hinter "block/" und "entity/", sieht aber am besten aus
                String best = images.keySet().stream().filter(k -> k.startsWith("item/")).findFirst()
                        .orElse(images.keySet().iterator().next());
                NativeImage image = NativeImage.read(new ByteArrayInputStream(images.get(best)));
                Identifier id = Identifier.fromNamespaceAndPath("packmixer", "preview/" + previews.size());
                minecraft.getTextureManager().register(id, new DynamicTexture(id::toString, image));
                previews.put(pack, new Preview(id, image.getWidth(), image.getHeight()));
            } catch (Exception e) {
                // kaputtes Pack oder Bild: ohne Vorschau weitermachen
            }
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        for (Tile t : tiles) {
            Preview p = t.preview();
            if (p == null) continue;
            int s = Math.min(p.width(), p.height()); // animierte Texturen: erstes Bild
            g.blit(RenderPipelines.GUI_TEXTURED, p.id(), t.x(), t.y(), 0, 0, 32, 32, s, s, p.width(), p.height());
        }
        g.drawString(font, status, 162, height - 20, 0xFFFFFFFF);
    }

    private static Path config() { return Packs.dir().resolveSibling("packmixer.properties"); }

    private static void load() {
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(config())) { p.load(r); } catch (IOException e) { return; }
        mix.clear();
        for (String c : Packs.CATEGORIES.keySet()) {
            String pack = p.getProperty(c);
            if (pack != null && Files.exists(Packs.dir().resolve(pack))) mix.put(c, pack);
        }
    }

    private static void save() throws IOException {
        Properties p = new Properties();
        p.putAll(mix);
        try (Writer w = Files.newBufferedWriter(config())) { p.store(w, null); }
    }
}
