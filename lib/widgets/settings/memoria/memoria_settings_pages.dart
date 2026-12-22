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
