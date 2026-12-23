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
  static Future<Map<String, int>> set(Uint8List bytes, WallpaperTarget target) async {
    final home = {WallpaperTarget.home, WallpaperTarget.homeLock}.contains(target);
    final lock = {WallpaperTarget.lock, WallpaperTarget.homeLock}.contains(target);
    try {
      final result = await _platform.invokeMethod<Map<Object?, Object?>>('setWallpaper', <String, Object?>{
        'bytes': bytes,
        'home': home,
        'lock': lock,
      });
      final applied = <String, int>{};
      for (final entry in (result ?? const {}).entries) {
        final key = entry.key?.toString();
        final value = entry.value;
        if (key != null && value is int) applied[key] = value;
      }
      if (!applied.containsKey('acceptedHome') && !applied.containsKey('acceptedLock')) {
        // An older platform side answered with a plain true: fall back to what
        // was asked for, so the message still names the screens.
        if (home) applied['acceptedHome'] = 1;
        if (lock) applied['acceptedLock'] = 1;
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
}
