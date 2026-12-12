# OCR protocol and adapter provenance

The Freedom OCR API and plugin runtime include code derived from or adapted from these upstream projects:

- **AutoJs6**: <https://github.com/SuperMonster003/AutoJs6>, inspected revision `b95b98b339c56ab12ba20b279d2b998eb6e2778c`.
- **AutoJs6 Paddle OCR PP-OCRv5 Plugin**: <https://github.com/SuperMonster003/AutoJs6-Plugin-Paddle-OCR-PP-OCRv5>, inspected revision `522b2d4183de8963a070ec0f7b0db655d18c84e6`.

The applicable upstream source is distributed under Mozilla Public License 2.0. This project retains the license in [MPL-2.0.txt](MPL-2.0.txt). This notice records provenance; it does not claim the derived code as original FRDM work.

## Current retained derived areas

- The `PluginInfo` Parcelable shape and Freedom v1 AIDL/Parcelable field and method ordering.
- Required Freedom v1 OCR capability keys, OCR service/engine lifecycle code and bounded file-descriptor image decoding, which remain derived/adapted source rather than a clean-room rewrite.
- The current source reuse and exact fixed-source comparison are recorded in [OCR-01-SOURCE-REUSE-RECORD.md](../tasks/main-ocr/OCR-01-SOURCE-REUSE-RECORD.md). The PaddleOCR inference sources have separate Apache-2.0 provenance below.

## Retired imported patterns

Earlier source-derived host patterns for dynamic plugin discovery/selection, management scans, idle unbinding and replaying a failed recognition request have been removed from the current implementation. They remain listed in historical source records as truthful provenance, not as active runtime features. No generic plugin marketplace or lifecycle framework remains.

## Freedom-specific identity and adaptations

- The Main protocol uses Freedom packages `com.freedom.ocr.api.common` and `com.freedom.ocr.api`, service action `com.freedom.ocr.action.RECOGNIZE`, and a new protocol-v1 descriptor. It is not Binder-compatible with the prior `org.autojs` descriptor; Main and its matching plugin must be used together.
- The separate plugin application ID is `com.freedom.ocr.plugin`. The wake action is `com.freedom.ocr.plugin.action.WAKE`, and IPC is protected by the `signature` permission `com.freedom.permission.BIND_OCR_PLUGIN`.
- The `paddle-ocr` category and engine/model identifiers remain technical capability identifiers. PaddleOCR and OpenCV retain their upstream attribution.
- Freedom-specific adaptations include its process/installation boundary, PP-OCRv6 Small catalog, model integrity checks, plugin-private model storage, runtime limits, and protection tests. The Main app and business features are not included in this plugin module. AutoJs6 is an upstream source reference, not a product collaborator or plugin author.

## Third-party components and distribution

- PaddleOCR Android SDK Kotlin sources are fetched from immutable commit `dab3fe35379033fdcb2d0e9572fac0b36c9a9ebf`; the build keeps the existing 20-file allowlist and packages that revision's Apache-2.0 license in the plugin APK.
- ONNX Runtime Android `1.21.1` and OpenCV Android `4.9.0` remain plugin-only dependencies.
- The pinned PP-OCRv6 Small detection and recognition model repositories report Apache-2.0 in their Hugging Face model metadata. The model revisions and SHA-256 values are pinned in the plugin catalog; model artifacts are packaged only in the plugin APK.
- Source and binary distributions must include applicable MPL-2.0 and Apache-2.0 license notices and comply with MPL source availability obligations for covered files and modifications.

## Candidate package notices

The Main APK and the independent OCR plugin APK each include the MPL-2.0 text and this provenance notice under `THIRD_PARTY_NOTICES/`. The OCR plugin also includes the pinned PaddleOCR Apache-2.0 license at `THIRD_PARTY_NOTICES/PaddleOCR-LICENSE.txt`. This packaging records applicable notices; it does not by itself establish public source availability for a future release.
