import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;

import java.nio.file.Files;
import java.nio.file.Path;

public class CheckMeta {
    public static void main(String[] args) throws Exception {
        try {
            Class.forName("net.minecraft.SharedConstants").getMethod("tryDetectVersion").invoke(null);
            Class.forName("net.minecraft.server.Bootstrap").getMethod("bootStrap").invoke(null);
        } catch (Exception ignored) {
            // older versions
        }
        Class<?> section = Class.forName("net.minecraft.server.packs.metadata.pack.PackMetadataSection");
        Object found = null;
        for (String name : new String[]{"CLIENT_TYPE", "TYPE", "CODEC"}) {
            try {
                found = section.getField(name).get(null);
                System.out.println("Using PackMetadataSection." + name);
                break;
            } catch (NoSuchFieldException ignored) {
                // try the next one
            }
        }
        if (!(found instanceof Codec<?>)) {
            found = Class.forName("net.minecraft.server.packs.metadata.MetadataSectionType").getMethod("codec").invoke(found);
        }
        JsonElement pack = JsonParser.parseString(Files.readString(Path.of(args[0]))).getAsJsonObject().get("pack");
        var result = ((Codec<?>) found).parse(JsonOps.INSTANCE, pack);
        System.out.println("META " + result);
        System.exit(result.error().isPresent() ? 1 : 0);
    }
}
