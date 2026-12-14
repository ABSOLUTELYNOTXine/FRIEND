package dev.xine.friend.lifecycle;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import dev.xine.friend.FriendMod;
import dev.xine.friend.brain.MinecraftPerception;
import dev.xine.friend.entity.FriendPlayer;
import dev.xine.friend.network.HumanActionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = FriendMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class HumanTrainingManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final long MIN_PACKET_INTERVAL_TICKS = 1L;
    private static final long MAX_SESSION_BYTES = 32L * 1024L * 1024L;

    private static final Map<UUID, Integer> LAST_SEQUENCE = new HashMap<>();
    private static final Map<UUID, Long> LAST_ACCEPTED_TICK = new HashMap<>();
    private static final Map<UUID, ArchiveWriter> ARCHIVES = new HashMap<>();

    public static void accept(ServerPlayer sender, HumanActionPacket sample) {
        MinecraftServer server = sender.getServer();
        if (server == null) return;

        AgentWorldData worldData = AgentWorldData.get(server);
        if (!worldData.isTrainingEnabled() || !worldData.isTrainingOwner(sender.getUUID())) return;

        int previousSequence = LAST_SEQUENCE.getOrDefault(sender.getUUID(), -1);
        if (sample.sequence() <= previousSequence) return;

        long serverTick = sender.serverLevel().getGameTime();
        long previousTick = LAST_ACCEPTED_TICK.getOrDefault(sender.getUUID(), Long.MIN_VALUE);
        if (previousTick != Long.MIN_VALUE && serverTick - previousTick < MIN_PACKET_INTERVAL_TICKS) return;

        FriendPlayer friend = server.getPlayerList().getPlayer(worldData.getAgentId()) instanceof FriendPlayer agent
                ? agent
                : null;
        if (friend == null) return;

        LAST_SEQUENCE.put(sender.getUUID(), sample.sequence());
        LAST_ACCEPTED_TICK.put(sender.getUUID(), serverTick);

        try {
            MinecraftPerception.CaptureResult perception = MinecraftPerception.captureDetailed(
                    sender,
                    sender.serverLevel()
            );
            friend.learnFromHuman(perception, sample, sender);
            worldData.recordTrainingSample();
            writeArchive(server, sender, sample, perception.diagnosticsJson(), serverTick, friend);
            long trained = friend.getFriendBrain().learnedDemonstrationCount();
            if (trained > 0L && trained % 100L == 0L) {
                LOGGER.info(
                        "[FRIEND_LEARNING] owner={} recorded={} trained={} gameplay={} inventory={} loss={} replay=online",
                        sender.getGameProfile().getName(),
                        worldData.getRecordedTrainingSamples(),
                        trained,
                        friend.getFriendBrain().learnedGameplaySampleCount(),
                        friend.getFriendBrain().learnedInventorySampleCount(),
                        friend.getFriendBrain().learnedTrainingLoss()
                );
            }
        } catch (RuntimeException exception) {
            LOGGER.error("[FRIEND_TRAINING_ERROR] owner={} sequence={} message={}",
                    sender.getGameProfile().getName(), sample.sequence(), exception.getMessage(), exception);
        }
    }

    private static void writeArchive(
            MinecraftServer server,
            ServerPlayer sender,
            HumanActionPacket sample,
            String perceptionJson,
            long serverTick,
            FriendPlayer friend
    ) {
        try {
            ArchiveWriter archive = ARCHIVES.get(sender.getUUID());
            if (archive == null || archive.bytesWritten >= MAX_SESSION_BYTES) {
                if (archive != null) archive.close();
                archive = openArchive(server, sender.getUUID());
                ARCHIVES.put(sender.getUUID(), archive);
            }

            TrainingArchiveRecord record = new TrainingArchiveRecord(
                    serverTick,
                    sender.getGameProfile().getName(),
                    perceptionJson,
                    sample,
                    friend.getFriendBrain().latestTrainingExampleJson(),
                    friend.getFriendBrain().learnedDemonstrationCount(),
                    friend.getFriendBrain().learnedTrainingLoss()
            );
            String json = GSON.toJson(record);
            archive.writer.write(json);
            archive.writer.newLine();
            archive.bytesWritten += json.getBytes(StandardCharsets.UTF_8).length + 1L;
            archive.pendingFlush++;
            if (archive.pendingFlush >= 20) {
                archive.writer.flush();
                archive.pendingFlush = 0;
            }
        } catch (IOException exception) {
            LOGGER.error("[FRIEND_TRAINING_ARCHIVE_ERROR] owner={} message={}",
                    sender.getGameProfile().getName(), exception.getMessage(), exception);
        }
    }

    private static ArchiveWriter openArchive(MinecraftServer server, UUID ownerId) throws IOException {
        Path directory = server.getWorldPath(LevelResource.ROOT)
                .resolve("friend-training")
                .resolve(ownerId.toString());
        Files.createDirectories(directory);

        Path file = directory.resolve("session-" + Instant.now().toEpochMilli() + ".jsonl");
        BufferedWriter writer = Files.newBufferedWriter(
                file,
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE
        );
        LOGGER.info("[FRIEND_TRAINING_ARCHIVE] opened={}", file.toAbsolutePath());
        return new ArchiveWriter(writer);
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        closeArchive(player.getUUID());
        LAST_SEQUENCE.remove(player.getUUID());
        LAST_ACCEPTED_TICK.remove(player.getUUID());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        for (UUID ownerId : ARCHIVES.keySet().toArray(UUID[]::new)) {
            closeArchive(ownerId);
        }
        LAST_SEQUENCE.clear();
        LAST_ACCEPTED_TICK.clear();
    }

    private static void closeArchive(UUID ownerId) {
        ArchiveWriter archive = ARCHIVES.remove(ownerId);
        if (archive != null) {
            try {
                archive.close();
            } catch (IOException exception) {
                LOGGER.warn("[FRIEND_TRAINING_ARCHIVE_ERROR] owner={} message={}",
                        ownerId, exception.getMessage());
            }
        }
    }

    private record TrainingArchiveRecord(
            long serverTick,
            String playerName,
            String perception,
            HumanActionPacket action,
            String trainingExample,
            long trainedSamples,
            float trainingLoss
    ) {
    }

    private static final class ArchiveWriter {
        private final BufferedWriter writer;
        private long bytesWritten;
        private int pendingFlush;

        private ArchiveWriter(BufferedWriter writer) {
            this.writer = writer;
        }

        private void close() throws IOException {
            this.writer.flush();
            this.writer.close();
        }
    }

    private HumanTrainingManager() {
    }
}
