package com.mythiccloaks.protocol;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * The small binary messages between a client and the optional relay.
 *
 * <p>Signing in works like joining a Minecraft server. The client tells Mojang's session service "I am joining the
 * server with this id", and the relay asks Mojang whether that is true. The access token only ever goes to Mojang.
 * The id is a hash of the relay's own address and random numbers from both sides, so a dishonest relay cannot reuse
 * a sign-in anywhere else.
 */
public final class RelayProtocol {
	public static final byte VERSION = 1;
	/** Client: version, 16 random bytes, player name. */
	public static final byte HELLO = 1;
	/** Relay: 16 random bytes. */
	public static final byte CHALLENGE = 2;
	/** Client: Mojang has been told, please check. */
	public static final byte PROOF = 3;
	/** Relay: signed in. */
	public static final byte WELCOME = 4;
	/** Client: my cosmetics changed. */
	public static final byte STATE = 5;
	/** Client: the complete list of players I can currently see. */
	public static final byte TRACK = 6;
	/** Relay: someone's cosmetics. */
	public static final byte SHOW = 7;
	/** Relay: forget someone. */
	public static final byte CLEAR = 8;
	/** Relay: this connection is ending. 1 means refused, 0 means try again later. */
	public static final byte REFUSED = 9;

	public static final int NONCE = 16, MAX_TRACKED = 128, STATE_BYTES = 18, MAX_MESSAGE = 2 + 16 * MAX_TRACKED;

	private RelayProtocol() {
	}

	/** Thrown for any message a correct program would never send. */
	public static final class BadMessage extends Exception {
		public BadMessage(String message) {
			super(message);
		}
	}

	public static ByteBuffer hello(byte[] nonce, String name) {
		byte[] text = name.getBytes(StandardCharsets.UTF_8);
		return ByteBuffer.allocate(2 + NONCE + text.length).put(HELLO).put(VERSION).put(nonce).put(text).flip();
	}

	public static ByteBuffer challenge(byte[] nonce) {
		return ByteBuffer.allocate(1 + NONCE).put(CHALLENGE).put(nonce).flip();
	}

	public static ByteBuffer simple(byte type) {
		return ByteBuffer.allocate(1).put(type).flip();
	}

	public static ByteBuffer refused(boolean forGood) {
		return ByteBuffer.allocate(2).put(REFUSED).put((byte) (forGood ? 1 : 0)).flip();
	}

	public static ByteBuffer state(CosmeticState state) {
		ByteBuffer out = ByteBuffer.allocate(1 + STATE_BYTES).put(STATE);
		write(out, state);
		return out.flip();
	}

	public static ByteBuffer track(Collection<UUID> players) {
		int count = Math.min(players.size(), MAX_TRACKED);
		ByteBuffer out = ByteBuffer.allocate(2 + 16 * count).put(TRACK).put((byte) count);
		players.stream().limit(count).forEach(id -> write(out, id));
		return out.flip();
	}

	public static ByteBuffer show(UUID player, CosmeticState state) {
		ByteBuffer out = ByteBuffer.allocate(17 + STATE_BYTES).put(SHOW);
		write(out, player);
		write(out, state);
		return out.flip();
	}

	public static ByteBuffer clear(UUID player) {
		ByteBuffer out = ByteBuffer.allocate(17).put(CLEAR);
		write(out, player);
		return out.flip();
	}

	private static void write(ByteBuffer out, UUID id) {
		out.putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits());
	}

	public static UUID readId(ByteBuffer in) throws BadMessage {
		need(in, 16);
		return new UUID(in.getLong(), in.getLong());
	}

	private static void write(ByteBuffer out, CosmeticState s) {
		out.put((byte) s.design()).put((byte) ((s.visible() ? 1 : 0) | (s.posing() ? 2 : 0))).putFloat(s.artworkSpeed()).putInt(s.loopAgeMillis())
			.putFloat(s.poseSpeed()).putInt(s.poseAgeMillis());
	}

	public static CosmeticState readState(ByteBuffer in) throws BadMessage {
		need(in, STATE_BYTES);
		int design = in.get(), flags = in.get();
		CosmeticState state = new CosmeticState(design, (flags & 1) != 0, in.getFloat(), in.getInt(), (flags & 2) != 0, in.getFloat(), in.getInt()).validated();
		if (state == null) {
			throw new BadMessage("impossible cosmetic state");
		}
		return state;
	}

	public static List<UUID> readPlayers(ByteBuffer in) throws BadMessage {
		need(in, 1);
		int count = in.get() & 0xFF;
		if (count > MAX_TRACKED) {
			throw new BadMessage("too many players");
		}
		List<UUID> players = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			players.add(readId(in));
		}
		return players;
	}

	public static byte[] readNonce(ByteBuffer in) throws BadMessage {
		need(in, NONCE);
		byte[] nonce = new byte[NONCE];
		in.get(nonce);
		return nonce;
	}

	public static void need(ByteBuffer in, int bytes) throws BadMessage {
		if (in.remaining() < bytes) {
			throw new BadMessage("message too short");
		}
	}

	/** The one-time "server id" both sides show to Mojang. */
	public static String joinId(String relayHost, byte[] clientNonce, byte[] relayNonce) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			digest.update("mythic-cloaks-relay/1\0".getBytes(StandardCharsets.UTF_8));
			digest.update(relayHost.toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.UTF_8));
			digest.update((byte) 0);
			digest.update(clientNonce);
			digest.update(relayNonce);
			return HexFormat.of().formatHex(digest.digest(), 0, 20);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
