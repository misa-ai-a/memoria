import 'package:aves/services/common/channel.dart';
import 'package:aves/services/common/services.dart';
import 'package:aves_model/aves_model.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

class WallpaperService {
  static const _platform = AvesMethodChannel('deckers.thibault/aves/wallpaper');

  /// Sets the wallpaper and reports which screens the system actually holds it
  /// on. A bare true was a lie when the lock screen refused: the platform call
  /// succeeds and the lock keeps its old picture.
  static Future<Map<String, Object?>> set(Uint8List bytes, WallpaperTarget target, {String? uri}) async {
    final home = {WallpaperTarget.home, WallpaperTarget.homeLock}.contains(target);
    final lock = {WallpaperTarget.lock, WallpaperTarget.homeLock}.contains(target);
    try {
      final result = await _platform.invokeMethod<Map<Object?, Object?>>('setWallpaper', <String, Object?>{
        'bytes': bytes,
        'home': home,
        'lock': lock,
        'uri': uri,
      });
      // Ints are the screen results; strings are what the phone says about its own
      // lock screen (its theme, its wallpaper attribution), so the map holds both.
      final applied = <String, Object?>{};
      for (final entry in (result ?? const {}).entries) {
        final key = entry.key?.toString();
        final value = entry.value;
        if (key != null && (value is int || value is String)) applied[key] = value;
      }
      if (!applied.containsKey('homeOk') && !applied.containsKey('lockOk')) {
        // An older platform side answered with a plain true: fall back to what
        // was asked for, so the message still names the screens.
        if (home) applied['homeOk'] = 1;
        if (lock) applied['lockOk'] = 1;
      }
      return applied;
    } on PlatformException catch (e, stack) {
      if ({'notsupported', 'notallowed'}.any(e.code.endsWith)) {
        debugPrint('Unreported error with exception=$e');
      } else {
        await reportService.recordError(e, stack);
      }
    }
    return const {};
  }

  /// Hands the photo to the phone's own wallpaper app. Used when the lock screen
  /// cannot be set through the framework, which is the case on several OEM
  /// builds (Vivo/Funtouch among them) where FLAG_LOCK is silently ignored.
  /// Opens the screen where the lock-screen style is switched. There is no public
  /// intent for it, so the platform side tries the phone's own settings screens in
  /// turn and reports which one opened, rather than pretending it landed right.
  static Future<String> openLockStyleSettings() async {
    try {
      final result = await _platform.invokeMethod<String>('openLockStyleSettings');
      return result ?? '';
    } on PlatformException catch (e, stack) {
      await reportService.recordError(e, stack);
      return '';
    }
  }

  /// The bytes travel with the URI: the platform side writes them into the app's
  /// cache and shares that copy through the app's file provider when the
  /// original URI is one the crop activity cannot read.
  static Future<bool> openChooser(String uri, {Uint8List? bytes}) async {
    try {
      final opened = await _platform.invokeMethod<bool>('openWallpaperChooser', <String, Object?>{
        'uri': uri,
        'bytes': bytes,
      });
      return opened ?? false;
    } on PlatformException catch (e, stack) {
      await reportService.recordError(e, stack);
    }
    return false;
  }
}
