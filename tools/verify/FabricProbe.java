import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.launch.knot.Knot;

/** Run model checks through Fabric so Yarn package access and mixins match the dev client. */
public final class FabricProbe {
    public static void main(String[] args) throws Exception {
        ClassLoader loader = new Knot(EnvType.CLIENT).init(new String[]{"--gameDir", "build/iteration13/game"});
        for (String target : new String[]{"net.minecraft.server.world.ServerWorld", "net.minecraft.server.network.ServerPlayNetworkHandler",
                "net.minecraft.server.network.ServerPlayerEntity"}) loader.loadClass(target);
        loader.loadClass("com.tetogotchi.entity.DiaryClickCheck").getMethod("run").invoke(null);
        for (String name : args) {
            loader.loadClass("com.tetogotchi." + name).getMethod("run").invoke(null);
        }
    }
}
