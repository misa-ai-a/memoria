// Part of the Aves-based gallery fork.
//
// Appearance and Performance, built in the app's own card language: a soft card
// per group, a bold title, a quiet subtitle, and one saturated chip for the
// choice that is on. Both pages write through to settings that persist.

import 'package:aves/theme/memoria_appearance.dart';
import 'package:aves/theme/memoria_style.dart';
import 'package:aves/theme/memoria_performance.dart';
import 'package:aves/theme/memoria_tokens.dart';
import 'package:material_ui/material_ui.dart';

class MemoriaAppearancePage extends StatelessWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context) {
    final appearance = MAppearanceSettings.instance;
    // These pages are pushed as plain routes and were rendering with whatever
    // theme the route inherited, which stayed light inside a dark app: a dark
    // page with light cards and dark labels. The style's own theme is applied
    // here so the page, its cards and its text always agree.
    return Theme(
      data: MStyles.apply(Theme.of(context), style: appearance.style, brightness: MStyleSpec.resolvedBrightness(context)),
      child: Builder(builder: (context) {
    final theme = Theme.of(context);
    return Scaffold(
      backgroundColor: MStyleSpec.of(context).page,
      appBar: MPageBar(title: 'Appearance'),
      body: AnimatedBuilder(
        animation: appearance,
        builder: (context, _) {
          return ListView(
            padding: const EdgeInsets.fromLTRB(MSpace.m, 0, MSpace.m, MSpace.xxl),
            children: [
              const MSectionLabel('Style'),
              MCard(
                child: Padding(
                  padding: const EdgeInsets.all(MSpace.s),
                  child: Row(
                    children: [
                      for (final style in MStyle.values)
                        Expanded(
                          child: _StyleCard(
                            style: style,
                            selected: appearance.style == style,
                            onTap: () => appearance.setStyle(style),
                          ),
                        ),
                    ],
                  ),
                ),
              ),
              // The choice is written out as well as drawn, so a screenshot says
              // which style is on instead of leaving it to a border.
              Padding(
                padding: const EdgeInsets.only(left: MSpace.s, top: MSpace.xs),
                child: Text(
                  'Style: ${appearance.style.label}',
                  style: theme.textTheme.labelMedium?.copyWith(color: theme.colorScheme.onSurfaceVariant),
                ),
              ),
              const MSectionLabel('App icon'),
              MCard(
                child: Padding(
                  padding: const EdgeInsets.all(MSpace.s),
                  child: Row(
                    children: [
                      for (final choice in const [('a', 'Prints'), ('b', 'Glass'), ('c', 'Tiles'), ('d', 'Square')])
                        Expanded(
                          child: _IconChoice(
                            iconKey: choice.$1,
                            label: choice.$2,
                            selected: appearance.iconKey == choice.$1,
                            onTap: () => appearance.setIcon(choice.$1),
                          ),
                        ),
                    ],
                  ),
                ),
              ),
              const MPreviewCard(),
              const MSectionLabel('Theme'),
              MCard(
                child: Padding(
                  padding: const EdgeInsets.symmetric(vertical: MSpace.m, horizontal: MSpace.s),
                  child: Row(
                    mainAxisAlignment: MainAxisAlignment.spaceEvenly,
                    children: [
                      for (final mode in MAppearance.values)
                        _ChoiceCircle(
                          icon: switch (mode) {
                            MAppearance.light => Icons.light_mode,
                            MAppearance.auto => Icons.brightness_auto,
                            MAppearance.dark => Icons.dark_mode,
                          },
                          label: switch (mode) {
                            MAppearance.light => 'Light',
                            MAppearance.auto => 'Auto',
                            MAppearance.dark => 'Dark',
                          },
                          selected: appearance.mode == mode,
                          onTap: () => appearance.setMode(mode),
                        ),
                    ],
                  ),
                ),
              ),
              const SizedBox(height: MSpace.s),
              MCard(
                child: MSwitchRow(
                  title: 'Use AMOLED black',
                  subtitle: 'True black surfaces, best on an AMOLED screen',
                  value: appearance.amoled,
                  onChanged: appearance.setAmoled,
                ),
              ),
              const MSectionLabel('Accent'),
              MCard(
                child: Padding(
                  padding: const EdgeInsets.all(MSpace.m),
                  child: Wrap(
                    spacing: MSpace.m,
                    runSpacing: MSpace.xs,
                    children: [
                      for (final entry in MAccents.palette.entries)
                        _Swatch(
                          color: entry.value,
                          label: entry.key,
                          selected: appearance.accentName == entry.key,
                          onTap: () => appearance.setAccent(entry.key),
                        ),
                    ],
                  ),
                ),
              ),
            ],
          );
        },
      ),
    );
      }),
    );
  }
}

