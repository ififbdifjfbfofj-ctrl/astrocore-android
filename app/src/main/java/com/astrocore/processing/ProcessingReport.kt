package com.astrocore.processing

import java.io.File

/** Writes a small, human-readable JSON provenance report without external libraries. */
internal fun writeProcessingReport(
    file: File,
    files: List<ProcessingFile>,
    metadata: List<DngMetadata>,
    alignments: List<FrameAlignment>,
    settings: ProcessingSettings,
    png: File,
    jpeg: File?,
    elapsedMillis: Long
) {
    require(files.size == metadata.size)
    val json = buildString {
        appendLine("{")
        appendLine("  \"format\": \"AstroCore processing report\",")
        appendLine("  \"version\": 1,")
        appendLine("  \"createdAtMillis\": ${System.currentTimeMillis()},")
        appendLine("  \"settings\": {")
        appendLine("    \"stackMode\": \"${settings.stackMode.name}\",")
        appendLine("    \"sigma\": ${settings.sigma},")
        appendLine("    \"tileSize\": ${settings.tileSize},")
        appendLine("    \"maxFrames\": ${settings.maxFrames},")
        appendLine("    \"maxPixelsPerFrame\": ${settings.maxPixelsPerFrame},")
        appendLine("    \"maxAnalysisDimension\": ${settings.maxAnalysisDimension},")
        appendLine("    \"maxJpegPixels\": ${settings.maxJpegPixels},")
        appendLine("    \"starThresholdSigma\": ${settings.starThresholdSigma},")
        appendLine("    \"maxRotationDegrees\": ${settings.maxRotationDegrees},")
        appendLine("    \"maxTranslationPixels\": ${settings.maxTranslationPixels},")
        appendLine("    \"alignmentTolerancePixels\": ${settings.alignmentTolerancePixels},")
        appendLine("    \"denoiseStrength\": ${settings.denoiseStrength},")
        appendLine("    \"denoiseEdgeThreshold\": ${settings.denoiseEdgeThreshold},")
        appendLine("    \"exposure\": ${settings.exposure},")
        appendLine("    \"gamma\": ${settings.gamma}")
        appendLine("  },")
        appendLine("  \"sources\": [")
        files.indices.forEach { index ->
            val source = files[index]
            val item = metadata[index]
            appendLine("    {")
            appendLine("      \"name\": ${jsonString(source.name)},")
            appendLine("      \"path\": ${jsonString(source.file.absolutePath)},")
            appendLine("      \"sizeBytes\": ${source.sizeBytes},")
            appendLine("      \"lastModifiedMillis\": ${source.lastModifiedMillis},")
            appendLine("      \"width\": ${item.width},")
            appendLine("      \"height\": ${item.height},")
            appendLine("      \"bitsPerSample\": ${item.bitsPerSample},")
            appendLine("      \"blackLevel\": ${jsonNumber(item.blackLevel)},")
            appendLine("      \"blackLevelPattern\": [${item.blackLevelPatternWidth}, ${item.blackLevelPatternHeight}],")
            appendLine("      \"blackLevels\": [${item.blackLevels.joinToString { jsonNumber(it) }}],")
            appendLine("      \"whiteLevel\": ${jsonNumber(item.whiteLevel)},")
            appendLine("      \"cfaPattern\": [${item.cfaPattern.joinToString()}],")
            appendLine("      \"cfaOrigin\": [${item.cfaOriginX}, ${item.cfaOriginY}],")
            appendLine("      \"orientation\": ${item.orientation},")
            appendLine("      \"exposureTimeNanos\": ${item.exposureTimeNanos ?: "null"},")
            appendLine("      \"iso\": ${item.iso ?: "null"},")
            appendLine("      \"dateTime\": ${jsonNullableString(item.dateTime)},")
            appendLine("      \"make\": ${jsonNullableString(item.make)},")
            appendLine("      \"model\": ${jsonNullableString(item.model)},")
            appendLine("      \"whiteBalance\": [${item.whiteBalance.joinToString { jsonNumber(it) }}]")
            append(if (index == files.lastIndex) "    }\n" else "    },\n")
        }
        appendLine("  ],")
        appendLine("  \"alignments\": [")
        alignments.forEachIndexed { index, alignment ->
            appendLine("    {")
            appendLine("      \"frameName\": ${jsonString(alignment.frameName)},")
            appendLine("      \"starCount\": ${alignment.starCount},")
            appendLine("      \"inlierCount\": ${alignment.inlierCount},")
            appendLine("      \"residualPixels\": ${jsonNumber(alignment.residualPixels)},")
            appendLine("      \"translationX\": ${jsonNumber(alignment.translationX)},")
            appendLine("      \"translationY\": ${jsonNumber(alignment.translationY)},")
            appendLine("      \"rotationDegrees\": ${jsonNumber(alignment.rotationDegrees)}")
            append(if (index == alignments.lastIndex) "    }\n" else "    },\n")
        }
        appendLine("  ],")
        appendLine("  \"output\": {")
        appendLine("    \"png\": ${jsonString(png.absolutePath)},")
        appendLine("    \"jpeg\": ${jsonNullableString(jpeg?.absolutePath)},")
        appendLine("    \"frameCount\": ${files.size},")
        appendLine("    \"elapsedMillis\": $elapsedMillis")
        appendLine("  }")
        appendLine("}")
    }
    file.writeText(json, Charsets.UTF_8)
}

private fun jsonNullableString(value: String?): String =
    value?.let(::jsonString) ?: "null"

private fun jsonNumber(value: Float): String =
    if (value.isFinite()) value.toString() else "null"

private fun jsonString(value: String): String = buildString {
    append('"')
    for (character in value) {
        when (character) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (character.code < 0x20) {
                append("\\u")
                append(character.code.toString(16).padStart(4, '0'))
            } else {
                append(character)
            }
        }
    }
    append('"')
}
