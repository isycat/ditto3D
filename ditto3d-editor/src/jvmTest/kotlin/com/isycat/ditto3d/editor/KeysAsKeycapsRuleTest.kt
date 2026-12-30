package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.Ditto3dKeys
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyCommand
import toolkit.appshell.keys.Keymap
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.io.path.readLines
import kotlin.io.path.walk
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A key is only ever shown as a keycap, so no text names one. Give it to `keys =`, or to a `KeyHint`. */
class KeysAsKeycapsRuleTest {
    @AfterTest
    fun noKeymap() {
        Ditto3dHostHooks.keymap = null
    }

    @Test
    fun noTextNamesAKey() {
        val bundles = sources().filter { it.extension == "ftl" }
        assertTrue(bundles.size >= 4, "Expected the English and French texts, found $bundles")
        val found = bundles.flatMap { file ->
            file.readLines().filter { line ->
                val (id, text) = line.split(" = ", limit = 2).takeIf { it.size == 2 } ?: return@filter false
                // The host's list of shortcuts takes these whole and draws the keys itself.
                !GESTURE_INPUT.matches(id) && namesKey(text)
            }.map { "${file.parent.name}: $it" }
        }
        assertEquals(emptyList(), found, "Take the key out of the text and pass it as keys")
    }

    @Test
    fun noTextInTheCodeNamesAKey() {
        val found = sources().filter { it.extension == "kt" }.flatMap { file ->
            file.readLines().flatMap { line -> LITERAL.findAll(line).map { it.groupValues[1] } }
                // Without a space it is a shortcut for a menu, such as Ctrl+D.
                .filter { ' ' in it && namesKey(it) }.map { "${file.name}: $it" }
        }
        assertEquals(emptyList(), found, "Take the key out of the text and pass it as keys")
    }

    @Test
    fun theRuleKnowsAKeyFromAWord() {
        val keys = listOf(
            "Exit (Esc)",
            "Quitter (Échap)",
            "Maj+clic",
            "Frame (F)",
            "Grow ([ / ])",
            "Press X to switch",
            "Mask (X to toggle)",
            "Masque (X pour inverser)",
            "Cut (click edges · C for selected)",
            "Rename · F2",
        )
        assertEquals(keys, keys.filter(::namesKey))
        val words = listOf(
            "Mirror horizontal (U)",
            "Mirror weights (X)",
            "Limit weights (4)",
            "Suppr. intérieur",
            "Shifts the cut",
            "Shift key 3 down",
        )
        assertEquals(listOf("Shift key 3 down"), words.filter(::namesKey))
    }

    @Test
    fun aKeyThatThePersonChangedIsTheOneShown() {
        assertEquals(listOf("Ctrl", "X"), keyMarks(Ditto3dKeys.dissolve))
        val keymap = Keymap<KeyCommand>(emptyList(), { null }, {}, false)
        Ditto3dHostHooks.keymap = keymap
        assertEquals(listOf("Ctrl", "X"), keyMarks(Ditto3dKeys.dissolve))
        keymap.assign(Ditto3dKeys.dissolve, KeyChord(KeyCodes.D, shift = true), Ditto3dKeys.declarations)
        assertEquals(listOf("Shift", "D"), keyMarks(Ditto3dKeys.dissolve))
        keymap.clear(Ditto3dKeys.dissolve)
        assertEquals(emptyList(), keyMarks(Ditto3dKeys.dissolve))
    }

    private fun namesKey(text: String) = KEY.containsMatchIn(text)

    private fun sources(): List<Path> {
        val root = listOf(Path.of(".."), Path.of("")).first { Files.isRegularFile(it.resolve("settings.gradle.kts")) }
        return SHOWN.map { root.resolve(it) }.filter(Files::isDirectory).flatMap { it.walk() }
    }

    private companion object {
        val SHOWN = listOf(
            "ditto3d-editor/src/commonMain",
            "ditto3d-viewport/src/commonMain",
            "ditto3d-viewport/src/hostMain",
            "dittomat-editor/src/commonMain",
        )
        val GESTURE_INPUT = Regex("gesture-[a-z]+-input")
        val LITERAL = Regex(""""((?:[^"\\]|\\.)*)"""")

        /** Named keys, function keys, a lone letter or bracket in parentheses, and a letter to press. U, V, X, Y and Z in parentheses are axes. */
        val KEY = Regex(
            """(?<!\p{L})(Ctrl|Shift|Alt|Esc|Del|Maj|Échap|Suppr(?!\.)|F[1-9][0-2]?)(?!\p{L})""" +
                """|\([A-TW]\)|\(\[|[(·] ?[A-Z] (to|for|pour) |(Press|press|Appuyer sur|Appuyez sur|hold|Hold|maintenir|Maintenir) [A-Z](?!\p{L})""",
        )
    }
}
