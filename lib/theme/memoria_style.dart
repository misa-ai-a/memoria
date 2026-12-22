// Part of the Aves-based gallery fork.
//
// Three complete looks, switchable inside the app: Editorial light, Deep glass
// dark and Compact pro. A style is a layer over the theme plus the component
// treatment every screen shares, so a screen does not have to know which style
// is on - it asks the spec and draws.

import 'package:aves/theme/memoria_appearance.dart';
import 'package:aves/theme/memoria_tokens.dart';
import 'package:material_ui/material_ui.dart';

enum MStyle { editorial, glass, compact }

extension MStyleInfo on MStyle {
  String get label => switch (this) {
        MStyle.editorial => 'Editorial',
        MStyle.glass => 'Glass',
        MStyle.compact => 'Compact',
      };

  String get blurb => switch (this) {
        MStyle.editorial => 'Warm paper, big headings, one tint per section',
        MStyle.glass => 'Dark glass, depth, the accent used as light',
        MStyle.compact => 'Dense rows, hairlines, one accent',
      };
}

/// Everything a component needs to draw itself in the current style.
class MStyleSpec {
  final MStyle style;
  final Brightness brightness;
  final Color accent;
  final bool amoled;

  const MStyleSpec({
    required this.style,
    required this.brightness,
    required this.accent,
    required this.amoled,
  });

  static MStyleSpec of(BuildContext context) => MStyleSpec(
        style: MAppearanceSettings.instance.style,
        brightness: resolvedBrightness(context),
        accent: MAppearanceSettings.instance.accent,
        amoled: MAppearanceSettings.instance.amoled,
      );

  /// The brightness the app is actually rendering at. Reading
  /// `Theme.of(context).brightness` was not enough: inside the settings routes
  /// it came back light while the app itself was dark, so a page styled from it
  /// stayed light in a dark app.
  static Brightness resolvedBrightness(BuildContext context) => switch (MAppearanceSettings.instance.themeMode) {
        ThemeMode.dark => Brightness.dark,
        ThemeMode.light => Brightness.light,
        ThemeMode.system => MediaQuery.platformBrightnessOf(context),
      };

  bool get dark => brightness == Brightness.dark;

  /// Page behind everything.
  Color get page => switch (style) {
        MStyle.editorial => dark ? const Color(0xFF121214) : const Color(0xFFFBF9F5),
        // Glass has a light palette too: the same pane, lit instead of shaded.
        MStyle.glass => dark ? (amoled ? Colors.black : const Color(0xFF0A0A0D)) : const Color(0xFFEFF1F6),
        MStyle.compact => dark ? (amoled ? Colors.black : const Color(0xFF141417)) : const Color(0xFFF7F7F9),
      };

  /// Fill of a card or group.
  Color get card => switch (style) {
        MStyle.editorial => dark ? const Color(0xFF1B1B1F) : Colors.white,
        MStyle.glass => dark
            ? Colors.white.withValues(alpha: amoled ? 0.05 : 0.07)
            : Colors.white.withValues(alpha: 0.78),
        MStyle.compact => dark ? const Color(0xFF1B1B1F) : Colors.white,
      };

  Color? get cardBorder => switch (style) {
        MStyle.editorial => null,
        MStyle.glass => dark ? Colors.white.withValues(alpha: 0.10) : Colors.black.withValues(alpha: 0.07),
        MStyle.compact => (dark ? const Color(0xFF2A2A31) : const Color(0xFFE6E6EC)),
      };

  double get cardRadius => switch (style) {
        MStyle.editorial => 22,
        MStyle.glass => 28,
        MStyle.compact => 12,
      };

  List<BoxShadow> get cardShadow => switch (style) {
        // Paper: almost no shadow, the whitespace does the work.
        MStyle.editorial => const [
            BoxShadow(color: Color(0x0A000000), blurRadius: 18, offset: Offset(0, 6)),
          ],
        // Glass: real depth under a translucent pane, and a lit top edge.
        MStyle.glass => [
            BoxShadow(color: Colors.black.withValues(alpha: dark ? 0.45 : 0.12), blurRadius: 28, offset: const Offset(0, 12)),
            BoxShadow(color: accent.withValues(alpha: dark ? 0.06 : 0.04), blurRadius: 40, spreadRadius: -8),
          ],
        MStyle.compact => const [],
      };

