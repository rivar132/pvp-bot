package dev.warband;

import dev.warband.data.Store;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Scene scripts for scripted SMPs: config/warband/scripts/NAME.txt.
 * One command per line (any command, no leading slash needed), "wait TICKS", "loop", and # comments.
 */
public class Scripts {
    private static final class Running {
        final List<String> lines;
        int line;
        int wait;

        Running(List<String> lines) {
            this.lines = lines;
        }
    }

    private final Map<String, Running> running = new LinkedHashMap<>();

    private static Path dir() {
        return Store.configDir().resolve("scripts");
    }

    public void createExample() {
        if (Files.isDirectory(dir())) return;
        try {
            Files.createDirectories(dir());
            Files.writeString(dir().resolve("example.txt"), String.join("\n",
                    "# Stand where you want the scene, then: /wb script run example",
                    "wb team create guards",
                    "wb spawn Captain soldier hard",
                    "wait 40",
                    "wb team add guards Captain",
                    "wb say Captain Halt! Who goes there?",
                    "wait 60",
                    "wb say Captain Move along.",
                    ""), StandardCharsets.UTF_8);
        } catch (IOException e) {
            Warband.LOG.warn("Could not write example script", e);
        }
    }

    public List<String> names() {
        try (Stream<Path> files = Files.list(dir())) {
            return files.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".txt"))
                    .map(n -> n.substring(0, n.length() - 4)).sorted().toList();
        } catch (IOException e) {
            return new ArrayList<>();
        }
    }

    private net.minecraft.world.phys.Vec3 origin;
    private net.minecraft.server.level.ServerLevel originLevel;

    public boolean run(String name, net.minecraft.server.level.ServerLevel level, net.minecraft.world.phys.Vec3 at) {
        Path file = dir().resolve(name.replaceAll("[^A-Za-z0-9_\\-]", "") + ".txt");
        try {
            running.put(name, new Running(Files.readAllLines(file, StandardCharsets.UTF_8)));
        } catch (IOException e) {
            return false;
        }
        origin = at;
        originLevel = level;
        return true;
    }

    public boolean stop(String name) {
        return running.remove(name) != null;
    }

    public void clear() {
        running.clear();
    }

    public void tick(MinecraftServer server) {
        if (running.isEmpty()) return;
        for (String name : new ArrayList<>(running.keySet())) {
            Running r = running.get(name);
            if (r == null) continue;
            if (r.wait > 0) {
                r.wait--;
                continue;
            }
            // At most 10 commands per tick so a script cannot stall the server.
            for (int budget = 10; budget > 0 && r.line < r.lines.size(); budget--) {
                String line = r.lines.get(r.line++).trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                if (line.equals("loop")) {
                    r.line = 0;
                    r.wait = 1;
                    break;
                }
                if (line.startsWith("wait ")) {
                    try {
                        r.wait = Math.max(0, Integer.parseInt(line.substring(5).trim()));
                    } catch (NumberFormatException e) {
                        Warband.LOG.warn("Script {}: bad wait on line {}", name, r.line);
                    }
                    break;
                }
                var source = server.createCommandSourceStack().withSuppressedOutput();
                if (originLevel != null) source = source.withLevel(originLevel).withPosition(origin);
                server.getCommands().performPrefixedCommand(source, line);
                if (running.get(name) != r) break;
            }
            if (r.line >= r.lines.size() && r.wait == 0) running.remove(name, r);
        }
    }
}
