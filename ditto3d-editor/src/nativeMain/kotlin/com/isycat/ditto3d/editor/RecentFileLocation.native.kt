package com.isycat.ditto3d.editor

import toolkit.files.FilePath

internal actual fun recentFileLocation(path: FilePath): String = path.parent?.text.orEmpty()
