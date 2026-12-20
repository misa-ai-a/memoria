# Bundled models

## realesrgan_x4v3.ort

- Purpose: on-device upscaling (x4), used by the editor.
- Size: 2,621,440 bytes.
- SHA-256: 8dbd9c316f436c6e1d35a11ed29dbea0ce8f5b5b3ef082c9358ec93603a0398b
  (matches the checksum ImageToolbox publishes for this file in
  feature/ai-tools/.../NeuralModel.kt).
- Model: Real-ESRGAN x4v3, by Xintao Wang, BSD-3-Clause
  (https://github.com/xinntao/Real-ESRGAN/blob/master/LICENSE).
- Obtained from the T8RIN/imagetoolbox-models HuggingFace repository
  (onnx/enhance/upscale/RealESRGAN-x4v3.ort), the same file ImageToolbox
  downloads at runtime.

The file is bundled so upscaling works with no network. The APK asset is the
master copy: deleting the model removes the working copy in app storage only,
and restoring copies it back from the APK.