  /// Vertical padding inside a list row.
  double get rowPadV => switch (style) {
        MStyle.editorial => 18,
        MStyle.glass => 16,
        MStyle.compact => 9,
      };

  /// Space between groups.
  double get groupGap => switch (style) {
        MStyle.editorial => 22,
        MStyle.glass => 14,
        MStyle.compact => 6,
      };

  /// Editorial puts section labels outside the card; the others keep the label
  /// in the row.
  bool get labelOutside => style == MStyle.editorial;

  /// Colour of text that sits on the page itself, not on a card. Glass draws its
  /// own page colour in both palettes, so page text has to follow that page, not
  /// the app scheme: light text on the dark pane, ink on the lit one.
  Color? get onPageText => style == MStyle.glass ? (dark ? Colors.white : const Color(0xFF15161B)) : null;

  /// A bubble behind a leading icon: editorial and glass use a soft tinted one,
  /// compact uses none at all.
  bool get bubbleLeading => style != MStyle.compact;

  bool get glassy => style == MStyle.glass;

  /// Section tint. Editorial gives each category its own quiet tint, chosen by
  /// the section key so a category keeps its colour between visits; the other
  /// two styles use one accent, because they are built on a single accent.
  Color tintFor(String key) {
    if (style != MStyle.editorial) return accent;
    const tints = [
      Color(0xFF7C6BD6),
      Color(0xFF2F8F83),
      Color(0xFFC2724A),
      Color(0xFF4C7DF0),
      Color(0xFFB0553F),
      Color(0xFF3F7A4C),
      Color(0xFF8C5AA8),
      Color(0xFF5B6B7C),
    ];
    final h = key.codeUnits.fold<int>(7, (a, b) => (a * 31 + b) & 0x7fffffff);
    return tints[h % tints.length];
  }

  TextStyle labelStyle(BuildContext context) {
    final base = Theme.of(context).textTheme.labelMedium ?? const TextStyle(fontSize: 12);
    return switch (style) {
      MStyle.editorial => base.copyWith(
          fontSize: 12.5,
          fontWeight: FontWeight.w700,
          letterSpacing: 1.1,
          color: Theme.of(context).colorScheme.onSurfaceVariant,
        ),
      MStyle.glass => base.copyWith(
          fontSize: 12,
          fontWeight: FontWeight.w600,
          letterSpacing: 0.6,
          color: dark ? Colors.white.withValues(alpha: 0.66) : Colors.black.withValues(alpha: 0.58),
        ),
      MStyle.compact => base.copyWith(
          fontSize: 11,
          fontWeight: FontWeight.w600,
          letterSpacing: 0.2,
          color: Theme.of(context).colorScheme.onSurfaceVariant,
        ),
    };
  }
}

