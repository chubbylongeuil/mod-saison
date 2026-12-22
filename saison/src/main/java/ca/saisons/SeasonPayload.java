package ca.saisons;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record SeasonPayload(int season, int day, int light) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<SeasonPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("saisons", "season"));
    public static final StreamCodec<FriendlyByteBuf, SeasonPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SeasonPayload::season,
            ByteBufCodecs.VAR_INT, SeasonPayload::day,
            ByteBufCodecs.VAR_INT, SeasonPayload::light,
            SeasonPayload::new);

    @Override
    public CustomPacketPayload.Type<SeasonPayload> type() {
        return TYPE;
    }
}
