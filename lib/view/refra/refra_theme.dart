// Part of the Aves-based gallery fork.
//
// ReFra's visual language, ported to Flutter.
//
// Design replicated from ReFra (https://github.com/IacobIonut01/ReFra),
// Copyright (c) 2023-2026 IacobIacob01, Apache-2.0. The values below come from
// its theme package: ThemeSeeds, Color, Shape, Spacing and GalleryChrome.
// We rebuild its design in Flutter; none of its Kotlin is copied.

import 'package:flutter/material.dart';

/// ReFra's seed colours. `system` follows the platform accent, `neutral` is the
/// monochrome option; the concrete light/dark palettes are Material 3 baseline
/// derived from the blue seed below.
class RefraSeeds {
  static const String system = 'system';
  static const String neutral = 'neutral';
  static const String blue = 'blue';

  static const Color blueSeed = Color(0xFF005EB1);
  static const Color neutralSeed = Color(0xFF757779);
}

/// Spacing roles, from ReFra's `Spacing` object.
class RefraSpacing {
  static const double hairline = 1;
  static const double extraSmall = 4;
  static const double small = 8;
  static const double medium = 16;
  static const double large = 24;
  static const double extraLarge = 32;
  static const double screenHorizontal = 16;
  static const double contentHorizontal = 24;
}

/// Corner radii, from ReFra's `Shapes`.
class RefraRadii {
  static const double extraSmall = 4;
  static const double small = 8;
  static const double medium = 12;
  static const double large = 16;
  static const double extraLarge = 28;
}

/// Chrome geometry, from ReFra's `GalleryChrome`.
class RefraChrome {
  static const double toolbarButtonSize = 48;
  static const double toolbarVerticalPadding = 8;
  static const double toolbarCornerRadius = 28;
  static const double dockMaxWidth = 336;
  static const double dockGap = 16;
  static const double dockIndicatorWidth = 52;
  static const double dockIndicatorHeight = 32;
  static const double indicatorCornerRadius = 12;
  static const double paneGap = 12;
  static const double paneCornerRadius = 28;
  static const double actionSegmentSize = 56;
  static const double actionSegmentGap = 1;
  static const double actionSegmentInnerRadius = 4;
  static const double actionGroupCornerRadius = 32;
}

class RefraTheme {
  /// Builds the app theme. [dark] follows the system setting unless overridden.
  static ThemeData theme({required Brightness brightness, String seed = RefraSeeds.system}) {
    final seedColor = switch (seed) {
      RefraSeeds.neutral => RefraSeeds.neutralSeed,
      _ => RefraSeeds.blueSeed,
    };
    final scheme = ColorScheme.fromSeed(seedColor: seedColor, brightness: brightness);
    return ThemeData(
      useMaterial3: true,
      colorScheme: scheme,
      scaffoldBackgroundColor: scheme.surfaceContainerLowest,
      appBarTheme: AppBarTheme(
        backgroundColor: scheme.surfaceContainerLowest,
        foregroundColor: scheme.onSurface,
        elevation: 0,
        scrolledUnderElevation: 0,
        centerTitle: false,
        titleTextStyle: TextStyle(
          fontSize: 22,
          fontWeight: FontWeight.w500,
          color: scheme.onSurface,
          fontFamily: 'Roboto',
        ),
      ),
      cardTheme: CardThemeData(
        elevation: 0,
        color: scheme.surfaceContainer,
        margin: EdgeInsets.zero,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(RefraRadii.large),
        ),
      ),
      listTileTheme: ListTileThemeData(
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(RefraRadii.medium),
        ),
        contentPadding: const EdgeInsets.symmetric(
          horizontal: RefraSpacing.medium,
          vertical: RefraSpacing.small,
        ),
      ),
      filledButtonTheme: FilledButtonThemeData(
        style: FilledButton.styleFrom(
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(RefraRadii.extraLarge),
          ),
          padding: const EdgeInsets.symmetric(
            horizontal: RefraSpacing.large,
            vertical: RefraSpacing.small + 4,
          ),
        ),
      ),
      textButtonTheme: TextButtonThemeData(
        style: TextButton.styleFrom(
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(RefraRadii.extraLarge),
          ),
        ),
      ),
      dialogTheme: DialogThemeData(
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(RefraRadii.extraLarge),
        ),
      ),
      snackBarTheme: SnackBarThemeData(
        behavior: SnackBarBehavior.floating,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(RefraRadii.medium),
        ),
      ),
      dividerTheme: DividerThemeData(
        thickness: RefraSpacing.hairline,
        color: scheme.outlineVariant,
        space: RefraSpacing.hairline,
      ),
    );
  }
}

