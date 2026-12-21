// Part of the Aves-based gallery fork.
//
// The performance profile behind Settings. One codebase, three speeds: the
// profile scales motion, thumbnail quality and cache size, and the default is
// read from the device rather than assumed. Nothing branches into a second
// implementation - a screen asks this object how long an animation may take and
// how sharp a thumbnail should be.

import 'package:flutter/foundation.dart';
import 'package:shared_preferences/shared_preferences.dart';

enum MPerfProfile { high, balanced, low }

enum MThumbQuality { high, medium, low }

class MPerformance extends ChangeNotifier {
  static final MPerformance instance = MPerformance._();

  MPerformance._();

  static const _kProfile = 'memoria.performance.profile';
  static const _kAnimations = 'memoria.performance.animations';
  static const _kThumbQuality = 'memoria.performance.thumbQuality';
  static const _kCacheMb = 'memoria.performance.cacheMb';

  MPerfProfile _profile = MPerfProfile.balanced;
  bool _animations = true;
  MThumbQuality _thumbQuality = MThumbQuality.high;
  int _cacheMb = 256;
  bool _loaded = false;

  MPerfProfile get profile => _profile;
  bool get animations => _animations;
  MThumbQuality get thumbQuality => _thumbQuality;
  int get cacheMb => _cacheMb;
  bool get loaded => _loaded;

  /// A device with little memory starts at Low, a mid device at Balanced and a
  /// roomy one at High. The user can override it and the override wins.
  static MPerfProfile defaultForDevice({int? physicalRamMb, int? apiLevel}) {
    if (physicalRamMb == null) return MPerfProfile.balanced;
    if (physicalRamMb <= 3072) return MPerfProfile.low;
    if (physicalRamMb <= 6144) return MPerfProfile.balanced;
    return MPerfProfile.high;
  }

  /// How long an animation may take under the current profile. Low turns
  /// animation off entirely, which is what "minimal motion" has to mean.
  Duration motion(Duration full) {
    if (!_animations) return Duration.zero;
    switch (_profile) {
      case MPerfProfile.high:
        return full;
      case MPerfProfile.balanced:
        return Duration(milliseconds: (full.inMilliseconds * 0.75).round());
      case MPerfProfile.low:
        return Duration(milliseconds: (full.inMilliseconds * 0.35).round());
    }
  }

  double get thumbnailScale => switch (_profile) {
        MPerfProfile.high => 1.0,
        MPerfProfile.balanced => 0.85,
        MPerfProfile.low => 0.7,
      };

  Future<void> load() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      final stored = prefs.getString(_kProfile);
      if (stored != null) {
        _profile = MPerfProfile.values.firstWhere((v) => v.name == stored, orElse: () => _profile);
      }
      _animations = prefs.getBool(_kAnimations) ?? true;
      final quality = prefs.getString(_kThumbQuality);
      if (quality != null) {
        _thumbQuality = MThumbQuality.values.firstWhere((v) => v.name == quality, orElse: () => _thumbQuality);
      }
      _cacheMb = prefs.getInt(_kCacheMb) ?? _cacheMb;
    } catch (_) {
      // A device without usable preferences keeps the built-in defaults.
    }
    _loaded = true;
    notifyListeners();
  }

  Future<void> setProfile(MPerfProfile value) async {
    _profile = value;
    // The profile carries the other three settings with it, so picking Low
    // actually makes the app cheap instead of only changing a label.
    switch (value) {
      case MPerfProfile.high:
        _animations = true;
        _thumbQuality = MThumbQuality.high;
        _cacheMb = 512;
      case MPerfProfile.balanced:
        _animations = true;
        _thumbQuality = MThumbQuality.medium;
        _cacheMb = 256;
      case MPerfProfile.low:
        _animations = false;
        _thumbQuality = MThumbQuality.low;
        _cacheMb = 96;
    }
    notifyListeners();
    await _persist();
  }

  Future<void> setAnimations(bool value) async {
    _animations = value;
    notifyListeners();
    await _persist();
  }

  Future<void> setThumbQuality(MThumbQuality value) async {
    _thumbQuality = value;
    notifyListeners();
    await _persist();
  }

  Future<void> setCacheMb(int value) async {
    _cacheMb = value;
    notifyListeners();
    await _persist();
  }

  Future<void> _persist() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      await prefs.setString(_kProfile, _profile.name);
      await prefs.setBool(_kAnimations, _animations);
      await prefs.setString(_kThumbQuality, _thumbQuality.name);
      await prefs.setInt(_kCacheMb, _cacheMb);
    } catch (_) {
      // Persisting is best effort; the in-memory value still applies.
    }
  }
}
