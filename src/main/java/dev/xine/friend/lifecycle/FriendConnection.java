package dev.xine.friend.lifecycle;

import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ServerboundKeepAlivePacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;

import javax.annotation.Nullable;

public final class FriendConnection extends Connection {
    public FriendConnection() {
        super(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(this);
        this.setProtocol(ConnectionProtocol.PLAY);
    }

    @Override
    public void send(Packet<?> packet, @Nullable PacketSendListener listener) {
        if (packet instanceof ClientboundKeepAlivePacket keepAlive
                && this.getPacketListener() instanceof ServerGamePacketListenerImpl gameListener) {
            gameListener.handleKeepAlive(new ServerboundKeepAlivePacket(keepAlive.getId()));
        }
        if (listener != null) {
            listener.onSuccess();
        }
    }

    @Override
    public SocketAddress getRemoteAddress() {
        return new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
    }
}
