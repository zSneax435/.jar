package packmixer;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;

/** Liest die Packs und baut daraus das Pack "MeinMix". */
final class Packs {
    static final String OUT = "MeinMix";

    /** Name im Menü -> Anfänge der Texturpfade unter assets/minecraft/textures/ */
    static final Map<String, String[]> CATEGORIES = new LinkedHashMap<>();
    static {
        add("Crystal", "item/end_crystal.", "entity/end_crystal/");
        add("Obsidian", "block/obsidian.");
        add("Goldapfel", "item/golden_apple.");
        add("Enderperle", "item/ender_pearl.");
        add("Anchor", "block/respawn_anchor_");
        add("Glowstone", "block/glowstone.", "item/glowstone_dust.");
        add("Totem", "item/totem_of_undying.");
        add("Schwert", "item/netherite_sword.", "item/diamond_sword.");
        add("Axt", "item/netherite_axe.", "item/diamond_axe.");
        add("Spitzhacke", "item/netherite_pickaxe.", "item/diamond_pickaxe.");
        add("Mace", "item/mace.");
        add("Wind Charge", "item/wind_charge.", "entity/projectiles/wind_charge", "entity/wind_charge");
        add("Bogen", "item/bow.", "item/bow_pulling_");
        add("Hotbar", "gui/sprites/hud/hotbar");
        add("Inventar", "gui/container/inventory.", "gui/container/creative_inventory/");
        add("Kisten", "gui/container/generic_54.", "gui/container/shulker_box.");
        add("Menüs", "gui/container/crafting_table.", "gui/container/furnace.", "gui/container/anvil.",
                "gui/container/enchanting_table.", "gui/container/brewing_stand.");
        add("Buttons", "gui/sprites/widget/");
        add("Glint", "misc/enchanted_glint", "misc/enchanted_item_glint");
        add("Cobweb", "block/cobweb.");
        add("Feuer", "block/fire_", "block/soul_fire_");
        add("Rüstung", "entity/equipment/humanoid", "item/netherite_helmet.", "item/netherite_chestplate.",
                "item/netherite_leggings.", "item/netherite_boots.", "item/diamond_helmet.",
                "item/diamond_chestplate.", "item/diamond_leggings.", "item/diamond_boots.");
    }
    private static void add(String name, String... paths) { CATEGORIES.put(name, paths); }

    static Path dir() { return Minecraft.getInstance().getResourcePackDirectory(); }

    static List<String> list() {
        try (Stream<Path> s = Files.list(dir())) {
            return s.filter(p -> Files.isDirectory(p) || p.toString().toLowerCase().endsWith(".zip"))
                    .map(p -> p.getFileName().toString())
                    .filter(n -> !n.equals(OUT))
                    .sorted(String.CASE_INSENSITIVE_ORDER).toList();
        } catch (IOException e) { return List.of(); }
    }

    interface Visitor { void visit(String relative, Path file) throws IOException; }

    /** Ruft v für jede Textur des Packs auf, die zur Kategorie gehört. */
    static void forEach(String pack, String category, Visitor v) throws IOException {
        Path p = dir().resolve(pack);
        if (Files.isDirectory(p)) {
            walk(p, category, v);
        } else {
            try (FileSystem zip = FileSystems.newFileSystem(p)) {
                walk(zip.getPath("/"), category, v);
            }
        }
    }

    private static void walk(Path root, String category, Visitor v) throws IOException {
        Path textures = root.resolve("assets/minecraft/textures");
        if (!Files.isDirectory(textures)) return;
        List<Path> files;
        try (Stream<Path> s = Files.walk(textures)) { files = s.filter(Files::isRegularFile).toList(); }
        for (Path f : files) {
            String rel = textures.relativize(f).toString().replace('\\', '/');
            if (!rel.endsWith(".png") && !rel.endsWith(".png.mcmeta")) continue;
            for (String prefix : CATEGORIES.get(category)) {
                if (rel.startsWith(prefix)) { v.visit(rel, f); break; }
            }
        }
    }

    static void apply(Map<String, String> mix) throws IOException {
        Path out = dir().resolve(OUT);
        if (Files.exists(out)) {
            try (Stream<Path> s = Files.walk(out)) {
                for (Path p : s.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
        Path textures = out.resolve("assets/minecraft/textures");
        Files.createDirectories(textures);
        Files.writeString(out.resolve("pack.mcmeta"),
                "{\"pack\":{\"description\":\"Mein Mix\",\"min_format\":75,\"max_format\":75}}");
        for (var entry : mix.entrySet()) {
            forEach(entry.getValue(), entry.getKey(), (rel, file) -> {
                Path target = textures.resolve(rel);
                Files.createDirectories(target.getParent());
                Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
            });
        }

        Minecraft mc = Minecraft.getInstance();
        var repo = mc.getResourcePackRepository();
        repo.reload();
        repo.removePack("file/" + OUT);
        repo.addPack("file/" + OUT); // ganz oben, überschreibt die anderen
        var before = List.copyOf(mc.options.resourcePacks);
        mc.options.updateResourcePacks(repo);
        if (mc.options.resourcePacks.equals(before)) mc.reloadResourcePacks();
    }
}
