package com.isycat.ditto3d.editor

import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.launch

/** Shows a changed graph at once. It goes on with the mesh that it has by the time its turn comes. */
internal fun SceneEditorDocument.setGeoGraph(next: GeoNodesGraphState) {
    val edit = Any()
    history.geoGraph.show(edit) { next }
    geoGraphDirty = true
    context.scope.launch {
        try {
            history.run(Ditto3dStrings.geoEditGraph(), geoScope(next)) {
                history.geoGraph.change { next.copy(targetMeshId = it.targetMeshId) }
            }
        } finally {
            history.geoGraph.done(edit)
        }
    }
}

/** The changes of the graph that follow each other closely, and what they do to its mesh, are one undo step. */
internal fun SceneEditorDocument.geoScope(graph: GeoNodesGraphState) =
    EditScope(listOfNotNull(graph.targetMeshId.takeIf { state.objectById(it) != null }), merge = "geo graph")
