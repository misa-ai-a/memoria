// Part of the Aves-based gallery fork.
//
// Dart side of the in-app editor. Compression runs in the vendored Android code
// (EditorHandler.kt); upscaling runs through the ONNX runtime package.

import 'package:flutter/services.dart';

class EditorChannel {
  static const MethodChannel _channel = MethodChannel('deckers.thibault.aves/editor');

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

class EditorException implements Exception {
  final String code;
  final String message;

  const EditorException(this.code, this.message);

  @override
  String toString() => 'EditorException($code): $message';
}
