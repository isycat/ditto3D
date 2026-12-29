package com.isycat.dittomat

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val SIZE = 16
private const val OUTPUT_ROUGHNESS = 2
private const val COLOR_TOLERANCE = 7

class SbsImportTest {
    private val hasKernel = nativeMatGraphStats() != null

    private fun import(build: SbsFixture.() -> Unit) = importSbs(SbsFixture().apply(build).text(), "Test")

    private fun MatImport.graph() = assertNotNull(material.graph)

    private fun MatImport.node(kind: MatGraphNodeKind) = graph().nodes.single { it.kind == kind }

    /** Red, green and blue of the middle pixel, as the screen shows them. */
    private fun MatImport.color(): List<Int> {
        val pixels = assertNotNull(DittoMatGraphEvaluator.evaluate(graph(), SIZE).baseColor).pixels
        val pixel = pixels[SIZE * SIZE / 2 + SIZE / 2]
        return listOf(pixel shr 16 and 0xFF, pixel shr 8 and 0xFF, pixel and 0xFF)
    }

    private fun assertColor(expected: List<Float>, actual: MatImport) {
        if (!hasKernel) return
        val color = actual.color()
        // The exponent 2.2 is a little off the sRGB curve in dark tones.
        assertTrue(expected.zip(color).all { (e, a) -> abs(e * 255 - a) <= COLOR_TOLERANCE }, "${expected.map { it * 255 }} is $color")
    }

    /** What a graph makes of the gray 0.25, for filters that work on every pixel by itself. */
    private fun gray(build: SbsFixture.Graph.(Int) -> Int) = import {
        graph("material") {
            val gray = filter("uniform", parameters = float("outputcolor", 0.25f, 0.25f, 0.25f, 1f))
            output("basecolor", "baseColor", build(gray))
        }
    }

    @Test
    fun colorsAndBlendsKeepTheirValues() {
        val imported = import {
            graph("material") {
                val red = filter("uniform", gray = false, parameters = float("outputcolor", 0.8f, 0.2f, 0.4f, 1f))
                val gray = filter("uniform", parameters = float("outputcolor", 0.5f, 0.5f, 0.5f, 1f))
                val product = filter("blend", "source" to red, "destination" to gray, gray = false, parameters = int("blendingmode", 3))
                output("basecolor", "baseColor", product)
                output("rough", "roughness", gray)
            }
        }
        assertEquals(emptyList(), imported.notes)
        assertColor(listOf(0.4f, 0.1f, 0.2f), imported)
        val roughness = imported.graph().outputs[OUTPUT_ROUGHNESS]
        assertEquals(MatGraphNodeKind.UniformColor, imported.graph().nodes.first { it.id == roughness }.kind)
    }

    @Test
    fun levelsAndCurvesKeepTheirShape() {
        assertColor(listOf(0.5f), gray { filter("levels", "input1" to it, parameters = float("levelinhigh", 0.5f, 0.5f, 0.5f, 1f)) })
        assertColor(
            listOf(0.75f),
            gray {
                filter(
                    "levels",
                    "input1" to it,
                    parameters = float("levelinlow", 1f, 1f, 1f, 1f) + float("levelinhigh", 0f, 0f, 0f, 1f),
                )
            },
        )
        fun key(x: Float, y: Float) = SbsFixture.Graph("").run { float("position", x, y) + float("left", x, y) + float("right", x, y) }
        val straight = gray { filter("curve", "input1" to it, extra = cells("curveluminance", key(0f, 1f), key(1f, 0f))) }
        assertColor(listOf(0.75f), straight)
        assertEquals(emptyList(), straight.notes)
        val peak = gray { filter("curve", "input1" to it, extra = cells("curveluminance", key(0f, 0f), key(0.3f, 0.9f), key(1f, 0f))) }
        assertColor(listOf(0.75f), peak)
        assertEquals(MatGraphNodeKind.Function, peak.graph().nodes.first { it.name == "Curve" }.kind)
    }

