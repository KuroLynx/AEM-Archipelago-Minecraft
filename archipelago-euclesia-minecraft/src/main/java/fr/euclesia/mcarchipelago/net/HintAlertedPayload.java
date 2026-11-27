package fr.euclesia.mcarchipelago.net;

import fr.euclesia.mcarchipelago.AEM;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * "I have shown these hinted-location alerts": sent by the client once it alerts, so the server
 * records them in {@code HintAlertStore} for the sending player and they do not alert again.
 */
public record HintAlertedPayload(List<Long> locationIds) implements CustomPacketPayload {
    public static final Identifier ID = Identifier.fromNamespaceAndPath(AEM.MOD_ID, "hint_alerted");
    public static final CustomPacketPayload.Type<HintAlertedPayload> TYPE =
            new CustomPacketPayload.Type<>(ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, HintAlertedPayload> CODEC =
            StreamCodec.of(HintAlertedPayload::write, HintAlertedPayload::read);

    private static void write(RegistryFriendlyByteBuf buf, HintAlertedPayload payload) {
        buf.writeVarInt(payload.locationIds().size());
        payload.locationIds().forEach(buf::writeLong);
    }

    private static HintAlertedPayload read(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        // Bounded by the serverbound payload size limit, so a hostile count only throws on underflow.
        List<Long> ids = new ArrayList<>(Math.min(count, buf.readableBytes() / Long.BYTES));
        for (int i = 0; i < count; i++) {
            ids.add(buf.readLong());
        }
        return new HintAlertedPayload(ids);
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
