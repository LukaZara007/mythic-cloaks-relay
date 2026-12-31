package com.mythiccloaks.relay;

import com.mythiccloaks.protocol.CosmeticState;
import com.mythiccloaks.protocol.RateLimiter;
import com.mythiccloaks.protocol.RelayProtocol;
import com.mythiccloaks.protocol.RelayProtocol.BadMessage;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.java_websocket.WebSocket;
import org.java_websocket.drafts.Draft_6455;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.protocols.Protocol;
import org.java_websocket.server.WebSocketServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Passes cosmetics between players who can see each other on servers without the mod.
 *
 * <p>Two players hear about each other only while <em>both</em> report seeing the other. That limits updates to people in
 * the same place, stops strangers from looking someone up, and means the relay never needs to know which Minecraft
 * server anyone is on. Everything is held in memory and dropped at disconnect. Names, ids and addresses are not logged.
 */
public final class RelayServer extends WebSocketServer {
	private static final Logger LOGGER = LoggerFactory.getLogger("Relay");
	private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
	private static final int POLICY = 1008, BUSY = 1013;
	private static final long SIGN_IN_NANOS = TimeUnit.SECONDS.toNanos(45);

	/** One connection. Guarded by the server's lock. */
	private static final class Session {
		final WebSocket socket;
		final String address;
		final long opened = System.nanoTime();
		final RateLimiter messages = new RateLimiter(12, 30), states = new RateLimiter(5, 12), tracks = new RateLimiter(1.5, 6);
		byte[] clientNonce, relayNonce;
		String name;
		boolean checking;
		UUID id;
		/** The id a Minecraft server that does not check accounts gives to a player with this name. */
		UUID nameId;
		CosmeticState state;
		long received;
		Set<UUID> tracked = Set.of();

		Session(WebSocket socket, String address) {
			this.socket = socket;
			this.address = address;
		}

		/** The id this player sees the other one under, or null when they do not see them. */
		UUID sees(Session other) {
			return tracked.contains(other.id) ? other.id : tracked.contains(other.nameId) ? other.nameId : null;
		}

		void send(ByteBuffer message) {
			if (socket.isOpen()) {
				socket.send(message);
			}
		}
	}

