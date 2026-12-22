// Part of the Aves-based gallery fork.
//
// Appearance and Performance, built in the app's own card language: a soft card
// per group, a bold title, a quiet subtitle, and one saturated chip for the
// choice that is on. Both pages write through to settings that persist.

import 'package:aves/theme/memoria_appearance.dart';
import 'package:aves/theme/memoria_performance.dart';
import 'package:aves/theme/memoria_tokens.dart';
import 'package:flutter/material.dart';

class MemoriaAppearancePage extends StatelessWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final appearance = MAppearanceSettings.instance;
    return Scaffold(
      backgroundColor: theme.colorScheme.surface,
      appBar: AppBar(title: const Text('Appearance')),
      body: AnimatedBuilder(
        animation: appearance,
        builder: (context, _) {
          return ListView(
            padding: const EdgeInsets.fromLTRB(MSpace.m, MSpace.xs, MSpace.m, MSpace.xxl),
            children: [
              const MSectionLabel('Theme'),
              MCard(
                child: Column(
                  children: [
                    for (final mode in MAppearance.values)
                      MRadioRow(
                        title: switch (mode) {
                          MAppearance.light => 'Light',
                          MAppearance.auto => 'Auto',
                          MAppearance.dark => 'Dark',
                        },
                        subtitle: switch (mode) {
                          MAppearance.light => 'Always light, whatever the system does',
                          MAppearance.auto => 'Follows the system light and dark setting',
                          MAppearance.dark => 'Always dark, easier at night',
                        },
                        selected: appearance.mode == mode,
                        onTap: () => appearance.setMode(mode),
                      ),
                  ],
                ),
              ),
              const SizedBox(height: MSpace.l),
              const MSectionLabel('Screen'),
              MCard(
                child: MSwitchRow(
                  title: 'Use AMOLED black',
                  subtitle: 'True black surfaces, for phones with an AMOLED screen',
                  value: appearance.amoled,
                  onChanged: appearance.setAmoled,
                ),
              ),
              const SizedBox(height: MSpace.l),
              const MSectionLabel('Accent'),
              MCard(
                child: Padding(
                  padding: const EdgeInsets.all(MSpace.m),
                  child: Wrap(
                    spacing: MSpace.s,
                    runSpacing: MSpace.s,
                    children: [
                      for (final entry in MAccents.palette.entries)
                        GestureDetector(
                          onTap: () => appearance.setAccent(entry.key),
                          child: Column(
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              Container(
                                width: 44,
                                height: 44,
                                decoration: BoxDecoration(
                                  color: entry.value,
                                  shape: BoxShape.circle,
                                  border: appearance.accentName == entry.key
                                      ? Border.all(color: theme.colorScheme.onSurface, width: 2.5)
                                      : null,
                                ),
                                child: appearance.accentName == entry.key
                                    ? const Icon(Icons.check, color: Colors.white, size: 20)
                                    : null,
                              ),
                              const SizedBox(height: 6),
                              Text(entry.key, style: theme.textTheme.labelSmall?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
                            ],
                          ),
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
  }
}

class MemoriaPerformancePage extends StatelessWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final perf = MPerformance.instance;
    return Scaffold(
      backgroundColor: theme.colorScheme.surface,
      appBar: AppBar(title: const Text('Performance')),
      body: AnimatedBuilder(
        animation: perf,
        builder: (context, _) {
          return ListView(
            padding: const EdgeInsets.fromLTRB(MSpace.m, MSpace.xs, MSpace.m, MSpace.xxl),
            children: [
              const MSectionLabel('Profile'),
              MCard(
                child: Column(
                  children: [
                    MRadioRow(
                      title: 'High',
                      subtitle: 'Full motion, sharpest thumbnails, 512 MB cache',
                      selected: perf.profile == MPerfProfile.high,
                      onTap: () => perf.setProfile(MPerfProfile.high),
                    ),
                    MRadioRow(
                      title: 'Balanced',
                      subtitle: 'The default: smooth, 256 MB cache',
                      selected: perf.profile == MPerfProfile.balanced,
                      onTap: () => perf.setProfile(MPerfProfile.balanced),
                    ),
                    MRadioRow(
                      title: 'Low',
                      subtitle: 'Little motion, smaller thumbnails, 96 MB cache',
                      selected: perf.profile == MPerfProfile.low,
                      onTap: () => perf.setProfile(MPerfProfile.low),
                    ),
                  ],
                ),
              ),
              const SizedBox(height: MSpace.l),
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
  }
}

class MSectionLabel extends StatelessWidget {
  final String text;

  const new(this.text, {super.key});

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.fromLTRB(MSpace.xxs, MSpace.s, MSpace.xxs, MSpace.xs),
      child: Text(
        text,
        style: Theme.of(context).textTheme.labelSmall?.copyWith(
              color: Theme.of(context).colorScheme.onSurfaceVariant,
              letterSpacing: 0.6,
            ),
      ),
    );
  }
}

/// The two pages follow the reference app's own Appearance and Performance
/// language, taken from its published screenshots: a circular back button, a
/// live preview card at the top, quiet section labels, and circular choices
/// where the picked one carries a ring and a check.
class MemoriaAppearancePage extends StatelessWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final appearance = MAppearanceSettings.instance;
    return Scaffold(
      backgroundColor: theme.colorScheme.surface,
      appBar: MPageBar(title: 'Appearance'),
      body: AnimatedBuilder(
        animation: appearance,
        builder: (context, _) {
          return ListView(
            padding: const EdgeInsets.fromLTRB(MSpace.m, 0, MSpace.m, MSpace.xxl),
            children: [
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
                    runSpacing: MSpace.m,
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
  }
}

class MemoriaPerformancePage extends StatelessWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final perf = MPerformance.instance;
    return Scaffold(
      backgroundColor: theme.colorScheme.surface,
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
  }
}

/// The reference app puts a circular button behind the back arrow, which is
/// what makes its sub-pages read as one family.
class MPageBar extends StatelessWidget implements PreferredSizeWidget {
  final String title;

  const new(this.title, {super.key});

  @override
  Size get preferredSize => const Size.fromHeight(kToolbarHeight);

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return AppBar(
      backgroundColor: theme.colorScheme.surface,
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
      title: Text(title, style: theme.textTheme.titleLarge),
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
            height: 34,
            margin: const EdgeInsets.all(2),
            decoration: BoxDecoration(color: c, borderRadius: BorderRadius.circular(6)),
          ),
        );
    return MCard(
      child: Padding(
        padding: const EdgeInsets.all(MSpace.m),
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
    return InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(MRadius.card),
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
    return InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(28),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Container(
            width: 44,
            height: 44,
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
    return InkWell(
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
