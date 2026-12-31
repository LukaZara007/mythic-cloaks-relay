package com.mythiccloaks.relay;

import java.io.IOException;
import java.io.Reader;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

/**
 * Settings from relay.properties. An environment variable of the same name in capitals, such as PUBLIC_HOST for
 * public-host, wins over the file.
 *
 * @param publicHost      host name players type, without wss://. Sign-ins are tied to it, so it has to match
 * @param bind            address to listen on
 * @param port            port to listen on
 * @param trustProxy      true when a reverse proxy sets X-Forwarded-For. Leave it off otherwise, or limits can be dodged
 * @param maxConnections  most players at once
 * @param maxPerAddress   most connections from one internet address
 * @param sessionServer   Mojang's session service. Only tests change it
 */
public record RelayConfig(String publicHost, String bind, int port, boolean trustProxy, int maxConnections, int maxPerAddress, URI sessionServer) {
	public static RelayConfig load(Path file) throws IOException {
		Properties properties = new Properties();
		if (Files.exists(file)) {
			try (Reader reader = Files.newBufferedReader(file)) {
				properties.load(reader);
			}
		}
		// Render tells a service its own address, so nothing has to be set there.
		String given = System.getenv("RENDER_EXTERNAL_HOSTNAME");
		String host = read(properties, "public-host", given == null ? "" : given).toLowerCase(Locale.ROOT);
		if (host.isEmpty() || host.contains("/") || host.contains(":")) {
			throw new IOException("Set public-host in " + file.toAbsolutePath() + " to the relay's host name, for example cloaks.example.com");
		}
		return new RelayConfig(host, read(properties, "bind", "127.0.0.1"), number(properties, "port", 8765, 1, 65535),
			Boolean.parseBoolean(read(properties, "trust-proxy", "false")), number(properties, "max-connections", 500, 1, 20000),
			number(properties, "max-per-address", 8, 1, 1000), URI.create(read(properties, "session-server", "https://sessionserver.mojang.com")));
	}

	private static String read(Properties properties, String key, String fallback) {
		String environment = System.getenv(key.toUpperCase(Locale.ROOT).replace('-', '_'));
		return (environment != null ? environment : properties.getProperty(key, fallback)).strip();
	}

	private static int number(Properties properties, String key, int fallback, int min, int max) throws IOException {
		String text = read(properties, key, Integer.toString(fallback));
		try {
			int value = Integer.parseInt(text);
			if (value >= min && value <= max) {
				return value;
			}
		} catch (NumberFormatException e) {
			// Reported below.
		}
		throw new IOException(key + " must be a number from " + min + " to " + max + ", but it is " + text);
	}
}
