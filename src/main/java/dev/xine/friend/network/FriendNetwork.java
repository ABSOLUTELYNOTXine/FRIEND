package dev.xine.friend.network;

import dev.xine.friend.FriendMod;
import dev.xine.friend.lifecycle.HumanTrainingManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

public final class FriendNetwork {
    private static final String PROTOCOL = "2";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(FriendMod.MOD_ID, "main"),
            () -> PROTOCOL,
            PROTOCOL::equals,
            PROTOCOL::equals
    );
    private static boolean registered;

    public static void register() {
        if (registered) return;
        registered = true;
        CHANNEL.messageBuilder(HumanActionPacket.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(HumanActionPacket::encode)
                .decoder(HumanActionPacket::decode)
                .consumerMainThread((packet, contextSupplier) -> {
                    var context = contextSupplier.get();
                    ServerPlayer sender = context.getSender();
                    if (sender != null) {
                        HumanTrainingManager.accept(sender, packet);
                    }
                    context.setPacketHandled(true);
                })
                .add();
    }

    public static void sendToServer(HumanActionPacket packet) {
        CHANNEL.sendToServer(packet);
    }

    private FriendNetwork() {
    }
}