class MemoriaPerformancePage extends StatelessWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context) {
    final perf = MPerformance.instance;
    return Theme(
      data: MStyles.apply(Theme.of(context), style: MAppearanceSettings.instance.style, brightness: MStyleSpec.resolvedBrightness(context)),
      child: Builder(builder: (context) {
    final theme = Theme.of(context);
    return Scaffold(
      backgroundColor: MStyleSpec.of(context).page,
      appBar: MPageBar(title: 'Performance'),
      body: AnimatedBuilder(
        animation: perf,
        builder: (context, _) {
          return ListView(
            padding: const EdgeInsets.fromLTRB(MSpace.m, 0, MSpace.m, MSpace.xxl),
            children: [
              const MSectionLabel('Profile'),
              MCard(
                child: Padding(
                  padding: const EdgeInsets.all(MSpace.s),
                  child: MSegmented<MPerfProfile>(
                    values: MPerfProfile.values,
                    selected: perf.profile,
                    label: (v) => switch (v) {
                      MPerfProfile.high => 'Sharpest',
                      MPerfProfile.balanced => 'Balanced',
                      MPerfProfile.low => 'Lightest',
                    },
                    onChanged: perf.setProfile,
                  ),
                ),
              ),
              Padding(
                padding: const EdgeInsets.fromLTRB(MSpace.xs, MSpace.xs, MSpace.xs, 0),
                child: Text(
                  switch (perf.profile) {
                    MPerfProfile.high => 'Full motion, sharpest thumbnails and a 512 MB cache. Best on a recent phone.',
                    MPerfProfile.balanced => 'Smooth motion and a 256 MB cache. A good fit for most phones.',
                    MPerfProfile.low => 'Little motion, smaller thumbnails and a 96 MB cache. Best on a phone with 4 GB of memory.',
                  },
                  style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant),
                ),
              ),
              const MSectionLabel('Fine tuning'),
              MCard(
                child: Column(
                  children: [
                    MSwitchRow(
                      title: 'Animations',
                      subtitle: 'Panel slides, cross-fades and momentum',
                      value: perf.animations,
                      onChanged: perf.setAnimations,
                    ),
                    Divider(height: 1, color: theme.colorScheme.outlineVariant),
                    MSwitchRow(
                      title: 'Sharp thumbnails',
                      subtitle: 'Turn off to load smaller, faster thumbnails',
                      value: perf.thumbQuality == MThumbQuality.high,
                      onChanged: (v) => perf.setThumbQuality(v ? MThumbQuality.high : MThumbQuality.low),
                    ),
                    Divider(height: 1, color: theme.colorScheme.outlineVariant),
                    MSwitchRow(
                      title: 'Large cache',
                      subtitle: 'Keep more decoded images in memory',
                      value: perf.cacheMb >= 256,
                      onChanged: (v) => perf.setCacheMb(v ? 512 : 96),
                    ),
                  ],
                ),
              ),
            ],
          );
        },
      ),
    );
      }),
    );
  }
}

/// The reference app puts a circular button behind the back arrow, which is
/// what makes its sub-pages read as one family.
/// One of the three looks, shown as a miniature of itself so the choice is
/// visual rather than a word.
class _StyleCard extends StatelessWidget {
  final MStyle style;
  final bool selected;
  final VoidCallback onTap;

