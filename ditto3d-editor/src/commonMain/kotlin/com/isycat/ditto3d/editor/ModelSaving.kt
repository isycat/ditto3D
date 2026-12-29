package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.Dialog
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.editormodule.extension.SaveOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import toolkit.files.FilePath

internal const val PROJECT_EXTENSION = "ditto3d"

/** The formats of other programs that Save writes. The others can only be opened. */
private val SAVED_MODELS = setOf("glb", "fbx", "usd", "usda", "stl", "3mf")

/** What a scene can have that is lost when it is saved as the file of another program. */
internal enum class SaveLoss {
    Objects,
    Looks,
    PaintLayers,
    Textures,
    Skeleton,
    Animations,
    Modifiers,
    GeometryNodes,
    SculptLayers,
    DetailLevels,
    ShapeKeys,
    ;

    fun label(): String = when (this) {
        Objects -> Ditto3dStrings.saveLossObjects()
        Looks -> Ditto3dStrings.saveLossLooks()
        PaintLayers -> Ditto3dStrings.saveLossPaintLayers()
        Textures -> Ditto3dStrings.saveLossTextures()
        Skeleton -> Ditto3dStrings.saveLossSkeleton()
        Animations -> Ditto3dStrings.saveLossAnimations()
        Modifiers -> Ditto3dStrings.saveLossModifiers()
        GeometryNodes -> Ditto3dStrings.saveLossGeometryNodes()
        SculptLayers -> Ditto3dStrings.saveLossSculptLayers()
        DetailLevels -> Ditto3dStrings.saveLossDetailLevels()
        ShapeKeys -> Ditto3dStrings.saveLossShapeKeys()
    }
}

internal enum class SaveAnswer { Project, Model, Cancel }

/** Asks how to save a scene that was opened from [file], which can't hold its [losses], or can't be written at all. */
internal class SaveQuestion(val file: FilePath, val losses: Set<SaveLoss>) {
    val answer = CompletableDeferred<SaveAnswer>()
    val canWriteModel: Boolean = isSavedModel(file)
    val format: String = file.extension.uppercase()
}

internal fun isProject(file: FilePath): Boolean = file.extension.equals(PROJECT_EXTENSION, ignoreCase = true)

private fun isSavedModel(file: FilePath): Boolean = file.extension.lowercase() in SAVED_MODELS

/**
 * Saves a scene that was opened from the file of another program. If that file would lose something, the person chooses first
 * between it and a project. What they accepted to lose is not asked about again while the scene is open.
 */
internal suspend fun SceneEditorDocument.saveModel(): SaveOutcome {
    val file = filePath
    val losses = history.unrecorded { lossesIn(file.extension.lowercase()) }
    if (isSavedModel(file) && acceptedLosses.containsAll(losses)) return writeTo(file)
    if (saveQuestion != null) throw CancellationException("Already asking")
    val question = SaveQuestion(file, losses)
    saveQuestion = question
    val answer = try {
        // Its question shows in its own tab, and it can be saved from behind others.
        context.show(this)
        question.answer.await()
    } finally {
        saveQuestion = null
    }
    return when (answer) {
        SaveAnswer.Project -> saveAsProject(file)
        SaveAnswer.Model -> {
            acceptedLosses += losses
            writeTo(file)
        }
        SaveAnswer.Cancel -> throw CancellationException("Not saved")
    }
}

private suspend fun SceneEditorDocument.saveAsProject(model: FilePath): SaveOutcome {
    val pick = Ditto3dHostHooks.onPickExportFile ?: return SaveOutcome.NotSaved(Ditto3dStrings.saveUseSaveAs())
    val suggested = model.sibling("${model.nameWithoutExtension}.$PROJECT_EXTENSION")
    val chosen = pick(Ditto3dStrings.saveProjectTitle(), suggested.text, listOf("*.$PROJECT_EXTENSION"), Ditto3dStrings.documentTypeName())
        ?: throw CancellationException("Not saved")
    return writeTo(if (isProject(chosen)) chosen else chosen.sibling("${chosen.name}.$PROJECT_EXTENSION"))
}

