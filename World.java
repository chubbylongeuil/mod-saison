package ca.saisons;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

/** Calendrier et feuilles tombées, sauvegardés dans le dossier du monde. */
public class World {
    public record Leaf(String block, int distance) {}

    public long ticks;
    public final Map<Long, Map<BlockPos, Leaf>> leaves = new HashMap<>();
    public final Set<BlockPos> litter = new HashSet<>(); // feuilles mortes posées par le mod
    public boolean disasters; // /catastrophes on
    public final List<BlockPos> burned = new ArrayList<>();
    public final List<BlockPos> dried = new ArrayList<>();
    public final List<BlockPos> flooded = new ArrayList<>();
    private Path file;

    public static long key(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) ^ (chunkZ & 0xffffffffL);
    }

    public static World load(MinecraftServer server) {
        World w = new World();
        w.file = server.getWorldPath(LevelResource.ROOT).resolve("saisons.txt");
        if (!Files.exists(w.file)) return w;
        try {
            List<String> lines = Files.readAllLines(w.file, StandardCharsets.UTF_8);
            w.ticks = Long.parseLong(lines.get(0));
            for (String line : lines.subList(1, lines.size())) {
                String[] s = line.split(" ");
                if (s[0].equals("C")) {
                    w.disasters = true;
                    continue;
                }
                if (s[0].equals("B") || s[0].equals("D") || s[0].equals("F")) {
                    List<BlockPos> list = s[0].equals("B") ? w.burned : s[0].equals("D") ? w.dried : w.flooded;
                    list.add(new BlockPos(Integer.parseInt(s[1]), Integer.parseInt(s[2]), Integer.parseInt(s[3])));
                    continue;
                }
                if (s[0].equals("L")) {
                    w.litter.add(new BlockPos(Integer.parseInt(s[1]), Integer.parseInt(s[2]), Integer.parseInt(s[3])));
                    continue;
                }
                BlockPos pos = new BlockPos(Integer.parseInt(s[0]), Integer.parseInt(s[1]), Integer.parseInt(s[2]));
                w.leaves.computeIfAbsent(key(pos.getX() >> 4, pos.getZ() >> 4), k -> new HashMap<>())
                        .put(pos, new Leaf(s[3], Integer.parseInt(s[4])));
            }
        } catch (IOException e) {
            // On arrête le chargement pour ne pas écraser une sauvegarde illisible.
            throw new IllegalStateException("Impossible de lire " + w.file, e);
        }
        return w;
    }

    public void save() {
        List<String> lines = new ArrayList<>();
        lines.add(Long.toString(ticks));
        leaves.values().forEach(chunk -> chunk.forEach((p, l) ->
                lines.add(p.getX() + " " + p.getY() + " " + p.getZ() + " " + l.block() + " " + l.distance())));
        litter.forEach(p -> lines.add("L " + p.getX() + " " + p.getY() + " " + p.getZ()));
        if (disasters) lines.add("C");
        burned.forEach(p -> lines.add("B " + p.getX() + " " + p.getY() + " " + p.getZ()));
        dried.forEach(p -> lines.add("D " + p.getX() + " " + p.getY() + " " + p.getZ()));
        flooded.forEach(p -> lines.add("F " + p.getX() + " " + p.getY() + " " + p.getZ()));
        try {
            Path temp = file.resolveSibling("saisons.tmp");
            Files.write(temp, lines, StandardCharsets.UTF_8);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            System.err.println("[Saisons] Sauvegarde impossible : " + e);
        }
    }
}
