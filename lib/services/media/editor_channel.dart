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
    ValueChanged<double>? onProgress,
  }) async {
    _listen();
    onUpscaleProgress = onProgress;
    try {
      final result = await _channel.invokeMapMethod<String, Object?>('upscale', {
        'uri': uri,
        'name': name,
        'modelPath': modelPath,
        'scale': scale,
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
        bytes: (result['bytes'] as num?)?.toInt() ?? 0,
        width: (result['width'] as num?)?.toInt() ?? 0,
        height: (result['height'] as num?)?.toInt() ?? 0,
        scale: (result['scale'] as num?)?.toInt() ?? scale,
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
  }) async {
    try {
      final result = await _channel.invokeMapMethod<String, Object?>('compress', {
        'uri': uri,
        'name': name,
        'maxBytes': maxBytes,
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
        bytes: (result['bytes'] as num?)?.toInt() ?? 0,
        width: (result['width'] as num?)?.toInt() ?? 0,
        height: (result['height'] as num?)?.toInt() ?? 0,
        quality: (result['quality'] as num?)?.toInt() ?? 0,
      );
    } on PlatformException catch (e) {
      throw EditorException(e.code, e.message ?? 'compression failed');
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

class CompressResult {
  final String uri;
  final int bytes;
  final int width;
  final int height;
  final int quality;

  const CompressResult({
    required this.uri,
    required this.bytes,
    required this.width,
    required this.height,
    required this.quality,
  });
}

class UpscaleResult {
  final String uri;
  final int bytes;
  final int width;
  final int height;
  final int scale;

  const UpscaleResult({
    required this.uri,
    required this.bytes,
    required this.width,
    required this.height,
    required this.scale,
  });
}

class EditorException implements Exception {
  final String code;
  final String message;

  const EditorException(this.code, this.message);

  @override
  String toString() => 'EditorException($code): $message';
}
