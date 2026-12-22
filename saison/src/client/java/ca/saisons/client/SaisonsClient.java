package ca.saisons.client;

import ca.saisons.SeasonPayload;
import ca.saisons.Saisons;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;

public class SaisonsClient implements ClientModInitializer {
    public static int season = -1;
    public static int day;
    private static boolean daylight;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(SeasonPayload.TYPE, (payload, context) -> {
            Minecraft client = context.client();
            client.execute(() -> {
                boolean changed = season != payload.season() || day != payload.day();
                season = payload.season();
                day = payload.day();
                daylight = payload.light() == 1;
                if (changed && client.level != null) {
                    // Redessine le monde avec les nouvelles couleurs (une fois par jour).
                    client.level.clearTintCaches();
                    client.levelExtractor.allChanged();
                }
            });
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> season = -1);

        // Lumière dorée en été, seulement à l'extérieur et le jour.
        HudElementRegistry.addFirst(Identifier.fromNamespaceAndPath("saisons", "soleil"), graphics -> {
            Minecraft client = Minecraft.getInstance();
            if (season == Saisons.SUMMER && daylight && client.level != null && client.player != null
                    && client.level.dimension() == Level.OVERWORLD
                    && client.level.canSeeSky(client.player.blockPosition().above())) {
                graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), 0x18FFE680);
            }
        });
    }
}
