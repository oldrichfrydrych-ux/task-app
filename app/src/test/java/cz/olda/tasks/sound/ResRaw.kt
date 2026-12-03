package cz.olda.tasks.sound

import java.io.File

/**
 * `app/src/main/res/raw`, found from wherever the test runner happens to have been started.
 *
 * Shared by the writer that fills the folder and the test that checks what is in it, which is the
 * whole reason it is not private to either.
 */
internal fun resRaw(): File {
    val candidates = listOf("src/main/res/raw", "app/src/main/res/raw", "../app/src/main/res/raw")
    return candidates.map { File(it).absoluteFile }.firstOrNull { it.parentFile?.isDirectory == true }
        ?: error("Cannot find src/main/res from ${File(".").absolutePath}")
}
