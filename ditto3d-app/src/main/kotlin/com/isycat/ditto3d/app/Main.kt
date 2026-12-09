package com.isycat.ditto3d.app

import androidx.compose.ui.graphics.Color
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.editormodule.frame.runEditor
import com.isycat.editormodule.host.EditorProgram
import toolkit.ui.Icons

private val DITTO3D_ACCENT = Color(0xFF4A9EFF)

fun buildDitto3dProgram(): EditorProgram = EditorProgram(
    id = "ditto3d",
    name = Ditto3dStrings.appName(),
    icon = Icons.Model,
    accent = DITTO3D_ACCENT,
    start = { documents -> Ditto3dStartPage(documents) },
)

fun main(args: Array<String>) {
    val cli = HeadlessCliOptions.parse(args)
    if (cli.smoke) {
        println(HeadlessCli.runSmoke())
        return
    }
    if (cli.captureFile != null) {
        val report = HeadlessCli.runCapture(cli)
        println(
            "DITTO3D CAPTURE OK -> ${report.outputFile} " +
                "(verts=${report.vertexCount}, tris=${report.triangleCount}, " +
                "textured=${report.textured}, load=${"%.1f".format(report.loadMs)}ms, render=${"%.1f".format(report.renderMs)}ms)",
        )
        return
    }
    if (cli.uiCaptureFile != null) {
        val file = HeadlessCli.runUiCapture(cli)
        println("DITTO3D UI CAPTURE OK -> $file")
        return
    }

    runEditor(
        program = buildDitto3dProgram(),
        args = cli.forwardArgs,
    )
}
