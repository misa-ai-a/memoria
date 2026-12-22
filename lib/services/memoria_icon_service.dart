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

  static Future<void> setIcon(String key) async {
    try {
      await _channel.invokeMethod('set', {'name': key});
    } catch (e) {
      // A launcher icon is not worth failing a settings change over; the saved
      // choice is applied again on the next launch.
      debugPrint('failed to switch the launcher icon to "$key": $e');
    }
  }
}
