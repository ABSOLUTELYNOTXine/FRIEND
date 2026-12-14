package dev.xine.friend;

import dev.xine.friend.network.FriendNetwork;
import net.minecraftforge.fml.common.Mod;

@Mod(FriendMod.MOD_ID)
public final class FriendMod {
    public static final String MOD_ID = "friend";

    public FriendMod() {
        FriendNetwork.register();
    }
}
