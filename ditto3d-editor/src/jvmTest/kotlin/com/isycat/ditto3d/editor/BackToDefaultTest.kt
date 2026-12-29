package com.isycat.ditto3d.editor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** When a setting's row says that it was changed, with a button back to its default. */
class BackToDefaultTest {
    @Test fun onlyAValueOtherThanItsDefaultIsChanged() {
        assertNull(changedFrom(2, 2))
        assertNull(changedFrom(2, null), "It has no default")
        assertEquals("", changedFrom(3, 2))
    }

    @Test fun aNewModifierHasTheAxisThatItsPanelGoesBackTo() = assertEquals(
        setOf(ObjectModifierKind.Array, ObjectModifierKind.SimpleDeform, ObjectModifierKind.Screw),
        ObjectModifierKind.entries.filter { it.usualAxis == 1 }.toSet(),
    )
}