  const new({required this.style, required this.selected, required this.onTap});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final spec = MStyleSpec.of(context);
    final tint = style == MStyle.editorial
        ? const Color(0xFF7C6BD6)
        : style == MStyle.glass
            ? theme.colorScheme.primary
            : theme.colorScheme.onSurfaceVariant;
    final paper = style == MStyle.editorial
        ? const Color(0xFFFBF9F5)
        : style == MStyle.glass
            ? const Color(0xFF0A0A0D)
            : const Color(0xFFF7F7F9);
    // A plain GestureDetector with an opaque hit area: the whole card answers a
    // tap, including the caption under the miniature, and it does not depend on
    // a Material ancestor that this page does not guarantee.
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: onTap,
      child: Padding(
        padding: const EdgeInsets.all(6),
        child: Column(
          children: [
            AnimatedContainer(
              duration: const Duration(milliseconds: 180),
              height: 84,
              decoration: BoxDecoration(
                color: paper,
                borderRadius: BorderRadius.circular(style == MStyle.compact ? 8 : 16),
                border: Border.all(
                  color: selected ? theme.colorScheme.primary : theme.colorScheme.outlineVariant.withValues(alpha: 0.6),
                  width: selected ? 2 : 1,
                ),
              ),
              padding: const EdgeInsets.all(8),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Container(
                    height: style == MStyle.editorial ? 9 : 6,
                    width: style == MStyle.editorial ? 34 : 24,
                    decoration: BoxDecoration(color: tint.withValues(alpha: 0.9), borderRadius: BorderRadius.circular(3)),
                  ),
                  const SizedBox(height: 6),
                  for (var i = 0; i < 3; i++)
                    Padding(
                      padding: EdgeInsets.only(bottom: style == MStyle.compact ? 3 : 5),
                      child: Container(
                        height: style == MStyle.compact ? 5 : 10,
                        decoration: BoxDecoration(
                          color: style == MStyle.glass
                              ? Colors.white.withValues(alpha: 0.16)
                              : theme.colorScheme.onSurface.withValues(alpha: 0.12),
                          borderRadius: BorderRadius.circular(style == MStyle.compact ? 2 : 4),
                        ),
                      ),
                    ),
                ],
              ),
            ),
            const SizedBox(height: 6),
            Text(
              style.label,
              style: theme.textTheme.labelMedium?.copyWith(
                color: selected ? theme.colorScheme.primary : spec.labelStyle(context).color,
                fontWeight: selected ? FontWeight.w700 : FontWeight.w500,
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// One launcher icon choice. The thumbnail is the same asset the launcher uses,
/// so the picker never promises an icon the phone will not draw.
class _IconChoice extends StatelessWidget {
  final String iconKey;
  final String label;
  final bool selected;
  final VoidCallback onTap;

  const new({required this.iconKey, required this.label, required this.selected, required this.onTap});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: onTap,
      child: Padding(
        padding: const EdgeInsets.all(6),
        child: Column(
          children: [
            AnimatedContainer(
              duration: const Duration(milliseconds: 180),
              width: 56,
              height: 56,
              decoration: BoxDecoration(
                color: const Color(0xFF17181C),
                borderRadius: BorderRadius.circular(16),
                border: Border.all(
                  color: selected ? theme.colorScheme.primary : Colors.transparent,
                  width: 2,
                ),
              ),
              padding: const EdgeInsets.all(5),
              // A thumbnail cropped to the mark's own bounds. Scaling the
              // launcher foreground down here left four black squares, because
              // that asset carries the icon canvas and the safe-zone padding.
              child: Image.asset('assets/logo/thumb_${iconKey}_96.png', fit: BoxFit.contain),
            ),
            const SizedBox(height: 6),
            Text(
              label,
              style: theme.textTheme.labelSmall?.copyWith(
                color: selected ? theme.colorScheme.primary : theme.colorScheme.onSurfaceVariant,
                fontWeight: selected ? FontWeight.w700 : FontWeight.w500,
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class MPageBar extends StatelessWidget implements PreferredSizeWidget {
  final String title;

  const new({super.key, required this.title});

  @override
  Size get preferredSize => const Size.fromHeight(kToolbarHeight);

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return AppBar(
      backgroundColor: MStyleSpec.of(context).page,
      scrolledUnderElevation: 0,
      titleSpacing: 0,
      leading: Padding(
        padding: const EdgeInsets.all(MSpace.xs),
        child: Material(
          color: theme.colorScheme.surfaceContainerHigh,
          shape: const CircleBorder(),
          child: IconButton(
            icon: const Icon(Icons.arrow_back),
            color: theme.colorScheme.onSurface,
            onPressed: () => Navigator.maybeOf(context)?.pop(),
          ),
        ),
      ),
      // The title takes the scheme's own ink: inheriting the text theme left a
      // white title on a light page in one palette, which reads as a blank bar.
      title: Text(title, style: theme.textTheme.titleLarge?.copyWith(color: theme.colorScheme.onSurface)),
    );
  }
}

/// A small mock of the gallery in the palette that is on, so the choice has a
/// visible consequence instead of being an abstract swatch.
class MPreviewCard extends StatelessWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final accent = theme.colorScheme.primary;
    Widget tile(Color c) => Expanded(
          child: Container(
            height: 30,
            margin: const EdgeInsets.all(2),
            decoration: BoxDecoration(color: c, borderRadius: BorderRadius.circular(6)),
          ),
        );
    return MCard(
      child: Padding(
        padding: const EdgeInsets.all(MSpace.s),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Icon(Icons.search, size: 14, color: theme.colorScheme.onSurfaceVariant),
                const SizedBox(width: 6),
                Container(
                  width: 34,
                  height: 8,
                  decoration: BoxDecoration(color: theme.colorScheme.surfaceContainerHighest, borderRadius: BorderRadius.circular(4)),
                ),
                const Spacer(),
                Container(
                  width: 22,
                  height: 8,
                  decoration: BoxDecoration(color: accent, borderRadius: BorderRadius.circular(4)),
                ),
              ],
            ),
            const SizedBox(height: MSpace.s),
            Row(children: [
              tile(Color.alphaBlend(accent.withValues(alpha: 0.85), theme.colorScheme.surfaceContainerHighest)),
              tile(theme.colorScheme.surfaceContainerHighest),
              tile(Color.alphaBlend(accent.withValues(alpha: 0.45), theme.colorScheme.surfaceContainerHighest)),
            ]),
            const SizedBox(height: 2),
            Row(children: [
              tile(theme.colorScheme.surfaceContainerHighest),
              tile(Color.alphaBlend(accent.withValues(alpha: 0.6), theme.colorScheme.surfaceContainerHighest)),
              tile(theme.colorScheme.surfaceContainerHighest),
            ]),
            const SizedBox(height: MSpace.s),
            Text(
              'Tiles, icons and text follow this palette',
              style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant),
            ),
          ],
        ),
      ),
    );
  }
}

/// A circular choice: the icon in a soft disc, a ring and a check on the one
/// that is on, its name underneath.
class _ChoiceCircle extends StatelessWidget {
  final IconData icon;
  final String label;
  final bool selected;
  final VoidCallback onTap;

  const new({required this.icon, required this.label, required this.selected, required this.onTap});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: onTap,
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: MSpace.xs, horizontal: MSpace.s),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            AnimatedContainer(
              duration: const Duration(milliseconds: 180),
              width: 56,
              height: 56,
              decoration: BoxDecoration(
                shape: BoxShape.circle,
                color: theme.colorScheme.surfaceContainerHighest,
                border: selected ? Border.all(color: theme.colorScheme.primary, width: 2.5) : null,
              ),
              child: Icon(icon, size: 24, color: selected ? theme.colorScheme.primary : theme.colorScheme.onSurfaceVariant),
            ),
            const SizedBox(height: 6),
            Text(
              label,
              style: theme.textTheme.labelMedium?.copyWith(
                color: selected ? theme.colorScheme.primary : theme.colorScheme.onSurfaceVariant,
                fontWeight: selected ? FontWeight.w600 : FontWeight.w500,
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _Swatch extends StatelessWidget {
  final Color color;
  final String label;
  final bool selected;
  final VoidCallback onTap;

  const new({required this.color, required this.label, required this.selected, required this.onTap});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: onTap,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Container(
            width: 42,
            height: 42,
            decoration: BoxDecoration(
              color: color,
              shape: BoxShape.circle,
              border: selected ? Border.all(color: theme.colorScheme.onSurface, width: 2.5) : null,
            ),
            child: selected ? const Icon(Icons.check, color: Colors.white, size: 20) : null,
          ),
          const SizedBox(height: 4),
          Text(
            label,
            style: theme.textTheme.labelSmall?.copyWith(
              color: selected ? theme.colorScheme.onSurface : theme.colorScheme.onSurfaceVariant,
            ),
          ),
        ],
      ),
    );
  }
}

