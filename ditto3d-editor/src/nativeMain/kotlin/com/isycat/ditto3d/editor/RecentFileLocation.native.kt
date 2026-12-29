package com.isycat.ditto3d.editor

import toolkit.files.FilePath
import toolkit.files.shown

internal actual fun recentFileLocation(path: FilePath): String = path.parent?.shown.orEmpty()