/// A titled group of settings rows, the shape ReFra uses on every settings page:
/// rows joined into one card whose corners round only on the outside, under a
/// small primary-coloured section label.
class RefraSection extends StatelessWidget {
  final String title;
  final List<Widget> children;
  final EdgeInsets padding;

  const RefraSection({
    super.key,
    required this.title,
    required this.children,
    this.padding = const EdgeInsets.symmetric(horizontal: RefraSpacing.screenHorizontal),
  });

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final count = children.length;
    return Padding(
      padding: padding.copyWith(bottom: RefraSpacing.medium),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Padding(
            padding: const EdgeInsets.only(
              left: RefraSpacing.extraSmall,
              bottom: RefraSpacing.small,
            ),
            child: Text(
              title,
              style: theme.textTheme.labelLarge?.copyWith(
                color: theme.colorScheme.primary,
                fontWeight: FontWeight.w600,
                letterSpacing: 0.5,
              ),
            ),
          ),
          Column(
            children: [
              for (var i = 0; i < count; i++) ...[
                // ReFra joins rows with a hairline of the page colour, not a divider.
                if (i > 0)
                  SizedBox(
                    height: RefraSpacing.hairline,
                    child: ColoredBox(color: theme.colorScheme.surfaceContainerLowest),
                  ),
                ClipRRect(
                  borderRadius: BorderRadius.vertical(
                    top: Radius.circular(i == 0 ? RefraRadii.extraLarge : 0),
                    bottom: Radius.circular(i == count - 1 ? RefraRadii.extraLarge : 0),
                  ),
                  child: Material(
                    color: theme.colorScheme.surfaceContainer,
                    child: children[i],
                  ),
                ),
              ],
            ],
          ),
        ],
      ),
    );
  }
}

/// One row inside a [RefraSection]: a rounded icon tile, a title, an optional
/// summary and a trailing control. Mirrors ReFra's SettingsItem.
class RefraRow extends StatelessWidget {
  final IconData icon;
  final String title;
  final String? summary;
  final Widget? trailing;
  final VoidCallback? onTap;

  const RefraRow({
    super.key,
    required this.icon,
    required this.title,
    this.summary,
    this.trailing,
    this.onTap,
  });

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return InkWell(
      onTap: onTap,
      child: Padding(
        padding: const EdgeInsets.symmetric(
          horizontal: RefraSpacing.medium,
          vertical: RefraSpacing.small + 4,
        ),
        child: Row(
          children: [
            Container(
              width: 48,
              height: 48,
              decoration: BoxDecoration(
                color: theme.colorScheme.surfaceContainerHighest,
                borderRadius: BorderRadius.circular(RefraRadii.medium),
              ),
              child: Icon(icon, color: theme.colorScheme.onSurfaceVariant),
            ),
            const SizedBox(width: RefraSpacing.medium),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    title,
                    style: theme.textTheme.titleMedium,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                  ),
                  if (summary != null)
                    Padding(
                      padding: const EdgeInsets.only(top: 2),
                      child: Text(
                        summary!,
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: theme.textTheme.bodySmall?.copyWith(
                          color: theme.colorScheme.onSurfaceVariant,
                        ),
                      ),
                    ),
                ],
              ),
            ),
            if (trailing != null) ...[
              const SizedBox(width: RefraSpacing.small),
              trailing!,
            ],
          ],
        ),
      ),
    );
  }
}
