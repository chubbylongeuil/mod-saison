package ca.saisons.client;

import ca.saisons.Saisons;
import net.minecraft.core.BlockPos;

public class SeasonColors {
    private static final int[] AUTUMN = {0xD9701E, 0xB5341F, 0xE0B02A, 0xC85A17, 0x7A8F2A};

    public static int apply(int color, BlockPos pos, boolean foliage) {
        int season = SaisonsClient.season;
        int day = SaisonsClient.day;
        return switch (season) {
            // Sécheresse (jours 8 à 12 de l'été) : l'herbe jaunit.
            case Saisons.SUMMER -> !foliage && day >= 7 && day <= 11 ? mix(color, 0xC9B13A, 0.85f) : mix(color, foliage ? 0x1E9E12 : 0x35C41C, Math.min(1f, (day + 1) / 10f));
            case Saisons.WINTER -> mix(color, 0x8A9484, Math.min(0.7f, (day + 1) / 8f));
            case Saisons.SPRING -> mix(color, 0x8C8A55, Math.max(0f, 0.6f - day / 20f));
            case Saisons.AUTUMN -> {
                // Par petits groupes de blocs, pour mélanger orange, rouge et jaune.
                int i = Math.floorMod((pos.getX() >> 2) * 31 + (pos.getZ() >> 2) * 17 + (pos.getY() >> 3), AUTUMN.length);
                // Les couleurs commencent en hauteur (y 130 et plus) puis descendent vers la vallée.
                float delay = Math.max(0f, Math.min(6f, (130 - pos.getY()) / 11f));
                float strength = Math.max(0f, Math.min(1f, (day + 1 - delay) / 4f));
                yield mix(color, AUTUMN[i], (foliage ? 0.95f : 0.45f) * strength);
            }
            default -> color;
        };
    }

    private static int mix(int a, int b, float t) {
        int result = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            int ca = (a >> shift) & 255;
            int cb = (b >> shift) & 255;
            result |= Math.round(ca + (cb - ca) * t) << shift;
        }
        return result | (a & 0xFF000000);
    }
}
