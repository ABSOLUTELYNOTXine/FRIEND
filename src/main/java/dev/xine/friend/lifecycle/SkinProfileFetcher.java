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

    private static final List<String> SKIN_SOURCE_ACCOUNTS = List.of(
            "Musiclove21",
            "dwim",
            "Nickdimegs44",
            "TheIvester",
            "mareep4000",
            "netherkiller101"
    );

    public static CompletableFuture<SkinProfile> fetchRandom(long seed) {
        return CompletableFuture.supplyAsync(() -> {
            List<String> candidates = new ArrayList<>(SKIN_SOURCE_ACCOUNTS);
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
