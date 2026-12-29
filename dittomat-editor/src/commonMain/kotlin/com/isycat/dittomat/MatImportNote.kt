package com.isycat.dittomat

import com.isycat.dittomat.i18n.DittoMatStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

const val SBS_EXTENSION: String = "sbs"

enum class MatImportIssue {
    /** Nothing here does what the node did, so its input passes through unchanged. */
    Skipped,

    /** Nothing here makes what the node made, so a plain gray takes its place. */
    Replaced,

    /** The node named in the detail takes its place. */
    Similar,

    /** The parameters named in the detail were calculated in a way that is not possible here. */
    Uncalculated,

    /** An output for which a material has no channel. */
    Output,

    /** More images or outputs than a nested graph can have. */
    TooMany,
}

/** Something that an imported material does not do as in the program it comes from. */
data class MatImportNote(
    val issue: MatImportIssue,
    val name: String,
    val detail: String = "",
    /** The nested graphs that lead to the node, outermost first. */
    val path: List<Int> = emptyList(),
    val nodeId: Int? = null,
    /** How many nodes this is about. The first is at [path]. */
    val count: Int = 1,
)

class MatImport(val material: DittoMatData, val notes: List<MatImportNote>)

/** Reads an `.sbs` file without changing it. Fails with a message for the artist. */
suspend fun readSbsMaterial(bytes: ByteArray, name: String): MatImport = withContext(Dispatchers.Default) {
    try {
        importSbs(bytes.decodeToString(), name)
    } catch (invalid: InvalidSbsFile) {
        throw IllegalArgumentException(DittoMatStrings.matImportInvalid(name), invalid)
    }
}
