package dev.xine.friend.lifecycle;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Optional;

public final class SafeSpawnFinder {
    private static final int[] RADII = {30, 29, 31, 28, 32};

    public static Optional<BlockPos> find(ServerLevel level, ServerPlayer player) {
        double phase = (player.getUUID().hashCode() & 0x7fffffff)
                / (double) Integer.MAX_VALUE * Math.PI * 2.0D;
        double goldenAngle = Math.PI * (3.0D - Math.sqrt(5.0D));

        for (int index = 0; index < 64; index++) {
            double angle = phase + index * goldenAngle;
            int radius = RADII[index % RADII.length];
            int x = (int) Math.floor(player.getX() + Math.cos(angle) * radius);
            int z = (int) Math.floor(player.getZ() + Math.sin(angle) * radius);
            BlockPos column = new BlockPos(x, player.blockPosition().getY(), z);

            if (!level.hasChunkAt(column)) {
                continue;
            }

            BlockPos feet = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column);
            BlockPos head = feet.above();
            BlockPos floor = feet.below();

            if (!level.hasChunkAt(head) || !level.hasChunkAt(floor)) {
                continue;
            }

            if (!level.getWorldBorder().isWithinBounds(feet)) {
                continue;
            }

            BlockState floorState = level.getBlockState(floor);
            if (!floorState.isFaceSturdy(level, floor, Direction.UP)) {
                continue;
            }

            if (!isClear(level, feet) || !isClear(level, head)) {
                continue;
            }

            double distanceSquared = player.distanceToSqr(
                    feet.getX() + 0.5D,
                    feet.getY(),
                    feet.getZ() + 0.5D
            );

            if (distanceSquared < 24.0D * 24.0D || distanceSquared > 36.0D * 36.0D) {
                continue;
            }

            return Optional.of(feet);
        }

        return Optional.empty();
    }

    private static boolean isClear(ServerLevel level, BlockPos position) {
        BlockState state = level.getBlockState(position);
        return state.getCollisionShape(level, position).isEmpty()
                && level.getFluidState(position).isEmpty();
    }

    private SafeSpawnFinder() {
    }
}
