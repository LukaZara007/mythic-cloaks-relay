package com.mythiccloaks.relay;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Asks Mojang who just joined with a one-time id. This is the same check a normal Minecraft server makes. */
final class MojangIdentity {
	private static final Pattern ID = Pattern.compile("\"id\"\\s*:\\s*\"([0-9a-fA-F]{32})\"");

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
	private final URI sessionServer;

	MojangIdentity(URI sessionServer) {
		this.sessionServer = sessionServer;
	}

	/** @param name already checked to contain only letters, digits and underscores */
	CompletableFuture<Optional<UUID>> verify(String name, String joinId) {
		URI uri = sessionServer.resolve("/session/minecraft/hasJoined?username=" + name + "&serverId=" + joinId);
		HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8)).header("User-Agent", "mythic-cloaks-relay").GET().build();
		return http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
			Matcher matcher = ID.matcher(response.body());
			if (response.statusCode() != 200 || !matcher.find()) {
				return Optional.empty();
			}
			String id = matcher.group(1);
			return Optional.of(new UUID(Long.parseUnsignedLong(id, 0, 16, 16), Long.parseUnsignedLong(id, 16, 32, 16)));
		});
	}
}
