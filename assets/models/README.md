# Upscale models

Models are **not** bundled in the APK. The app downloads them on request from
the in-app model manager and verifies each download against the SHA-256 below.
Plain upscaling (high quality resampling) works with no model and no network.

## Catalogue entry: RealESRGAN x4v3

- Source: https://huggingface.co/T8RIN/imagetoolbox-models/resolve/main/onnx/enhance/upscale/RealESRGAN-x4v3.ort
  (the same file ImageToolbox downloads at runtime)
- Size: 2,621,440 bytes
- SHA-256: 8dbd9c316f436c6e1d35a11ed29dbea0ce8f5b5b3ef082c9358ec93603a0398b
- Model licence: BSD-3-Clause, Real-ESRGAN by Xintao Wang
  (https://github.com/xinntao/Real-ESRGAN/blob/master/LICENSE)
- Declared RAM floor: 3 GB

This directory intentionally holds no model binary. It is documentation for the
catalogue in `lib/services/upscale_model_manager.dart`.
