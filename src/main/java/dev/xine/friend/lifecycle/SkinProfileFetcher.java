package dev.xine.friend.lifecycle;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;

public final class SkinProfileFetcher {
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static final List<String> DEFAULT_SKIN_SOURCE_ACCOUNTS = List.of(
            "Musiclove21", "dwim", "Nickdimegs44", "TheIvester", "mareep4000", "netherkiller101",
            "Notch", "Jeb_", "Dinnerbone", "Grumm", "Technoblade", "Dream", "Ranboo",
            "TommyInnit", "Tubbo", "Philza", "Grian", "MumboJumbo", "CaptainSparklez",
            "DanTDM", "Stampylonghead", "LDShadowLady", "EthosLab", "xisumavoid",
            "GoodTimesWithScar", "ImpulseSV", "SmallishBeans", "GeminiTay", "FalseSymmetry",
            "Smajor", "PearlescentMoon", "fWhip", "Keralis", "VintageBeef", "BdoubleO100"
    );

    public static CompletableFuture<SkinProfile> fetchRandom(long seed) {
        return fetchRandom(seed, "");
    }

    public static CompletableFuture<SkinProfile> fetchRandom(long seed, String excludedSource) {
        return CompletableFuture.supplyAsync(() -> {
            List<String> candidates = loadConfiguredAccounts();
            candidates.removeIf(username -> username.equalsIgnoreCase(excludedSource == null ? "" : excludedSource));
            Collections.shuffle(candidates, new Random(seed));

            for (String username : candidates) {
                try {
                    SkinProfile profile = fetch(username);
                    if (profile != null) {
                        return profile;
                    }
                } catch (Exception ignored) {
                }
            }
            return null;
        });
    }

    private static List<String> loadConfiguredAccounts() {
        Path poolFile = FMLPaths.CONFIGDIR.get().resolve("friend").resolve("skin-pool.txt");
        try {
            Files.createDirectories(poolFile.getParent());
            if (Files.notExists(poolFile)) {
                Files.write(poolFile, DEFAULT_SKIN_SOURCE_ACCOUNTS);
            }
            List<String> accounts = new ArrayList<>();
            for (String line : Files.readAllLines(poolFile)) {
                String username = line.trim();
                if (username.matches("[A-Za-z0-9_]{3,16}") && !accounts.contains(username)) {
                    accounts.add(username);
                }
            }
            return accounts.isEmpty() ? new ArrayList<>(DEFAULT_SKIN_SOURCE_ACCOUNTS) : accounts;
        } catch (IOException exception) {
            return new ArrayList<>(DEFAULT_SKIN_SOURCE_ACCOUNTS);
        }
    }

    private static SkinProfile fetch(String username) throws IOException, InterruptedException {
        JsonObject account = getJson("https://api.mojang.com/users/profiles/minecraft/" + username);
        if (account == null || !account.has("id")) {
            return null;
        }

        String uuid = account.get("id").getAsString();
        JsonObject session = getJson("https://sessionserver.mojang.com/session/minecraft/profile/" + uuid + "?unsigned=false");
        if (session == null || !session.has("properties")) {
            return null;
        }

        JsonArray properties = session.getAsJsonArray("properties");
        for (JsonElement element : properties) {
            JsonObject property = element.getAsJsonObject();
            if (!property.has("name") || !"textures".equals(property.get("name").getAsString())) {
                continue;
            }
            if (!property.has("value") || !property.has("signature")) {
                return null;
            }
            return new SkinProfile(
                    username,
                    property.get("value").getAsString(),
                    property.get("signature").getAsString()
            );
        }
        return null;
    }

    private static JsonObject getJson(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(6))
                .header("Accept", "application/json")
                .header("User-Agent", "FRIEND-Mod/1.0")
                .GET()
                .build();

        HttpResponse<String> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 404 || response.statusCode() == 204) {
            return null;
        }
        if (response.statusCode() != 200) {
            throw new IOException("Mojang profile endpoint returned HTTP " + response.statusCode());
        }
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    public record SkinProfile(String sourceName, String value, String signature) {
    }

    private SkinProfileFetcher() {
    }
}
