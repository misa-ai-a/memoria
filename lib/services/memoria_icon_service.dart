import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

/// Applies the chosen launcher icon.
///
/// Android cannot change an app's launcher icon directly, so the app ships one
/// activity-alias per icon and this switches which alias is enabled. The choice
/// is persisted by the system, so it survives restarts and updates. Some
/// launchers (Funtouch among them) cache the drawer icon and redraw only when
/// they refresh; nothing here can force that.
abstract final class MemoriaIconService {
  static const _channel = MethodChannel('deckers.thibault/icon_alias');

  /// Returns whether the system took the choice. It used to swallow the error,
  /// so the page showed the new icon while the launcher kept the old one.
  static Future<bool> setIcon(String key) async {
    try {
      final applied = await _channel.invokeMethod<bool>('set', {'name': key});
      return applied ?? false;
    } catch (e) {
      debugPrint('failed to switch the launcher icon to "$key": $e');
      return false;
    }
  }

  /// The icon the system says is on, or null when it cannot say.
  static Future<String?> currentIcon() async {
    try {
      return await _channel.invokeMethod<String>('current');
    } catch (e) {
      debugPrint('could not read the launcher icon: $e');
      return null;
    }
  }
}
