# Optional PaddleOCR engine

This Android API 26+ module adapts the official PaddleOCR Android PP-OCRv6 SDK. The core module remains API 23.

Supply an app-private model directory containing:
- det/inference.onnx
- rec/inference.onnx
- rec/inference.yml

No weights are bundled or downloaded automatically. Use only the official multilingual PP-OCRv6 Android package and record its exact source, release, SHA-256 values and model license before redistribution. The adapter accepts optional expected SHA-256 values through PaddleModelFiles.

Run recognition off the main thread. Calls on one engine instance are serialized. Cancellation cannot interrupt an ONNX inference already in progress; it is checked before and after the upstream inference pipeline.

Upstream source: PaddlePaddle/PaddleOCR commit 5cf92330404ea5860077b488557bdce2268e980e. Source files retain Apache-2.0 headers; see UPSTREAM_LICENSE_APACHE_2.0.
