// Part of the Aves-based gallery fork.
//
// The photo editor's channel: one call takes every edit and returns the copy
// the native side saved.

import 'dart:typed_data';

import 'package:flutter/services.dart';

class PhotoEditResult {
  final String uri;
  final int width;
  final int height;

  const PhotoEditResult({required this.uri, required this.width, required this.height});
}

class PhotoEditorChannel {
  static const _channel = MethodChannel('deckers.thibault.aves/photoedit');

  /// Writes the drawings and text the editor rasterised, and returns the file
  /// the native pass will composite over the photo.
  static Future<String> writeOverlay(Uint8List png) async {
    final path = await _channel.invokeMethod<String>('writeOverlay', {'png': png});
    if (path == null || path.isEmpty) {
      throw const PhotoEditException('overlay-failed');
    }
    return path;
  }

  static Future<PhotoEditResult> apply({
    required String uri,
    required String name,
    int rotate = 0,
    bool flipH = false,
    bool flipV = false,
    double cropLeft = 0,
    double cropTop = 0,
    double cropRight = 1,
    double cropBottom = 1,
    double brightness = 0,
    double contrast = 0,
    double saturation = 0,
    double warmth = 0,
    int blur = 0,
    String? overlayPath,
  }) async {
    try {
      final raw = await _channel.invokeMapMethod<String, dynamic>('apply', {
        'uri': uri,
        'name': name,
        'rotate': rotate,
        'flipH': flipH,
        'flipV': flipV,
        'cropLeft': cropLeft,
        'cropTop': cropTop,
        'cropRight': cropRight,
        'cropBottom': cropBottom,
        'brightness': brightness,
        'contrast': contrast,
        'saturation': saturation,
        'warmth': warmth,
        'blur': blur,
        if (overlayPath != null) 'overlayPath': overlayPath,
      });
      if (raw == null) {
        throw const PhotoEditException('edit-failed');
      }
      return PhotoEditResult(
        uri: raw['uri'] as String? ?? '',
        width: (raw['width'] as num?)?.toInt() ?? 0,
        height: (raw['height'] as num?)?.toInt() ?? 0,
      );
    } on PlatformException catch (e) {
      throw PhotoEditException(e.message ?? e.code);
    } on MissingPluginException {
      throw const PhotoEditException('unavailable');
    }
  }
}

class PhotoEditException implements Exception {
  final String stage;

  const PhotoEditException(this.stage);

  String get plainReason {
    switch (stage) {
      case 'edit-memory':
        return 'This photo is too large for the phone to edit in one pass.';
      case 'edit-decode':
        return 'The photo could not be read.';
      case 'unavailable':
        return 'Editing is not available in this build.';
      default:
        return 'The edit did not save. Nothing was changed.';
    }
  }

  @override
  String toString() => stage;
}
