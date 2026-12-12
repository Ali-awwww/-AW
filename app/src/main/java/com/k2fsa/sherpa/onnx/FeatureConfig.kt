// Vendored from sherpa-onnx v2.0.4 (k2-fsa/sherpa-onnx,
// sherpa-onnx/kotlin-api/), Apache License 2.0.
// Only the speaker-embedding subset AW Player uses is kept;
// class/field names must stay exactly as upstream because the
// native JNI library resolves them by name. See
// assets/NOTICE-voiceprint.txt for model/library provenance.

package com.k2fsa.sherpa.onnx

data class FeatureConfig(
    var sampleRate: Int = 16000,
    var featureDim: Int = 80,
    var dither: Float = 0.0f
)

fun getFeatureConfig(sampleRate: Int, featureDim: Int): FeatureConfig {
    return FeatureConfig(sampleRate = sampleRate, featureDim = featureDim)
}
