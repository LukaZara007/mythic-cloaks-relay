package com.mythiccloaks.protocol;

/** A small token bucket: short bursts are fine, floods are not. */
public final class RateLimiter {
	private final double perSecond, burst;
	private double tokens;
	private long last = System.nanoTime();

	public RateLimiter(double perSecond, double burst) {
		this.perSecond = perSecond;
		this.burst = burst;
		this.tokens = burst;
	}

	public synchronized boolean allow() {
		long now = System.nanoTime();
		tokens = Math.min(burst, tokens + (now - last) / 1e9 * perSecond);
		last = now;
		if (tokens < 1) {
			return false;
		}
		tokens--;
		return true;
	}
}
