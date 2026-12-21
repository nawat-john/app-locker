package dev.applocker;

import static dev.applocker.LockService.IGNORE;
import static dev.applocker.LockService.LEAVE;
import static dev.applocker.LockService.LOCK;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.util.Set;

import org.junit.Test;

public class LogicTest {
    private static final Set<String> LOCKED = Set.of("bank", "chat");
    private static final Set<String> IGNORED = Set.of("dev.applocker", "com.android.systemui", "keyboard");

    @Test public void codesRoundTrip() {
        String pin = Codes.encode(Codes.PIN, "1234");
        assertEquals(Codes.PIN, Codes.type(pin));
        assertTrue(Codes.verify(pin, "1234"));
        assertFalse(Codes.verify(pin, "1235"));
        assertFalse(Codes.verify(pin, "12345"));
        assertFalse(Codes.verify(pin, ""));

        String pattern = Codes.encode(Codes.PATTERN, "01258");
        assertEquals(Codes.PATTERN, Codes.type(pattern));
        assertTrue(Codes.verify(pattern, "01258"));
        assertFalse(Codes.verify(pattern, "85210"));
    }

    @Test public void saltMakesEqualCodesDiffer() {
        assertNotEquals(Codes.encode(Codes.PIN, "0000"), Codes.encode(Codes.PIN, "0000"));
    }

    @Test public void corruptDataNeverUnlocks() {
        for (String bad : new String[]{"", "n", "n:1:zz:zz", "n:x:00:00", "n:10:00", "n:10:0:0:0"}) {
            assertFalse(bad, Codes.verify(bad, "1234"));
            assertFalse(bad, Codes.verify(bad, ""));
        }
    }

    @Test public void lockDecisions() {
        assertEquals(LOCK, LockService.decide("bank", null, LOCKED, IGNORED));
        assertEquals(IGNORE, LockService.decide("bank", "bank", LOCKED, IGNORED));     // just unlocked
        assertEquals(LOCK, LockService.decide("chat", "bank", LOCKED, IGNORED));       // other locked app
        assertEquals(LEAVE, LockService.decide("launcher", "bank", LOCKED, IGNORED));  // left: relock
        assertEquals(IGNORE, LockService.decide("com.android.systemui", "bank", LOCKED, IGNORED)); // shade
        assertEquals(IGNORE, LockService.decide("keyboard", "bank", LOCKED, IGNORED));
        assertEquals(IGNORE, LockService.decide("dev.applocker", null, LOCKED, IGNORED)); // our lock screen
        assertEquals(IGNORE, LockService.decide(null, null, LOCKED, IGNORED));
    }

    @Test public void patternPassesOverMiddleDot() {
        // 0 1 2
        // 3 4 5
        // 6 7 8
        assertEquals(1, PatternView.between(0, 2));
        assertEquals(4, PatternView.between(0, 8));
        assertEquals(4, PatternView.between(2, 6));
        assertEquals(3, PatternView.between(0, 6));
        assertEquals(4, PatternView.between(7, 1));
        assertEquals(-1, PatternView.between(0, 1)); // neighbours
        assertEquals(-1, PatternView.between(0, 5)); // knight move
        assertEquals(-1, PatternView.between(0, 7));
    }
}
