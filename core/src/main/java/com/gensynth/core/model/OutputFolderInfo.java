package com.gensynth.core.model;

import java.nio.file.Path;

/**
 * Folder where each new simulation creates its own output folder.
 *
 * @param path        the folder in use: the chosen one, or the default one
 * @param defaultPath the default folder
 * @param custom      whether the user chose the folder
 */
public record OutputFolderInfo(Path path, Path defaultPath, boolean custom) {
}
