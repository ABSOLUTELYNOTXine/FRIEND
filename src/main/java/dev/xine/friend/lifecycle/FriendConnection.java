package dev.xine.friend.lifecycle;

import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;

import javax.annotation.Nullable;

public final class FriendConnection extends Connection {
    public FriendConnection() {
        super(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(this);
        this.setProtocol(ConnectionProtocol.PLAY);
    }

    @Override
    public void send(Packet<?> packet, @Nullable PacketSendListener listener) {
        if (listener != null) {
            listener.onSuccess();
        }
    }
}
