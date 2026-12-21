package com.payroll.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class SlidingWindowLimiterTest {

    @Test
    void blocksOverTheLimitAndRecoversAfterTheWindow() {
        AtomicLong now = new AtomicLong(1_000);
        var l = new SlidingWindowLimiter(2, 60_000, now::get);
        assertTrue(l.tryAcquire("u"));
        assertTrue(l.tryAcquire("u"));
        assertFalse(l.tryAcquire("u"));
        assertTrue(l.tryAcquire("other"));
        now.addAndGet(60_000);
        assertTrue(l.tryAcquire("u"));
    }

    @Test
    void evictsIdleKeys() {
        AtomicLong now = new AtomicLong(0);
        var l = new SlidingWindowLimiter(1, 1000, now::get);
        l.tryAcquire("a");
        now.addAndGet(5000);
        l.evictIdle();
        assertEquals(0, l.trackedKeys());
    }
}
