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

  /// Trims [uri] between [startMs] and [endMs] and returns the saved copy.
  ///
  /// The streams are copied, not re-encoded, so the result is lossless and quick.
  static Future<TrimResult> trim({
    required String uri,
    required String name,
    required int startMs,
    required int endMs,
  }) async {
    try {
      final result = await _channel.invokeMapMethod<String, Object?>('trim', {
        'uri': uri,
        'name': name,
        'startMs': startMs,
        'endMs': endMs,
      });
      if (result == null) {
        throw const EditorException('trim-failed', 'no result');
      }
      final outUri = result['uri'] as String?;
      if (outUri == null) {
        throw const EditorException('trim-failed', 'no output uri');
      }
      return TrimResult(
        uri: outUri,
        bytes: (result['bytes'] as num?)?.toInt() ?? 0,
        startMs: (result['startMs'] as num?)?.toInt() ?? startMs,
        endMs: (result['endMs'] as num?)?.toInt() ?? endMs,
      );
    } on PlatformException catch (e) {
      throw EditorException(e.code, e.message ?? 'trim failed');
    }
  }
}

class TrimResult {
  final String uri;
  final int bytes;
  final int startMs;
  final int endMs;

  const TrimResult({
    required this.uri,
    required this.bytes,
    required this.startMs,
    required this.endMs,
  });

  int get durationMs => endMs - startMs;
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