	private final RelayConfig config;
	private final MojangIdentity identity;
	private final SecureRandom random = new SecureRandom();
	private final Object lock = new Object();
	private final Map<WebSocket, Session> sessions = new HashMap<>();
	/** Signed-in players, under their account id and under their name id. */
	private final Map<UUID, Session> players = new HashMap<>();
	private final Map<String, Integer> perAddress = new HashMap<>();
	private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("relay-timer").factory());

	public RelayServer(RelayConfig config) {
		super(new InetSocketAddress(config.bind(), config.port()), List.of(new Draft_6455(List.of(), List.of(new Protocol("")), RelayProtocol.MAX_MESSAGE)));
		this.config = config;
		this.identity = new MojangIdentity(config.sessionServer());
		setReuseAddr(true);
		// Pings idle connections and drops the ones that stopped answering.
		setConnectionLostTimeout(15);
	}

	@Override
	public void onStart() {
		LOGGER.info("Listening on {}:{} for wss://{}", config.bind(), getPort(), config.publicHost());
		timer.scheduleAtFixedRate(this::dropUnfinished, 5, 5, TimeUnit.SECONDS);
	}

	@Override
	public void stop(int timeout) throws InterruptedException {
		timer.shutdownNow();
		super.stop(timeout);
	}

	/**
	 * Some hosts put a proxy in front that keeps the closing signal to itself. So the player is also told in a normal
	 * message, and the line is cut shortly after.
	 */
	private void end(WebSocket socket, int code, String why) {
		if (!socket.isOpen()) {
			return;
		}
		socket.send(RelayProtocol.refused(code == POLICY));
		socket.close(code, why);
		if (!timer.isShutdown()) {
			timer.schedule(() -> socket.closeConnection(code, why), 3, TimeUnit.SECONDS);
		}
	}

	private void dropUnfinished() {
		synchronized (lock) {
			long now = System.nanoTime();
			for (Session session : List.copyOf(sessions.values())) {
				if (session.id == null && now - session.opened > SIGN_IN_NANOS) {
					end(session.socket, POLICY, "sign-in timed out");
				}
			}
		}
	}

	@Override
	public void onOpen(WebSocket socket, ClientHandshake handshake) {
		String address = address(socket, handshake);
		synchronized (lock) {
			int open = perAddress.getOrDefault(address, 0);
			if (sessions.size() >= config.maxConnections() || open >= config.maxPerAddress()) {
				end(socket, BUSY, "full");
				return;
			}
			perAddress.put(address, open + 1);
			sessions.put(socket, new Session(socket, address));
		}
	}

	private String address(WebSocket socket, ClientHandshake handshake) {
		if (config.trustProxy()) {
			String forwarded = handshake.getFieldValue("X-Forwarded-For");
			if (!forwarded.isEmpty()) {
				// The last entry is the one our own proxy added.
				return forwarded.substring(forwarded.lastIndexOf(',') + 1).strip();
			}
		}
		InetSocketAddress remote = socket.getRemoteSocketAddress();
		return remote == null ? "unknown" : remote.getAddress().getHostAddress();
	}

	@Override
	public void onMessage(WebSocket socket, String message) {
		end(socket, POLICY, "text is not used");
	}

	@Override
	public void onMessage(WebSocket socket, ByteBuffer in) {
		synchronized (lock) {
			Session session = sessions.get(socket);
			if (session == null) {
				return;
			}
			if (!session.messages.allow()) {
				end(socket, POLICY, "too many messages");
				return;
			}
			try {
				RelayProtocol.need(in, 1);
				byte type = in.get();
				if (session.id == null) {
					signIn(session, type, in);
				} else if (type == RelayProtocol.STATE) {
					CosmeticState state = RelayProtocol.readState(in);
					if (session.states.allow()) {
						session.state = state;
						session.received = System.nanoTime();
						for (UUID other : session.tracked) {
							Session watcher = players.get(other);
							UUID as = watcher == null ? null : watcher.sees(session);
							if (as != null) {
								watcher.send(RelayProtocol.show(as, state));
							}
						}
					}
				} else if (type == RelayProtocol.TRACK) {
					List<UUID> seen = RelayProtocol.readPlayers(in);
					if (session.tracks.allow()) {
						track(session, new HashSet<>(seen));
					}
				} else {
					throw new BadMessage("unknown message");
				}
			} catch (BadMessage e) {
				end(socket, POLICY, "bad message");
			}
		}
	}

	private void signIn(Session session, byte type, ByteBuffer in) throws BadMessage {
		if (type == RelayProtocol.HELLO && session.name == null) {
			RelayProtocol.need(in, 1);
			if (in.get() != RelayProtocol.VERSION) {
				end(session.socket, POLICY, "different version");
				return;
			}
			session.clientNonce = RelayProtocol.readNonce(in);
			String name = StandardCharsets.UTF_8.decode(in).toString();
			if (!NAME.matcher(name).matches()) {
				throw new BadMessage("bad name");
			}
			session.name = name;
			session.relayNonce = new byte[RelayProtocol.NONCE];
			random.nextBytes(session.relayNonce);
			session.send(RelayProtocol.challenge(session.relayNonce));
		} else if (type == RelayProtocol.PROOF && session.name != null && !session.checking) {
			session.checking = true;
			String joinId = RelayProtocol.joinId(config.publicHost(), session.clientNonce, session.relayNonce);
			identity.verify(session.name, joinId).whenComplete((id, error) -> {
				if (error != null) {
					LOGGER.warn("Mojang's session service could not be reached");
					end(session.socket, BUSY, "try again later");
				} else if (id.isEmpty()) {
					end(session.socket, POLICY, "account not confirmed");
				} else {
					welcome(session, id.get());
				}
			});
		} else {
			throw new BadMessage("sign in first");
		}
	}

	private void welcome(Session session, UUID id) {
		synchronized (lock) {
			if (sessions.get(session.socket) != session) {
				return;
			}
			Session old = players.get(id);
			if (old != null) {
				// The same account reconnected before its old connection was noticed as dead.
				leave(old);
				end(old.socket, 1000, "signed in again");
			}
			session.id = id;
			session.nameId = nameId(session.name);
			session.name = null;
			session.clientNonce = session.relayNonce = null;
			players.put(id, session);
			players.put(session.nameId, session);
			session.send(RelayProtocol.simple(RelayProtocol.WELCOME));
		}
	}

	static UUID nameId(String name) {
		return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
	}

	/** Shows two players to each other as soon as both can see the other, and hides them when either cannot. */
	private void track(Session session, Set<UUID> seen) {
		seen.remove(session.id);
		seen.remove(session.nameId);
		Set<UUID> before = session.tracked;
		session.tracked = seen;
		for (UUID other : seen) {
			Session peer = players.get(other);
			UUID as = peer == null ? null : peer.sees(session);
			if (as != null && !before.contains(other)) {
				show(peer, other, session);
				show(session, as, peer);
			}
		}
		for (UUID other : before) {
			Session peer = players.get(other);
			UUID as = peer == null ? null : peer.sees(session);
			if (as != null && !seen.contains(other)) {
				session.send(RelayProtocol.clear(other));
				peer.send(RelayProtocol.clear(as));
			}
		}
	}

	private static void show(Session who, UUID as, Session to) {
		if (who.state != null) {
			to.send(RelayProtocol.show(as, who.state.aged((System.nanoTime() - who.received) / 1_000_000)));
		}
	}

	private void leave(Session session) {
		if (session.id != null && players.remove(session.id, session)) {
			for (UUID other : session.tracked) {
				Session peer = players.get(other);
				UUID as = peer == null ? null : peer.sees(session);
				if (as != null) {
					peer.send(RelayProtocol.clear(as));
				}
			}
			players.remove(session.nameId, session);
		}
		session.state = null;
		session.tracked = Set.of();
	}

	@Override
	public void onClose(WebSocket socket, int code, String reason, boolean remote) {
		synchronized (lock) {
			Session session = sessions.remove(socket);
			if (session != null) {
				leave(session);
				perAddress.computeIfPresent(session.address, (address, count) -> count > 1 ? count - 1 : null);
			}
		}
	}

	@Override
	public void onError(WebSocket socket, Exception error) {
		if (socket == null) {
			LOGGER.error("The relay could not start or keep running", error);
			System.exit(1);
		}
		LOGGER.debug("Connection problem", error);
	}
}
