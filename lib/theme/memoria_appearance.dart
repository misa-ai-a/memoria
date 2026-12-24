// Part of the Aves-based gallery fork.
//
// The Appearance settings: light, auto or dark, an AMOLED switch for true
// black, and an accent picked from a palette. Everything is persisted and every
// rebuilt screen reads its colours from the scheme this produces, so switching
// re-themes the app instead of repainting one screen.

import 'package:aves/model/settings/settings.dart';
import 'package:aves/services/memoria_icon_service.dart';
import 'package:aves/theme/memoria_style.dart';
import 'package:aves/theme/memoria_tokens.dart';
import 'package:aves_model/aves_model.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

class MAppearanceSettings extends ChangeNotifier {
  static final MAppearanceSettings instance = MAppearanceSettings._();

  MAppearanceSettings._();

  static const _kMode = 'memoria.appearance.mode';
  static const _kAmoled = 'memoria.appearance.amoled';
  static const _kAccent = 'memoria.appearance.accent';
  static const _kStyle = 'memoria.appearance.style';
  static const _kIcon = 'memoria.appearance.icon';

  MAppearance _mode = MAppearance.auto;
  bool _amoled = false;
  String _accentName = MAccents.defaultName;
  MStyle _style = MStyle.editorial;
  // C, the four-tile mark, is the default the owner picked.
  String _iconKey = 'c';

  MAppearance get mode => _mode;
  bool get amoled => _amoled;
  String get accentName => _accentName;
  MStyle get style => _style;

  /// Which launcher icon is on: a, b, c or d.
  String get iconKey => _iconKey;
  Color get accent => MAccents.palette[_accentName] ?? MAccents.palette[MAccents.defaultName]!;

  ThemeMode get themeMode => switch (_mode) {
        MAppearance.light => ThemeMode.light,
        MAppearance.dark => ThemeMode.dark,
        MAppearance.auto => ThemeMode.system,
      };

  /// Hands the choice to the app's own theme setting, which the whole app
  /// already listens to. Without this the page would save a preference that
  /// nothing consumes, which is unfinished rather than shipped.
  void syncToAppSettings() {
    final brightness = switch (_mode) {
      MAppearance.light => AvesThemeBrightness.light,
      MAppearance.dark => _amoled ? AvesThemeBrightness.black : AvesThemeBrightness.dark,
      MAppearance.auto => _amoled ? AvesThemeBrightness.black : AvesThemeBrightness.system,
    };
    // Our palette is the accent, so the platform's dynamic colour must stand
    // down or it would override the swatch the user picked.
    if (settings.enableDynamicColor) settings.enableDynamicColor = false;
    if (settings.themeBrightness != brightness) settings.themeBrightness = brightness;
  }

  Future<void> load() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      final mode = prefs.getString(_kMode);
      if (mode != null) {
        _mode = MAppearance.values.firstWhere((v) => v.name == mode, orElse: () => _mode);
      }
      _amoled = prefs.getBool(_kAmoled) ?? _amoled;
      _accentName = prefs.getString(_kAccent) ?? _accentName;
      _iconKey = prefs.getString(_kIcon) ?? _iconKey;
      final style = prefs.getString(_kStyle);
      if (style != null) {
        _style = MStyle.values.firstWhere((v) => v.name == style, orElse: () => _style);
      }
    } catch (_) {
      // Defaults stand if preferences are unavailable.
    }
    syncToAppSettings();
    await MemoriaIconService.setIcon(_iconKey);
    notifyListeners();
  }

  Future<void> setMode(MAppearance value) async {
    _mode = value;
    syncToAppSettings();
    notifyListeners();
    await _persist();
  }

  Future<void> setAmoled(bool value) async {
    _amoled = value;
    syncToAppSettings();
    notifyListeners();
    await _persist();
  }

  Future<void> setAccent(String name) async {
    _accentName = name;
    syncToAppSettings();
    notifyListeners();
    await _persist();
  }

  /// The outline follows the system, not the tap: if the launcher did not take
  /// the new icon, the page goes back to the one that is really on, so it can
  /// never claim a switch that did not happen.
  Future<void> setIcon(String key) async {
    final applied = await MemoriaIconService.setIcon(key);
    _iconKey = applied ? key : (await MemoriaIconService.currentIcon() ?? _iconKey);
    notifyListeners();
    await _persist();
  }

  Future<void> setStyle(MStyle value) async {
    _style = value;
    notifyListeners();
    await _persist();
  }

  Future<void> _persist() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      await prefs.setString(_kMode, _mode.name);
      await prefs.setBool(_kAmoled, _amoled);
      await prefs.setString(_kAccent, _accentName);
      await prefs.setString(_kStyle, _style.name);
      await prefs.setString(_kIcon, _iconKey);
    } catch (_) {
      // Best effort.
    }
  }
}
