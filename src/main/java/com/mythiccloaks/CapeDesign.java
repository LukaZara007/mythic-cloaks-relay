package com.mythiccloaks;

/** The cape collection. The order is the cycling order and the ordinal is the network id, so new capes go at the end. */
public enum CapeDesign {
	NONE("none", 0),
	EMERALD("emerald", 8),
	MIDNIGHT("midnight", 12),
	VOYAGE("voyage", 16),
	REAPER("reaper", 12),
	SPIDER("spider", 16),
	PHOENIX("phoenix", 10),
	DRAGON("dragon", 12),
	WOLF("wolf", 10),
	RONIN("ronin", 10),
	FOX("fox", 12),
	WHALE("whale", 12);

	public static final int FPS = 24;
	private static final CapeDesign[] VALUES = values();

	public final String id;
	public final int seconds;

	CapeDesign(String id, int seconds) {
		this.id = id;
		this.seconds = seconds;
	}

	public int frames() {
		return seconds * FPS;
	}

	/** Steps through the real capes in either direction, skipping NONE. */
	public CapeDesign cycle(int step) {
		int count = VALUES.length - 1;
		int from = this == NONE ? (step > 0 ? -1 : 0) : ordinal() - 1;
		return VALUES[Math.floorMod(from + step, count) + 1];
	}

	public static CapeDesign byNetworkId(int id) {
		return id >= 0 && id < VALUES.length ? VALUES[id] : NONE;
	}

	public static CapeDesign byId(String id) {
		for (CapeDesign design : VALUES) {
			if (design.id.equals(id)) {
				return design;
			}
		}
		return NONE;
	}
}
