// Part of the Aves-based gallery fork.
//
// Dart side of the in-app editor. Both operations run in the vendored Android
// code (EditorHandler.kt): compression in a quality search, upscaling through
// ONNX Runtime with a downloaded model.

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

class EditorChannel {
  static const MethodChannel _channel = MethodChannel('deckers.thibault.aves/editor');

  static ValueChanged<double>? onUpscaleProgress;

  static bool _listening = false;

  static void _listen() {
    if (_listening) {
      return;
    }
    _listening = true;
    _channel.setMethodCallHandler((call) async {
      if (call.method == 'upscaleProgress') {
        final progress = call.arguments;
        if (progress is num) {
          onUpscaleProgress?.call(progress.toDouble());
        }
      }
      return null;
    });
  }

  /// Upscales [uri] with the ONNX model at [modelPath] and returns the saved PNG.
  static Future<UpscaleResult> upscale({
    required String uri,
    required String name,
    required String modelPath,
    required int scale,
    required int maxOutputPixels,
    ValueChanged<double>? onProgress,
  }) async {
    _listen();
    onUpscaleProgress = onProgress;
    try {
      final result = await _channel.invokeMapMethod<String, Object?>('upscale', {
        'uri': uri,
        'name': name,
        'modelPath': modelPath,
        'targetScale': scale,
        'maxOutputPixels': maxOutputPixels,
      });
      if (result == null) {
        throw const EditorException('upscale-failed', 'no result');
      }
      final outUri = result['uri'] as String?;
      if (outUri == null) {
        throw const EditorException('upscale-failed', 'no output uri');
      }
      return UpscaleResult(
        uri: outUri,
        path: result['path'] as String?,
        bytes: (result['bytes'] as num?)?.toInt() ?? 0,
        width: (result['width'] as num?)?.toInt() ?? 0,
        height: (result['height'] as num?)?.toInt() ?? 0,
        scale: (result['scale'] as num?)?.toInt() ?? scale,
        sourceWidth: (result['sourceWidth'] as num?)?.toInt() ?? 0,
        sourceHeight: (result['sourceHeight'] as num?)?.toInt() ?? 0,
        sourceSampled: result['sourceSampled'] == true,
      );
    } on PlatformException catch (e) {
      throw EditorException(e.code, e.message ?? 'upscaling failed');
    } finally {
      onUpscaleProgress = null;
    }
  }

  /// Bytes of a saved copy, so the before/after view can show it.
  ///
  /// The copy is written through MediaStore and the app may not hold a readable
  /// file at its path, so the path alone was not enough: the comparison read the
  /// path, found nothing and did nothing. This loads the copy by its URI through
  /// the gallery's own image pipeline. Returns null when it cannot be decoded.
  static Future<Uint8List?> preview({required String uri, int extent = 1600}) async {
    try {
      return await _channel.invokeMethod<Uint8List>('preview', {'uri': uri, 'extent': extent});
    } on PlatformException {
      return null;
    } on MissingPluginException {
      return null;
    }
  }

  /// Compresses [uri] and returns the saved file's URI.
  ///
  /// [maxBytes] is the size the user asked for; [name] seeds the output name.
  /// Throws [EditorException] when the source cannot be decoded or saved.
  static Future<CompressResult> compress({
    required String uri,
    required String name,
    required int maxBytes,
    String? mimeType,
    int rotationDegrees = 0,
    bool isFlipped = false,
  }) async {
    try {
      final result = await _channel.invokeMapMethod<String, Object?>('compress', {
        'uri': uri,
        'name': name,
        'maxBytes': maxBytes,
        // The Android side decodes through Glide and applies the EXIF
        // orientation itself, so it needs the source type and how the gallery
        // is displaying this photo.
        'mimeType': mimeType,
        'rotationDegrees': rotationDegrees,
        'isFlipped': isFlipped,
      });
      if (result == null) {
        throw const EditorException('compress-failed', 'no result');
      }
      final outUri = result['uri'] as String?;
      if (outUri == null) {
        throw const EditorException('compress-failed', 'no output uri');
      }
      return CompressResult(
        uri: outUri,
        path: result['path'] as String?,
        bytes: (result['bytes'] as num?)?.toInt() ?? 0,
        width: (result['width'] as num?)?.toInt() ?? 0,
        height: (result['height'] as num?)?.toInt() ?? 0,
        quality: (result['quality'] as num?)?.toInt() ?? 0,
        targetBytes: (result['targetBytes'] as num?)?.toInt() ?? maxBytes,
      );
    } on PlatformException catch (e) {
      throw EditorException(e.code, e.message ?? 'compression failed');
    }
  }

  /// What this device can hold for one upscale. The scale options are priced
  /// from this instead of from a number picked on a developer machine.
  static Future<EditorCapacity> capacity() async {
    try {
      final result = await _channel.invokeMapMethod<String, Object?>('capacity');
      return EditorCapacity(
        largeMemoryClassMb: (result?['largeMemoryClassMb'] as num?)?.toInt() ?? 256,
        totalMemMb: (result?['totalMemMb'] as num?)?.toInt() ?? 0,
        availMemMb: (result?['availMemMb'] as num?)?.toInt() ?? 0,
      );
    } on PlatformException {
      return const EditorCapacity(largeMemoryClassMb: 256, totalMemMb: 0, availMemMb: 0);
    }
  }
}

class EditorCapacity {
  final int largeMemoryClassMb;
  final int totalMemMb;

  /// Free memory at the moment the question was asked. Zero when the platform
  /// did not say.
  final int availMemMb;

  const EditorCapacity({required this.largeMemoryClassMb, required this.totalMemMb, this.availMemMb = 0});
}

class CompressResult {
  final String uri;
  final String? path;
  final int bytes;
  final int width;
  final int height;
  final int quality;
  /// The size this copy was asked to fit inside, so the panel can say whether
  /// the file it wrote is at or under it instead of leaving the claim open.
  final int targetBytes;

  const CompressResult({
    required this.uri,
    this.path,
    required this.bytes,
    required this.width,
    required this.height,
    required this.quality,
    this.targetBytes = 0,
  });
}

class UpscaleResult {
  final String uri;
  final String? path;
  final int bytes;
  final int width;
  final int height;
  final int scale;
  final int sourceWidth;
  final int sourceHeight;
  final bool sourceSampled;

  const UpscaleResult({
    required this.uri,
    this.path,
    required this.bytes,
    required this.width,
    required this.height,
    required this.scale,
    this.sourceWidth = 0,
    this.sourceHeight = 0,
    this.sourceSampled = false,
  });
}

class EditorException implements Exception {
  final String code;
  final String message;

  const EditorException(this.code, this.message);

  @override
  String toString() => 'EditorException($code): $message';
}
