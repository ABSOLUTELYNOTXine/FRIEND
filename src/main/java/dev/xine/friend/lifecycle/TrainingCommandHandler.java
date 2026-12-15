package dev.xine.friend.lifecycle;

import com.mojang.brigadier.CommandDispatcher;
import dev.xine.friend.FriendMod;
import dev.xine.friend.entity.FriendPlayer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = FriendMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class TrainingCommandHandler {
    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("friend")
                .then(Commands.literal("training")
                        .then(Commands.literal("on").executes(context -> setEnabled(context.getSource(), true)))
                        .then(Commands.literal("off").executes(context -> setEnabled(context.getSource(), false)))
                        .then(Commands.literal("status").executes(context -> reportStatus(context.getSource())))
                        .then(Commands.literal("owner")
                                .requires(source -> source.hasPermission(2))
                                .executes(context -> assignOwner(context.getSource())))));
    }

    private static int setEnabled(CommandSourceStack source, boolean enabled) {
        AgentWorldData data = AgentWorldData.get(source.getServer());
        data.setTrainingEnabled(enabled);
        source.sendSuccess(
                () -> Component.literal("FRIEND gameplay training: " + (enabled ? "ON" : "OFF")),
                false
        );
        return 1;
    }

    private static int assignOwner(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player) || player instanceof FriendPlayer) {
            source.sendFailure(Component.literal("Run this command as the human player who should demonstrate."));
            return 0;
        }
        AgentWorldData data = AgentWorldData.get(source.getServer());
        data.assignTrainingOwner(player.getUUID());
        source.sendSuccess(
                () -> Component.literal("FRIEND demonstration owner: " + player.getGameProfile().getName()),
                false
        );
        return 1;
    }

    private static int reportStatus(CommandSourceStack source) {
        AgentWorldData data = AgentWorldData.get(source.getServer());
        ServerPlayer player = source.getServer().getPlayerList().getPlayer(data.getAgentId());
        ServerPlayer owner = data.getTrainingOwnerId() == null
                ? null
                : source.getServer().getPlayerList().getPlayer(data.getTrainingOwnerId());
        String ownerName = owner == null
                ? (data.getTrainingOwnerId() == null ? "none" : data.getTrainingOwnerId().toString())
                : owner.getGameProfile().getName();
        String modelStatus = player instanceof FriendPlayer friend
                ? " trained=" + friend.getFriendBrain().learnedDemonstrationCount()
                + " gameplay=" + friend.getFriendBrain().learnedGameplaySampleCount()
                + " inventory=" + friend.getFriendBrain().learnedInventorySampleCount()
                + " hotbar=" + friend.getFriendBrain().learnedHotbarSampleCount()
                + " switches=" + friend.getFriendBrain().learnedHotbarSwitchSampleCount()
                + " legacyLoss=" + friend.getFriendBrain().learnedTrainingLoss()
                + " temporalActions=" + friend.getFriendBrain().learnedTemporalActionSamples()
                + " temporalGameplay=" + friend.getFriendBrain().learnedTemporalGameplaySamples()
                + " temporalTransitions=" + friend.getFriendBrain().learnedTemporalTransitionSamples()
                + " temporalActionLoss=" + friend.getFriendBrain().learnedTemporalActionLoss()
                + " temporalPredictionLoss=" + friend.getFriendBrain().learnedTemporalPredictionLoss()
                + " policy=" + (friend.getFriendBrain().externalPolicyLoaded() ? "offline" : "online")
                + " worldSkills={" + friend.getFriendBrain().worldSkillSummary() + "}"
                : " model=not_loaded";
        source.sendSuccess(
                () -> Component.literal(
                        "FRIEND training=" + (data.isTrainingEnabled() ? "ON" : "OFF")
                                + " owner=" + ownerName
                                + " recorded=" + data.getRecordedTrainingSamples()
                                + modelStatus
                ),
                false
        );
        return 1;
    }

    private TrainingCommandHandler() {
    }
}
