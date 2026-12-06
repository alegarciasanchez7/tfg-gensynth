package com.gensynth.core.connectors.runtime;

import java.nio.file.Path;

/**
 * Implemented by a connector session that writes to a local file (File Output), so the live
 * monitor can show which file is written, how many messages it holds, and open it.
 */
public interface FileTarget {

    /**
     * @return absolute path of the file being written
     */
    Path file();

    /**
     * @return messages written to the file so far
     */
    long messagesWritten();
}
