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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    private static final Map<UUID, PendingExperience> PENDING_EXPERIENCES = new HashMap<>();
    private static final Map<UUID, ArrayDeque<ExperienceEvent>> EXPERIENCE_EVENTS = new HashMap<>();

    public static void recordEvent(
            ServerPlayer player,
            String action,
            String target,
            String item,
            int x,
            int y,
            int z,
            String detail
    ) {
        if (player == null || player.getServer() == null || player.isCreative() || player.isSpectator()) return;
        AgentWorldData worldData = AgentWorldData.get(player.getServer());
        if (!worldData.isTrainingEnabled() || !worldData.isTrainingOwner(player.getUUID())) return;

        ArrayDeque<ExperienceEvent> events = EXPERIENCE_EVENTS.computeIfAbsent(
                player.getUUID(),
                ignored -> new ArrayDeque<>()
        );
        if (events.size() >= 512) events.removeFirst();
        events.addLast(new ExperienceEvent(
                player.serverLevel().getGameTime(),
                normalize(action),
                normalize(target),
                normalize(item),
                x,
                y,
                z,
                normalize(detail)
        ));
    }

    private static String normalize(String value) {
        if (value == null) return "";
        String normalized = value.trim();
        return normalized.length() <= 512 ? normalized : normalized.substring(0, 512);
    }

    private static List<ExperienceEvent> drainEvents(UUID ownerId, long minimumTick, long maximumTick) {
        ArrayDeque<ExperienceEvent> events = EXPERIENCE_EVENTS.get(ownerId);
        if (events == null || events.isEmpty()) return List.of();
        List<ExperienceEvent> result = new ArrayList<>();
        var iterator = events.iterator();
        while (iterator.hasNext()) {
            ExperienceEvent event = iterator.next();
            if (event.tick() <= maximumTick) {
                if (event.tick() >= minimumTick) result.add(event);
                iterator.remove();
            }
        }
        if (events.isEmpty()) EXPERIENCE_EVENTS.remove(ownerId);
        return List.copyOf(result);
    }

    public static void accept(ServerPlayer sender, HumanActionPacket sample) {
        if (sender == null || sender.isCreative() || sender.isSpectator()) return;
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
                    sender.serverLevel(),
                    sample.yaw(),
                    sample.pitch()
            );
            long eventStartTick = previousTick == Long.MIN_VALUE ? serverTick - 1L : previousTick;
            List<ExperienceEvent> events = drainEvents(sender.getUUID(), eventStartTick, serverTick);
            String biomeId = sender.serverLevel().getBiome(sender.blockPosition()).unwrapKey()
                    .map(key -> key.location().toString())
                    .orElse("unknown");
            List<String> eventTokens = new ArrayList<>(events.size() + 1);
            eventTokens.add("BIOME|" + biomeId + "|");
            for (ExperienceEvent event : events) {
                eventTokens.add(event.action() + "|" + event.target() + "|" + event.item()
                        + "|" + event.x() + "|" + event.y() + "|" + event.z() + "|" + event.detail());
            }
            friend.learnFromHuman(perception, sample, sender, eventTokens);
            worldData.recordTrainingSample();

            String trainingExample = sample.screenMode() == HumanActionPacket.GAME
                    || sample.screenMode() == HumanActionPacket.INVENTORY
                    || sample.screenMode() == HumanActionPacket.CONTAINER
                    ? friend.getFriendBrain().latestTrainingExampleJson()
                    : "{}";
            PendingExperience current = new PendingExperience(
                    serverTick,
                    sample.clientTick(),
                    sender.getGameProfile().getName(),
                    sender.serverLevel().dimension().location().toString(),
                    perception.diagnosticsJson(),
                    sample,
                    events,
                    trainingExample,
                    friend.getFriendBrain().learnedDemonstrationCount(),
                    friend.getFriendBrain().learnedTrainingLoss()
            );
            recordTransition(server, sender.getUUID(), current);

            long trained = friend.getFriendBrain().learnedDemonstrationCount();
            if (trained > 0L && trained % 100L == 0L) {
                LOGGER.info(
                        "[FRIEND_LEARNING] owner={} recorded={} trained={} gameplay={} inventory={} legacyLoss={} temporalActions={} temporalGameplay={} temporalTransitions={} temporalActionLoss={} temporalPredictionLoss={} replay=online",
                        sender.getGameProfile().getName(),
                        worldData.getRecordedTrainingSamples(),
                        trained,
                        friend.getFriendBrain().learnedGameplaySampleCount(),
                        friend.getFriendBrain().learnedInventorySampleCount(),
                        friend.getFriendBrain().learnedTrainingLoss(),
                        friend.getFriendBrain().learnedTemporalActionSamples(),
                        friend.getFriendBrain().learnedTemporalGameplaySamples(),
                        friend.getFriendBrain().learnedTemporalTransitionSamples(),
                        friend.getFriendBrain().learnedTemporalActionLoss(),
                        friend.getFriendBrain().learnedTemporalPredictionLoss()
                );
            }
        } catch (RuntimeException exception) {
            LOGGER.error("[FRIEND_TRAINING_ERROR] owner={} sequence={} message={}",
                    sender.getGameProfile().getName(), sample.sequence(), exception.getMessage(), exception);
        }
    }

    private static void recordTransition(
            MinecraftServer server,
            UUID ownerId,
            PendingExperience current
    ) {
        PendingExperience previous = PENDING_EXPERIENCES.put(ownerId, current);
        if (previous == null) return;

        long serverTickDelta = current.serverTick() - previous.serverTick();
        long clientTickDelta = current.clientTick() - previous.clientTick();
        boolean continuous = serverTickDelta >= 1L
                && serverTickDelta <= 2L
                && clientTickDelta >= 1L
                && clientTickDelta <= 2L
                && previous.dimension().equals(current.dimension());

        TrainingArchiveRecord record = new TrainingArchiveRecord(
                3,
                previous.serverTick(),
                previous.playerName(),
                previous.perception(),
                previous.action(),
                current.perception(),
                current.action(),
                serverTickDelta,
                clientTickDelta,
                continuous,
                current.events(),
                previous.trainingExample(),
                previous.trainedSamples(),
                previous.trainingLoss()
        );

        try {
            writeArchiveRecord(server, ownerId, record);
        } catch (IOException exception) {
            LOGGER.error("[FRIEND_TRAINING_ARCHIVE_ERROR] owner={} message={}",
                    ownerId, exception.getMessage(), exception);
        }
    }

    private static void finishPendingExperience(MinecraftServer server, UUID ownerId) {
        PendingExperience pending = PENDING_EXPERIENCES.remove(ownerId);
        if (pending == null || server == null) return;

        List<ExperienceEvent> finalEvents = new ArrayList<>(pending.events());
        finalEvents.addAll(drainEvents(ownerId, pending.serverTick(), Long.MAX_VALUE));
        TrainingArchiveRecord record = new TrainingArchiveRecord(
                3,
                pending.serverTick(),
                pending.playerName(),
                pending.perception(),
                pending.action(),
                null,
                null,
                0L,
                0L,
                false,
                List.copyOf(finalEvents),
                pending.trainingExample(),
                pending.trainedSamples(),
                pending.trainingLoss()
        );

        try {
            writeArchiveRecord(server, ownerId, record);
        } catch (IOException exception) {
            LOGGER.error("[FRIEND_TRAINING_ARCHIVE_ERROR] owner={} message={}",
                    ownerId, exception.getMessage(), exception);
        }
    }

    private static void writeArchiveRecord(
            MinecraftServer server,
            UUID ownerId,
            TrainingArchiveRecord record
    ) throws IOException {
        ArchiveWriter archive = ARCHIVES.get(ownerId);
        if (archive == null || archive.bytesWritten >= MAX_SESSION_BYTES) {
            if (archive != null) archive.close();
            archive = openArchive(server, ownerId);
            ARCHIVES.put(ownerId, archive);
        }

        String json = GSON.toJson(record);
        archive.writer.write(json);
        archive.writer.newLine();
        archive.bytesWritten += json.getBytes(StandardCharsets.UTF_8).length + 1L;
        archive.pendingFlush++;
        if (archive.pendingFlush >= 20) {
            archive.writer.flush();
            archive.pendingFlush = 0;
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
        MinecraftServer server = player.getServer();
        finishPendingExperience(server, player.getUUID());
        closeArchive(player.getUUID());
        LAST_SEQUENCE.remove(player.getUUID());
        LAST_ACCEPTED_TICK.remove(player.getUUID());
        EXPERIENCE_EVENTS.remove(player.getUUID());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        Set<UUID> ownerIds = new HashSet<>(ARCHIVES.keySet());
        ownerIds.addAll(PENDING_EXPERIENCES.keySet());
        ownerIds.addAll(EXPERIENCE_EVENTS.keySet());
        for (UUID ownerId : ownerIds) {
            finishPendingExperience(event.getServer(), ownerId);
            closeArchive(ownerId);
        }
        LAST_SEQUENCE.clear();
        LAST_ACCEPTED_TICK.clear();
        EXPERIENCE_EVENTS.clear();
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

    private record PendingExperience(
            long serverTick,
            long clientTick,
            String playerName,
            String dimension,
            String perception,
            HumanActionPacket action,
            List<ExperienceEvent> events,
            String trainingExample,
            long trainedSamples,
            float trainingLoss
    ) {
    }

    private record ExperienceEvent(
            long tick,
            String action,
            String target,
            String item,
            int x,
            int y,
            int z,
            String detail
    ) {
    }

    private record TrainingArchiveRecord(
            int formatVersion,
            long serverTick,
            String playerName,
            String perception,
            HumanActionPacket action,
            String nextPerception,
            HumanActionPacket nextAction,
            long serverTickDelta,
            long clientTickDelta,
            boolean transitionValid,
            List<ExperienceEvent> events,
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
