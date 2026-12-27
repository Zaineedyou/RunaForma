package com.bellatrixos.linux

import java.io.File
import java.nio.file.Files

const val CONFIG_DIR = ".config/runaforma"
private const val OLD_NAME = "bellatrix"

/**
 * Moves ~/.config/bellatrix to ~/.config/runaforma and leaves a symlink at the old path,
 * so scripts and widgets that still use it keep working. Safe to run on every start.
 * A file present in both keeps the new one; the old folder is then kept as bellatrix.bak.
 */
fun migrateLauncherConfig(home: File) {
    val config = File(home, ".config")
    val old = File(config, OLD_NAME)
    val new = File(home, CONFIG_DIR)
    if (Files.isSymbolicLink(old.toPath())) return
    new.mkdirs()
    if (old.isDirectory) {
        moveInto(old, new)
        if (old.exists() && !old.delete()) {
            if (!old.renameTo(File(config, "$OLD_NAME.bak"))) return
        }
    }
    if (!old.exists()) Files.createSymbolicLink(old.toPath(), File(new.name).toPath())
}

private fun moveInto(from: File, to: File) {
    for (child in from.listFiles().orEmpty()) {
        val target = File(to, child.name)
        val link = Files.isSymbolicLink(child.toPath())
        if (!target.exists()) {
            child.renameTo(target)
        } else if (!link && child.isDirectory && target.isDirectory) {
            moveInto(child, target)
            child.delete() // only succeeds once empty
        }
    }
}