/// One pill group, the way the reference app groups exclusive choices.
class MSegmented<T> extends StatelessWidget {
  final List<T> values;
  final T selected;
  final String Function(T) label;
  final ValueChanged<T> onChanged;

  const new({super.key, required this.values, required this.selected, required this.label, required this.onChanged});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Container(
      padding: const EdgeInsets.all(3),
      decoration: BoxDecoration(
        color: theme.colorScheme.surfaceContainerHighest,
        borderRadius: BorderRadius.circular(24),
      ),
      child: Row(
        children: [
          for (final v in values)
            Expanded(
              child: GestureDetector(
                onTap: () => onChanged(v),
                child: AnimatedContainer(
                  duration: const Duration(milliseconds: 180),
                  padding: const EdgeInsets.symmetric(vertical: 10),
                  decoration: BoxDecoration(
                    color: v == selected ? theme.colorScheme.primary : Colors.transparent,
                    borderRadius: BorderRadius.circular(21),
                  ),
                  child: Text(
                    label(v),
                    textAlign: TextAlign.center,
                    style: theme.textTheme.labelLarge?.copyWith(
                      color: v == selected ? theme.colorScheme.onPrimary : theme.colorScheme.onSurfaceVariant,
                      fontWeight: v == selected ? FontWeight.w600 : FontWeight.w500,
                    ),
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }
}

/// A quiet label above a group, the way the reference app separates blocks
/// without drawing a divider.
class MSectionLabel extends StatelessWidget {
  final String text;

  const new(this.text, {super.key});

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.fromLTRB(MSpace.xxs, MSpace.l, MSpace.xxs, MSpace.xs),
      child: Text(
        text,
        style: Theme.of(context).textTheme.labelMedium?.copyWith(
              color: Theme.of(context).colorScheme.onSurfaceVariant,
              fontWeight: FontWeight.w600,
              letterSpacing: 0.2,
            ),
      ),
    );
  }
}

class MCard extends StatelessWidget {
  final Widget child;

  const new({super.key, required this.child});

  @override
  Widget build(BuildContext context) {
    return Container(
      decoration: BoxDecoration(
        color: Theme.of(context).colorScheme.surfaceContainer,
        borderRadius: BorderRadius.circular(MRadius.card),
      ),
      clipBehavior: Clip.antiAlias,
      child: child,
    );
  }
}

class MRadioRow extends StatelessWidget {
  final String title;
  final String subtitle;
  final bool selected;
  final VoidCallback onTap;

  const new({super.key, required this.title, required this.subtitle, required this.selected, required this.onTap});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: onTap,
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: MSpace.m, vertical: MSpace.m),
        child: Row(
          children: [
            Icon(
              selected ? Icons.radio_button_checked : Icons.radio_button_unchecked,
              size: MIconSize.standard,
              color: selected ? theme.colorScheme.primary : theme.colorScheme.onSurfaceVariant,
            ),
            const SizedBox(width: MSpace.s),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(title, style: theme.textTheme.titleMedium),
                  const SizedBox(height: 2),
                  Text(subtitle, style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class MSwitchRow extends StatelessWidget {
  final String title;
  final String subtitle;
  final bool value;
  final ValueChanged<bool> onChanged;

  const new({super.key, required this.title, required this.subtitle, required this.value, required this.onChanged});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: MSpace.m, vertical: MSpace.s),
      child: Row(
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(title, style: theme.textTheme.titleMedium),
                const SizedBox(height: 2),
                Text(subtitle, style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
              ],
            ),
          ),
          Switch(value: value, onChanged: onChanged),
        ],
      ),
    );
  }
}
