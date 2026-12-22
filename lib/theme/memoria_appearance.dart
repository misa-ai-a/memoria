// Part of the Aves-based gallery fork.
//
// The Appearance settings: light, auto or dark, an AMOLED switch for true
// black, and an accent picked from a palette. Everything is persisted and every
// rebuilt screen reads its colours from the scheme this produces, so switching
// re-themes the app instead of repainting one screen.

import 'package:aves/theme/memoria_tokens.dart';
import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';

class MAppearanceSettings extends ChangeNotifier {
  static final MAppearanceSettings instance = MAppearanceSettings._();

  MAppearanceSettings._();

  static const _kMode = 'memoria.appearance.mode';
  static const _kAmoled = 'memoria.appearance.amoled';
  static const _kAccent = 'memoria.appearance.accent';

  MAppearance _mode = MAppearance.auto;
  bool _amoled = false;
  String _accentName = MAccents.defaultName;

  MAppearance get mode => _mode;
  bool get amoled => _amoled;
  String get accentName => _accentName;
  Color get accent => MAccents.palette[_accentName] ?? MAccents.palette[MAccents.defaultName]!;

  ThemeData themeFor(Brightness platformBrightness) => MTheme.build(
        appearance: _mode,
        platformBrightness: platformBrightness,
        accent: accent,
        amoled: _amoled,
      );

  Future<void> load() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      final mode = prefs.getString(_kMode);
      if (mode != null) {
        _mode = MAppearance.values.firstWhere((v) => v.name == mode, orElse: () => _mode);
      }
      _amoled = prefs.getBool(_kAmoled) ?? _amoled;
      _accentName = prefs.getString(_kAccent) ?? _accentName;
    } catch (_) {
      // Defaults stand if preferences are unavailable.
    }
    notifyListeners();
  }

  Future<void> setMode(MAppearance value) async {
    _mode = value;
    notifyListeners();
    await _persist();
  }

  Future<void> setAmoled(bool value) async {
    _amoled = value;
    notifyListeners();
    await _persist();
  }

  Future<void> setAccent(String name) async {
    _accentName = name;
    notifyListeners();
    await _persist();
  }

  Future<void> _persist() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      await prefs.setString(_kMode, _mode.name);
      await prefs.setBool(_kAmoled, _amoled);
      await prefs.setString(_kAccent, _accentName);
    } catch (_) {
      // Best effort.
    }
  }
}