/// Applies a style on top of the app's own theme. The Aves theme carries the
/// extensions the rest of the app reads, so it stays the base and only the
/// surface, shapes and type are replaced.
abstract final class MStyles {
  static ThemeData apply(ThemeData base, {required MStyle style, required Brightness brightness}) {
    final spec = MStyleSpec(
      style: style,
      brightness: brightness,
      accent: MAppearanceSettings.instance.accent,
      amoled: MAppearanceSettings.instance.amoled,
    );
    // Glass draws its own page colour, so its scheme has to be built at the
    // palette's brightness rather than the app's: a dark scheme over a lit pane
    // leaves dark-on-dark text, and a light scheme over the dark pane leaves
    // light-on-light text.
    final glass = style == MStyle.glass;
    final glassDark = brightness == Brightness.dark;
    final sourceScheme = glass ? ColorScheme.fromSeed(seedColor: base.colorScheme.primary, brightness: brightness) : base.colorScheme;
    final sourceText = glass
        ? base.textTheme.apply(
            bodyColor: glassDark ? Colors.white : const Color(0xFF15161B),
            displayColor: glassDark ? Colors.white : const Color(0xFF15161B),
          )
        : base.textTheme;
    final scheme = sourceScheme.copyWith(
      surface: spec.page,
      surfaceContainerLowest: spec.page,
      surfaceContainerLow: spec.card,
      surfaceContainer: spec.card,
      surfaceContainerHigh: spec.style == MStyle.compact ? spec.card : spec.card,
      surfaceContainerHighest: spec.style == MStyle.compact ? spec.page : spec.card,
      outlineVariant: spec.style == MStyle.compact
          ? (brightness == Brightness.dark ? const Color(0xFF2C2C33) : const Color(0xFFE3E3E9))
          : (brightness == Brightness.dark ? const Color(0xFF34343E) : const Color(0xFFE2E0EC)),
    );
    final text = sourceText.copyWith(
      displaySmall: switch (style) {
        MStyle.editorial => const TextStyle(fontSize: 34, height: 1.1, fontWeight: FontWeight.w800, letterSpacing: -1.0),
        MStyle.glass => const TextStyle(fontSize: 28, height: 1.15, fontWeight: FontWeight.w700, letterSpacing: -0.5),
        MStyle.compact => const TextStyle(fontSize: 22, height: 1.2, fontWeight: FontWeight.w700, letterSpacing: -0.2),
      },
      titleLarge: switch (style) {
        MStyle.editorial => const TextStyle(fontSize: 30, height: 1.12, fontWeight: FontWeight.w800, letterSpacing: -0.9),
        MStyle.glass => const TextStyle(fontSize: 22, height: 1.2, fontWeight: FontWeight.w600, letterSpacing: -0.2),
        MStyle.compact => const TextStyle(fontSize: 18, height: 1.2, fontWeight: FontWeight.w700, letterSpacing: -0.2),
      },
      titleMedium: switch (style) {
        MStyle.editorial => const TextStyle(fontSize: 17.5, height: 1.25, fontWeight: FontWeight.w700, letterSpacing: -0.2),
        MStyle.glass => const TextStyle(fontSize: 16.5, height: 1.25, fontWeight: FontWeight.w600),
        MStyle.compact => const TextStyle(fontSize: 15, height: 1.25, fontWeight: FontWeight.w600),
      },
      bodySmall: switch (style) {
        MStyle.editorial => const TextStyle(fontSize: 13, height: 1.35, fontWeight: FontWeight.w400),
        MStyle.glass => const TextStyle(fontSize: 12.5, height: 1.35, fontWeight: FontWeight.w400),
        MStyle.compact => const TextStyle(fontSize: 12, height: 1.3, fontWeight: FontWeight.w400),
      },
    );
    return base.copyWith(
      brightness: brightness,
      colorScheme: scheme,
      scaffoldBackgroundColor: spec.page,
      textTheme: text,
      cardTheme: CardThemeData(
        elevation: 0,
        margin: EdgeInsets.zero,
        color: spec.card,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(spec.cardRadius),
          side: spec.cardBorder != null ? BorderSide(color: spec.cardBorder!, width: 1) : BorderSide.none,
        ),
      ),
      appBarTheme: base.appBarTheme.copyWith(
        backgroundColor: spec.page,
        surfaceTintColor: Colors.transparent,
        elevation: 0,
        titleTextStyle: text.titleLarge?.copyWith(color: spec.onPageText ?? scheme.onSurface),
      ),
      dividerTheme: DividerThemeData(
        color: scheme.outlineVariant.withValues(alpha: style == MStyle.compact ? 0.9 : 0.35),
        thickness: 1,
        space: 1,
      ),
      iconTheme: base.iconTheme.copyWith(
        size: style == MStyle.compact ? 18 : 22,
        color: spec.onPageText?.withValues(alpha: 0.8) ?? scheme.onSurfaceVariant,
      ),
    );
  }
}
