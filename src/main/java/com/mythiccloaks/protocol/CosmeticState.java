package com.mythiccloaks.protocol;

import com.mythiccloaks.CapeDesign;

/**
 * What one player shows to others. Times travel as ages, never as clock readings, so two computers with different
 * clocks still agree. Bone positions are never sent: every client works out the cloth from the player it can see.
 */
public record CosmeticState(int design, boolean visible, float artworkSpeed, int loopAgeMillis, boolean posing, float poseSpeed, int poseAgeMillis) {
	public static final CosmeticState EMPTY = new CosmeticState(0, false, 1f, 0, false, 1f, 0);
	private static final int MAX_POSE_AGE = 60 * 60 * 1000;

	/** Returns a safe copy, or null when the message could not have come from a working client. */
	public CosmeticState validated() {
		if (design < 0 || design >= CapeDesign.values().length || !Float.isFinite(artworkSpeed) || !Float.isFinite(poseSpeed)
			|| loopAgeMillis < 0 || poseAgeMillis < 0) {
			return null;
		}
		float speed = Math.clamp(artworkSpeed, 0.25f, 2f);
		int loop = CapeDesign.byNetworkId(design).seconds * 1000;
		return new CosmeticState(design, visible, speed, loop == 0 ? 0 : loopAgeMillis % loop, posing, Math.clamp(poseSpeed, 0.5f, 2f),
			Math.min(poseAgeMillis, MAX_POSE_AGE));
	}

	/** The same state after some time has passed. loopAge counts artwork time, so speed matters. */
	public CosmeticState aged(long millis) {
		int loop = CapeDesign.byNetworkId(design).seconds * 1000;
		return new CosmeticState(design, visible, artworkSpeed, loop == 0 ? 0 : (int) ((loopAgeMillis + (long) (millis * artworkSpeed)) % loop), posing, poseSpeed,
			(int) Math.min(MAX_POSE_AGE, poseAgeMillis + millis));
	}
}
