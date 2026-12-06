package com.gensynth.core.cli;

import com.gensynth.core.recording.RecordedResult;
import org.junit.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * The arguments of {@code start}: project and recording options in any order.
 */
public class StartArgsTest {

    private final Path work = Path.of("work").toAbsolutePath();
    private final Path home = Path.of("home").toAbsolutePath();

    private StartArgs parse(String... args) {
        return StartArgs.parse(List.of(args), work, home);
    }

    @Test
    public void withoutRecordNothingIsRecorded() {
        StartArgs args = parse("a.gsynth");
        assertEquals("a.gsynth", args.target());
        assertNull(args.recording());
    }

    @Test
    public void recordWithoutFileUsesTheDefaultFileAndResults() {
        StartArgs args = parse("a.gsynth", "--record");
        assertNull(args.recording().file());
        assertEquals(Set.of(RecordedResult.SENT, RecordedResult.FAILED), args.recording().results());

        // Before the project, the next word is the project and not the file
        args = parse("--record", "a.gsynth");
        assertEquals("a.gsynth", args.target());
        assertNull(args.recording().file());
    }

    @Test
    public void recordFileAndResultsInAnyOrder() {
        StartArgs args = parse("a.gsynth", "--record", "run.gsrec", "--record-results", "sent,dropped");
        assertEquals(work.resolve("run.gsrec"), args.recording().file());
        assertEquals(Set.of(RecordedResult.SENT, RecordedResult.DROPPED), args.recording().results());

        args = parse("--record-results", "failed", "--record", "run.gsrec", "1");
        assertEquals("1", args.target());
        assertEquals(work.resolve("run.gsrec"), args.recording().file());
        assertEquals(Set.of(RecordedResult.FAILED), args.recording().results());
    }

    @Test
    public void wrongArgumentsShowTheUsage() {
        assertThrows(IllegalArgumentException.class, () -> parse());
        assertThrows(IllegalArgumentException.class, () -> parse("a.gsynth", "b.gsynth"));
        assertThrows(IllegalArgumentException.class, () -> parse("a.gsynth", "--rec"));
        assertThrows(IllegalArgumentException.class, () -> parse("a.gsynth", "--record-results"));
        assertThrows(IllegalArgumentException.class, () -> parse("a.gsynth", "--record", "--record-results", "lost"));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> parse("a.gsynth", "--record-results", "sent"));
        assertTrue(e.getMessage(), e.getMessage().contains("needs --record"));
    }
}