    @Test
    fun gradientsKeepAllTheirColors() {
        fun stop(at: Float, r: Float, g: Float, b: Float) = SbsFixture.Graph("").run { float("position", at) + float("value", r, g, b, 1f) }
        val stops = arrayOf(stop(0f, 0f, 0f, 0f), stop(0.2f, 1f, 0f, 0f), stop(0.3f, 0f, 1f, 0.5f), stop(1f, 1f, 1f, 1f))
        val gradient = gray { filter("gradient", "input1" to it, gray = false, extra = cells("gradientrgba", *stops)) }
        assertColor(listOf(0.5f, 0.5f, 0.25f), gradient)
    }

    @Test
    fun nestedGraphsUseTheValuesTheyAreGiven() {
        val imported = import {
            graph("material") {
                val gray = filter("uniform", parameters = float("outputcolor", 0.5f, 0.5f, 0.5f, 1f))
                val inner = instance("fade", 1, "picture" to gray, parameters = float("amount", 0.8f))
                output("basecolor", "baseColor", inner)
            }
            graph("fade") {
                value("amount", 0.1f)
                image(1, "picture")
                val white = filter("uniform", parameters = float("outputcolor", 1f, 1f, 1f, 1f))
                val half = filter("blend", "source" to white, "destination" to 1, parameters = calculated("opacitymult", "amount", 0.5f))
                val faded = filter("blend", "source" to 1, "destination" to half, parameters = variable("opacitymult", "amount"))
                output("output", null, faded)
            }
        }
        // 0.5 with 0.4 of white, then 0.8 of the picture over that.
        assertColor(listOf(0.54f, 0.54f, 0.54f), imported)
        val nested = imported.node(MatGraphNodeKind.NestedGraph)
        assertEquals(listOf("Blend opacity"), nested.exposedParams.map { it.label })
        assertEquals("picture", nested.sockets.single().label)
    }

    @Test
    fun nodesWithoutACounterpartStayVisibleAndAreListed() {
        val imported = import {
            library(7, "strange_machine.sbs")
            graph("material") {
                val gray = filter("uniform", parameters = float("outputcolor", 0.5f, 0.5f, 0.5f, 1f))
                val machine = instance("strange_machine", 7, "input" to gray)
                output("basecolor", "baseColor", machine)
                output("height", "height", filter("fxmaps"))
                output("mask", "anisotropyLevel", gray)
            }
            graph("unused") { output("output", null, filter("uniform")) }
        }
        assertColor(listOf(0.5f, 0.5f, 0.5f), imported)
        val issues = imported.notes.associate { it.name to it.issue }
        assertEquals(
            mapOf("strange_machine" to MatImportIssue.Skipped, "fxmaps" to MatImportIssue.Replaced, "mask" to MatImportIssue.Output),
            issues,
        )
        val skipped = imported.notes.first { it.issue == MatImportIssue.Skipped }
        assertEquals("strange_machine", imported.graph().nodes.first { it.id == skipped.nodeId }.name)
        assertEquals("unused", imported.node(MatGraphNodeKind.NestedGraph).name)
    }

    @Test
    fun aGraphThatContainsItselfEnds() {
        val imported = import {
            graph("loop") {
                output("basecolor", "baseColor", instance("loop", 1))
            }
        }
        assertEquals(MatImportIssue.Replaced, imported.notes.first { it.name == "loop" }.issue)
    }

    /** Every step multiplies what the one before contains. */
    @Test
    fun graphsInGraphsCannotGrowWithoutEnd() {
        val imported = import {
            for (level in 0 until 12) {
                graph("g$level") {
                    repeat(8) { output("o$it", null, if (level == 11) filter("uniform") else instance("g${level + 1}", 1)) }
                }
            }
        }
        fun count(graph: DittoMatGraphData?): Int = graph?.nodes.orEmpty().sumOf { 1 + count(it.graph) }
        assertTrue(count(imported.graph()) < 20_000, "${count(imported.graph())} nodes")
    }

    @Test
    fun otherFilesAreRefused() {
        val entity = """<?xml version="1.0"?><!DOCTYPE package [<!ENTITY a "aaaa">]><package><content/></package>"""
        for (text in listOf("", "SBSAR", "<html></html>", "<package><content>", "<package><content/></package>", entity)) {
            assertFailsWith<InvalidSbsFile>(text) { importSbs(text, "Test") }
        }
    }
}
