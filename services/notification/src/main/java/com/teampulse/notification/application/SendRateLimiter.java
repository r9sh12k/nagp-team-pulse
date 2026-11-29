package com.teampulse.notification.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Keeps this task's email rate below its share of the SES account send rate (Backend.md §9.2): a simple
 * token bucket refilled continuously. Lock-based rather than {@code synchronized} so waiting virtual
 * threads never pin their carrier.
 */
@Component
public class SendRateLimiter {

    private final double permitsPerSecond;
    private final ReentrantLock lock = new ReentrantLock();
    private double available;
    private long lastRefillNanos = System.nanoTime();

    public SendRateLimiter(@Value("${teampulse.notifications.max-emails-per-second:10}") double permitsPerSecond) {
        if (permitsPerSecond <= 0) {
            throw new IllegalArgumentException("max-emails-per-second must be positive");
        }
        this.permitsPerSecond = permitsPerSecond;
        this.available = permitsPerSecond;
    }

    /**
     * Waits for a permit.
     *
     * @throws IllegalStateException if no permit became available within {@code timeout}
     */
    public void acquire(long timeout, TimeUnit unit) {
        long deadline = System.nanoTime() + unit.toNanos(timeout);
        while (true) {
            lock.lock();
            try {
                refill();
                if (available >= 1) {
                    available -= 1;
                    return;
                }
            } finally {
                lock.unlock();
            }
            if (System.nanoTime() >= deadline) {
                throw new IllegalStateException("Email send rate limit reached");
            }
            try {
                Thread.sleep(Math.max(1, (long) (1000 / permitsPerSecond)));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for the send rate limit", ex);
            }
        }
    }

    private void refill() {
        long now = System.nanoTime();
        available = Math.min(permitsPerSecond, available + (now - lastRefillNanos) / 1e9 * permitsPerSecond);
        lastRefillNanos = now;
    }
}
