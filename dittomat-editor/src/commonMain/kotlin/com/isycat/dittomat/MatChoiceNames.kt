package com.isycat.dittomat

import com.isycat.dittomat.i18n.DittoMatStrings

internal fun MatBlendMode.label(): String = when (this) {
    MatBlendMode.Normal -> DittoMatStrings.matBlendNormal()
    MatBlendMode.Multiply -> DittoMatStrings.matBlendMultiply()
    MatBlendMode.Screen -> DittoMatStrings.matBlendScreen()
    MatBlendMode.Overlay -> DittoMatStrings.matBlendOverlay()
    MatBlendMode.SoftLight -> DittoMatStrings.matBlendSoftLight()
    MatBlendMode.Add -> DittoMatStrings.matBlendAdd()
    MatBlendMode.Max -> DittoMatStrings.matBlendMax()
    MatBlendMode.Min -> DittoMatStrings.matBlendMin()
}

internal fun MatMaskKind.label(): String = when (this) {
    MatMaskKind.None -> DittoMatStrings.matMaskNone()
    MatMaskKind.Curvature -> DittoMatStrings.matMaskCurvature()
    MatMaskKind.AmbientOcclusion -> DittoMatStrings.matMaskAmbientOcclusion()
    MatMaskKind.Noise -> DittoMatStrings.matMaskNoise()
    MatMaskKind.Gradient -> DittoMatStrings.matMaskGradient()
}

internal fun MatGeneratorKind.label(): String = when (this) {
    MatGeneratorKind.None -> DittoMatStrings.matPatternNone()
    MatGeneratorKind.Noise -> DittoMatStrings.matPatternNoise()
    MatGeneratorKind.Fbm -> DittoMatStrings.matPatternFbm()
    MatGeneratorKind.Voronoi -> DittoMatStrings.matPatternVoronoi()
    MatGeneratorKind.EdgeWear -> DittoMatStrings.matPatternEdgeWear()
    MatGeneratorKind.DirtCavity -> DittoMatStrings.matPatternDirtCavity()
    MatGeneratorKind.Stripes -> DittoMatStrings.matPatternStripes()
    MatGeneratorKind.Bricks -> DittoMatStrings.matPatternBricks()
    MatGeneratorKind.Checker -> DittoMatStrings.matPatternChecker()
}
