# PaddleOCR Android integration

Freedom OCR runs in the independent `:ocr-plugin` APK. The `:ocr-plugin-api` Android library contains only the Freedom v1 Binder contract and small Parcelable types. The Main APK does not package PaddleOCR SDK source, ONNX Runtime, OpenCV, or OCR model files.

## Plugin ownership and build

- `:ocr-plugin-api`: AIDL/Parcelable protocol, capability keys, and diagnostic wire format. It has no project-module or inference-runtime dependency and supports the Main app's API 23 minimum.
- `:ocr-plugin`: Android service, PaddleOCR runtime, model lifecycle, recovery, and plugin-private model storage. It uses ONNX Runtime Android `1.21.1`, OpenCV Android `4.9.0`, and Coroutines Android `1.9.0`.
- PP-OCRv6 Small detection/recognition ONNX files and recognition YAML are downloaded from immutable catalog revisions, verified by minimum size and SHA-256, and bundled in the plugin APK. First recognition does not fetch model files from the network.

## Upstream PaddleOCR source

The plugin build fetches the official PaddleOCR Android SDK Kotlin sources from immutable revision `dab3fe35379033fdcb2d0e9572fac0b36c9a9ebf`. The original 20-file allowlist is reduced to 14 generated files. Six source files from the same pinned revision (`util/ImageUtils.kt`, `util/BitmapUtils.kt`, `postprocess/QuadTextCrop.kt`, `postprocess/DBPostProcessor.kt`, `preprocess/DetPreprocessor.kt`, `preprocess/RecPreprocessor.kt`) are adapted locally for exception-safe native resource ownership; their generated entries are retired. Their original copyright and Apache-2.0 notices are retained. Existing local adaptations for plugin-private model paths, OpenCV loader diagnostics, and request-specific detection resize limits remain. The original resize algorithm, inference thresholds, model assets, cache behavior, and native session release behavior are retained. The revision's Apache-2.0 license is included in the plugin APK under `THIRD_PARTY_NOTICES`.

The ONNX models are pinned in `ocr-plugin/src/main/assets/ocr-model-catalog.json`. Both model repository records identify Apache-2.0 licensing. The build pins revisions and SHA-256 values, verifies cached artifacts, and fails on an integrity mismatch. Uncached model and SDK source downloads require network access; device inference with bundled models does not require a model-host connection.

See [the port provenance notice](AUTOJS6-PLUGIN-PORTING-NOTICE.md) for adapter provenance and distribution obligations.
