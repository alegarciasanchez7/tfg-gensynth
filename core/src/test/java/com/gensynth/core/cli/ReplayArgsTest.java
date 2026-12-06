package com.gensynth.core.cli;

import com.gensynth.core.recording.ReplaySpeed;
import org.junit.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.*;

/**
 * The arguments of {@code replay <file.gsrec>}.
 */
public class ReplayArgsTest {

    private static final Path WORK = Path.of("work").toAbsolutePath();
    private static final Path HOME = Path.of("home").toAbsolutePath();

    private static ReplayArgs parse(String... args) {
        return ReplayArgs.parse(List.of(args), WORK, HOME);
    }

    @Test
    public void withoutOptionsTheWholeRecordingOnceAtTheOriginalPace() {
        ReplayArgs args = parse("run.gsrec");

        assertEquals(WORK.resolve("run.gsrec"), args.file());
        assertEquals(1, args.request().fromN());
        assertEquals(Long.MAX_VALUE, args.request().toN());
        assertEquals(ReplaySpeed.pace(1.0), args.request().speed());
        assertEquals(Integer.valueOf(1), args.request().passes());
        assertTrue(args.request().flowIds().isEmpty());
        assertTrue(args.request().outputs().isEmpty());
    }

    @Test
    public void readsTheSpeedTheRangeAndThePasses() {
        assertEquals(ReplaySpeed.pace(2.0), parse("r.gsrec", "--speed", "2").request().speed());
        assertEquals(ReplaySpeed.pace(4.0), parse("r.gsrec", "--speed", "x4").request().speed());
        assertEquals(ReplaySpeed.pace(0.5), parse("r.gsrec", "--speed", "0.5x").request().speed());
        assertTrue(parse("r.gsrec", "--speed", "MAX").request().speed().isMax());
        assertEquals(ReplaySpeed.fixedRate(250), parse("r.gsrec", "--rate", "250").request().speed());

        ReplayArgs ranged = parse("--from", "10", "r.gsrec", "--to", "20", "--repeat", "3");
        assertEquals(10, ranged.request().fromN());
        assertEquals(20, ranged.request().toN());
        assertEquals(Integer.valueOf(3), ranged.request().passes());
        assertNull(parse("r.gsrec", "--repeat", "forever").request().passes());
    }

    @Test
    public void wrongArgumentsExplainTheUsage() {
        assertThrows(IllegalArgumentException.class, () -> parse());
        assertThrows(IllegalArgumentException.class, () -> parse("a.gsrec", "b.gsrec"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--speed"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--speed", "fast"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--speed", "0"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--speed", "2", "--rate", "5"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--from", "0"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--from", "9", "--to", "3"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--repeat", "never"));
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
            () -> parse("r.gsrec", "--loop", "2"));
        assertTrue(unknown.getMessage().contains(ReplayArgs.USAGE));
    }
}
