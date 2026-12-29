package com.isycat.ditto3d.kernel

/** Takes back the open stroke. The undo and redo history stay as they were. */
fun DittoSceneMaterialStack.cancelPaintStroke(): Boolean = (scene.native.ops.dmMatStackCancelPaintStroke.invokeExact(stackPtr) as Int) != 0

/** Starts an edit of the layers. Everything up to [endPaintEdit] is one step of the history. */
fun DittoSceneMaterialStack.beginPaintEdit(): Boolean = (scene.native.ops.dmMatStackBeginEdit.invokeExact(stackPtr) as Int) != 0

/** Ends an edit. It leaves a step when it changed the material, or in any case with [always]. */
fun DittoSceneMaterialStack.endPaintEdit(always: Boolean): Boolean =
    (scene.native.ops.dmMatStackEndEdit.invokeExact(stackPtr, if (always) 1 else 0) as Int) != 0

/** How many steps lie behind the layers. */
fun DittoSceneMaterialStack.paintPosition(): Long = scene.native.ops.dmMatStackHistoryPosition.invokeExact(stackPtr) as Long

/** Undoes or redoes up to [position]. Returns false when the history no longer reaches that far. */
fun DittoSceneMaterialStack.seekPaint(position: Long): Boolean =
    (scene.native.ops.dmMatStackSeekHistory.invokeExact(stackPtr, position) as Int) != 0