/** Writes the scene to [file], which it belongs to from then on. */
internal suspend fun SceneEditorDocument.writeTo(file: FilePath): SaveOutcome {
    val content = content() ?: return SaveOutcome.NotSaved(Ditto3dStrings.importNoMesh(title))
    runCatching { withContext(Dispatchers.Default) { content.write(context.files, file) } }.onFailure { failure ->
        if (failure !is Exception || failure is CancellationException) throw failure
        return SaveOutcome.NotSaved(failure.message ?: file.name)
    }
    content.savedAs(file)
    return SaveOutcome.Saved
}

/** The mesh that a file of another program gets, which holds only one: the active one, or else the first. */
internal val SceneEditorDocument.savedMesh: Long?
    get() = state.activeObject()?.takeIf { it.isMesh }?.id ?: state.order.firstOrNull { state.objectById(it)?.isMesh == true }

/** What a file with this [extension] would lose of the scene as it is now. */
internal suspend fun SceneEditorDocument.lossesIn(extension: String): Set<SaveLoss> {
    val mesh = savedMesh ?: return if (state.order.isEmpty()) emptySet() else setOf(SaveLoss.Objects)
    val skeleton = skeletonOf(mesh)
    val info = state.objectById(mesh)
    val held = setOf(mesh, skeleton, info?.parentId?.takeIf { group -> state.order.count { state.objectById(it)?.parentId == group } == 1 })
    val holdsPaint = extension == "glb"
    return buildSet {
        fun add(loss: SaveLoss, lost: Boolean) {
            if (lost) add(loss)
        }
        add(SaveLoss.Objects, state.order.any { it !in held })
        add(SaveLoss.Looks, info?.looks.orEmpty().size > 1)
        add(SaveLoss.PaintLayers, projectLayers.setsOf(mesh).any { projectLayers.holdsWork(it) })
        add(SaveLoss.Textures, !holdsPaint && (mesh !in texturedFromBeside && texturesByMesh[mesh].orEmpty().any { it.hasAny }))
        add(SaveLoss.Skeleton, skeleton != null && extension in setOf("stl", "3mf"))
        add(SaveLoss.Animations, clips.of(skeleton).isNotEmpty() && extension !in setOf("glb", "fbx"))
        add(SaveLoss.Modifiers, history.modifiers.now[mesh].orEmpty().isNotEmpty())
        add(SaveLoss.GeometryNodes, usesGeoGraph())
        add(SaveLoss.SculptLayers, primitives.meshTools.listSculptLayers(mesh).layers.isNotEmpty())
        add(SaveLoss.DetailLevels, primitives.multires.info(mesh).levelCount > 1)
        add(SaveLoss.ShapeKeys, primitives.shapeKeys.list(mesh).isNotEmpty())
    }
}

@Composable
internal fun SaveQuestionDialog(question: SaveQuestion) {
    val lost = question.losses.joinToString(", ") { it.label() }
    fun answer(answer: SaveAnswer): () -> Unit = { question.answer.complete(answer) }
    Dialog(
        title = Ditto3dStrings.saveProjectQuestion(question.file.nameWithoutExtension),
        main = Ditto3dStrings.saveProjectMain(),
        onMain = answer(SaveAnswer.Project),
        onCancel = answer(SaveAnswer.Cancel),
        about = if (question.canWriteModel) {
            Ditto3dStrings.saveModelLoses(question.format, lost)
        } else {
            Ditto3dStrings.saveModelUnwritable(question.format)
        },
        aside = {
            if (question.canWriteModel) {
                Button(Ditto3dStrings.saveModelAnyway(question.format), answer(SaveAnswer.Model), kind = ButtonKind.Text)
            }
        },
    )
}
