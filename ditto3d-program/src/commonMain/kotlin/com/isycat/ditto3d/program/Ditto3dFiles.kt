package com.isycat.ditto3d.program

import toolkit.shell.FileOpener
import toolkit.shell.FileType

/**
 * File types owned by ditto3D (`.ditto3d` scenes and `.dittomat` materials), both opting into generated preview
 * thumbnails across Windows, macOS, and Linux, with light folded-page document icons as fallback.
 */
internal object Ditto3dFiles : FileOpener {
    override val id: String = "ditto3d"
    override val name: String = "ditto3D"
    override val takesDefault: Boolean = true
    override val categories: List<String> = listOf("Graphics", "3DGraphics")

    override val fileTypes: List<FileType> = listOf(
        FileType(
            extension = "ditto3d",
            description = "ditto3D scene",
            mimeType = "application/x-ditto3d",
            identifier = "com.isycat.ditto3d.scene",
            declares = true,
            thumbnail = true,
        ),
        FileType(
            extension = "dittomat",
            description = "ditto3D material",
            mimeType = "application/x-dittomat",
            identifier = "com.isycat.ditto3d.material",
            declares = true,
            thumbnail = true,
        ),
    )
}
