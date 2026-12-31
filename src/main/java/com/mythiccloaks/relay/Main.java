package com.mythiccloaks.relay;

import java.io.IOException;
import java.nio.file.Path;

public final class Main {
	private Main() {
	}

	public static void main(String[] args) {
		try {
			RelayServer server = new RelayServer(RelayConfig.load(Path.of(args.length > 0 ? args[0] : "relay.properties")));
			Runtime.getRuntime().addShutdownHook(new Thread(() -> {
				try {
					server.stop(1000);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			}));
			server.run();
		} catch (IOException e) {
			System.err.println(e.getMessage());
			System.exit(1);
		}
	}
}
