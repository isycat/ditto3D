package com.isycat.dittomat

import com.isycat.editormodule.extension.DocumentContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import toolkit.files.FilePath
import java.lang.reflect.Proxy
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Edits of a material reach the scene that it belongs to. */
class MaterialSharingTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val received = LinkedBlockingQueue<DittoMatData>()
    private val doc = DittoMatDocument(
        context = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(DocumentContext::class.java)) { _, method, _ ->
            if (method.name == "getScope") scope else null
        } as DocumentContext,
        initialFile = FilePath.of("test.dittomat"),
        isUntitled = true,
        initialData = DittoMatData("Test", emptyList()),
        inLibrary = false,
        onLiveChanged = { material, _ -> received += material },
    )

    @AfterTest
    fun close() = scope.cancel()

    @Test
    fun whileOneChannelIsShownAlone() {
        doc.setCustomSolo("Coat")
        doc.addLayer(MatLayerKind.Fill)
        assertEquals(doc.data, received.poll(20, TimeUnit.SECONDS))
        doc.close()
    }

    @Test
    fun whenTheTabIsClosedRightAfterThem() {
        doc.addLayer(MatLayerKind.Fill)
        doc.close()
        assertEquals(doc.data, received.lastOrNull())
    }
}
