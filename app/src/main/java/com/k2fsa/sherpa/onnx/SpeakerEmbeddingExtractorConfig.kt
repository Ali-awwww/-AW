// Vendored from sherpa-onnx v2.0.4 (k2-fsa/sherpa-onnx,
// sherpa-onnx/kotlin-api/), Apache License 2.0.
// Only the speaker-embedding subset AW Player uses is kept;
// class/field names must stay exactly as upstream because the
// native JNI library resolves them by name. See
// assets/NOTICE-voiceprint.txt for model/library provenance.

package com.k2fsa.sherpa.onnx

data class SpeakerEmbeddingExtractorConfig(
    val model: String = "",
    var numThreads: Int = 1,
    var debug: Boolean = false,
    var provider: String = "cpu",
)
