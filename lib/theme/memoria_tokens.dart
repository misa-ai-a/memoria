// Part of the Aves-based gallery fork.
//
// The app's own design tokens. Every rebuilt screen takes its spacing, radii,
// type and colour from here, so the Appearance settings (light, dark, AMOLED,
// accent) re-theme the whole app by swapping the scheme this file produces and
// nothing on a screen is hardcoded.

import 'package:flutter/material.dart';

/// One spacing scale, in logical pixels. Screens use these, never raw numbers.
abstract final class MSpace {
  static const double xxs = 4;
  static const double xs = 8;
  static const double s = 12;
  static const double m = 16;
  static const double l = 20;
  static const double xl = 24;
  static const double xxl = 32;
}

/// One radius scale. Cards and sheets are the only two shapes that matter.
abstract final class MRadius {
  static const double chip = 999;
  static const double tile = 16;
  static const double card = 24;
  static const double sheet = 28;
  static const double button = 14;
}

/// One icon size scale, so optical weight stays even across screens.
abstract final class MIconSize {
  static const double inline = 18;
  static const double standard = 22;
  static const double header = 24;
  static const double hero = 28;
}

/// The type scale. Sizes and weights only; colour comes from the scheme.
abstract final class MType {
  static const TextStyle display = TextStyle(fontSize: 30, height: 1.15, fontWeight: FontWeight.w700, letterSpacing: -0.6);
  static const TextStyle title = TextStyle(fontSize: 22, height: 1.2, fontWeight: FontWeight.w700, letterSpacing: -0.3);
  static const TextStyle headline = TextStyle(fontSize: 17, height: 1.25, fontWeight: FontWeight.w600, letterSpacing: -0.1);
  static const TextStyle body = TextStyle(fontSize: 14, height: 1.35, fontWeight: FontWeight.w500);
  static const TextStyle caption = TextStyle(fontSize: 12.5, height: 1.3, fontWeight: FontWeight.w500);
  static const TextStyle label = TextStyle(fontSize: 11.5, height: 1.2, fontWeight: FontWeight.w600, letterSpacing: 0.1);
}

enum MAppearance { light, auto, dark }

/// The accents the Appearance screen offers. Each one seeds both schemes, so a
/// switch re-themes cards, chips, pills and the scrubber together.
abstract final class MAccents {
  static const Map<String, Color> palette = {
    'Blue': Color(0xFF4C7DF0),
    'Violet': Color(0xFF7C5CFF),
    'Teal': Color(0xFF12A5A0),
    'Green': Color(0xFF3FA34D),
    'Amber': Color(0xFFE0A020),
    'Rose': Color(0xFFE0526E),
    'Slate': Color(0xFF5B6B7C),
  };

  static const String defaultName = 'Blue';
}

/// Builds the scheme for one appearance, accent and AMOLED choice.
///
/// Light is designed as its own surface (soft tinted cards on an off-white
/// page), not an inversion of dark. AMOLED only applies to dark: it drops the
/// surfaces to true black and keeps the accent for interactive states.
abstract final class MTheme {
  static ThemeData build({
    required MAppearance appearance,
    required Brightness platformBrightness,
    required Color accent,
    required bool amoled,
  }) {
    final dark = switch (appearance) {
      MAppearance.light => false,
      MAppearance.dark => true,
      MAppearance.auto => platformBrightness == Brightness.dark,
    };

    final scheme = dark ? _dark(accent, amoled) : _light(accent);
    return ThemeData(
      useMaterial3: true,
      brightness: scheme.brightness,
      colorScheme: scheme,
      scaffoldBackgroundColor: scheme.surface,
      splashFactory: InkSparkle.splashFactory,
      textTheme: const TextTheme(
        displaySmall: MType.display,
        titleLarge: MType.title,
        titleMedium: MType.headline,
        bodyMedium: MType.body,
        bodySmall: MType.caption,
        labelSmall: MType.label,
      ),
      cardTheme: CardThemeData(
        elevation: 0,
        margin: EdgeInsets.zero,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(MRadius.card)),
        color: scheme.surfaceContainer,
      ),
      chipTheme: ChipThemeData(
        shape: const StadiumBorder(),
        side: BorderSide.none,
        backgroundColor: scheme.surfaceContainerHigh,
        selectedColor: scheme.primary.withValues(alpha: 0.22),
        labelStyle: MType.caption.copyWith(color: scheme.onSurface),
      ),
      dividerTheme: DividerThemeData(color: scheme.outlineVariant.withValues(alpha: 0.35), thickness: 1, space: 1),
      iconTheme: IconThemeData(color: scheme.onSurfaceVariant, size: MIconSize.standard),
      appBarTheme: AppBarTheme(
        backgroundColor: scheme.surface,
        surfaceTintColor: Colors.transparent,
        elevation: 0,
        centerTitle: false,
        titleTextStyle: MType.title.copyWith(color: scheme.onSurface),
      ),
    );
  }

  static ColorScheme _light(Color accent) {
    final base = ColorScheme.fromSeed(seedColor: accent, brightness: Brightness.light);
    return base.copyWith(
      surface: const Color(0xFFFBFAFC),
      surfaceContainerLowest: Colors.white,
      surfaceContainerLow: const Color(0xFFF6F5F9),
      surfaceContainer: const Color(0xFFF1F0F6),
      surfaceContainerHigh: const Color(0xFFEAE8F1),
      surfaceContainerHighest: const Color(0xFFE2E0EC),
      onSurface: const Color(0xFF16151B),
      onSurfaceVariant: const Color(0xFF5F5C6B),
      outlineVariant: const Color(0xFFD9D6E2),
    );
  }

  static ColorScheme _dark(Color accent, bool amoled) {
    final base = ColorScheme.fromSeed(seedColor: accent, brightness: Brightness.dark);
    final surface = amoled ? Colors.black : const Color(0xFF101014);
    return base.copyWith(
      surface: surface,
      surfaceContainerLowest: amoled ? Colors.black : const Color(0xFF0B0B0F),
      surfaceContainerLow: amoled ? const Color(0xFF08080A) : const Color(0xFF15151A),
      surfaceContainer: amoled ? const Color(0xFF0C0C0F) : const Color(0xFF1A1A20),
      surfaceContainerHigh: amoled ? const Color(0xFF141418) : const Color(0xFF202027),
      surfaceContainerHighest: amoled ? const Color(0xFF1B1B20) : const Color(0xFF272730),
      onSurface: const Color(0xFFF3F1F7),
      onSurfaceVariant: const Color(0xFFA9A6B6),
      outlineVariant: const Color(0xFF32323C),
    );
  }
}
