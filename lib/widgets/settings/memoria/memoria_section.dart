// Part of the Aves-based gallery fork.
//
// One entry in Settings that opens the two pages the rebuild owns: Appearance
// (theme, AMOLED, accent) and Performance (profile, animations, thumbnails,
// cache). Both are built in the app's card language rather than the old list.

import 'package:aves/widgets/settings/memoria/memoria_settings_pages.dart';
import 'package:aves/widgets/settings/settings_definition.dart';
import 'package:flutter/material.dart';

class MemoriaLookSection extends SettingsSection {
  @override
  String get key => 'memoria';

  @override
  Widget icon(BuildContext context) => const Icon(Icons.palette_outlined);

  @override
  String title(BuildContext context) => 'Appearance & performance';

  @override
  Future<List<SettingsTile>> tiles(BuildContext context) => Future.value([
        const _PageTile(
          title: 'Appearance',
          subtitle: 'Light, dark or auto, AMOLED black and the accent colour',
          builder: _appearanceBuilder,
        ),
        const _PageTile(
          title: 'Performance',
          subtitle: 'Profile, animations, thumbnail quality and cache',
          builder: _performanceBuilder,
        ),
      ]);
}

Widget _appearanceBuilder(BuildContext context) => const MemoriaAppearancePage();

Widget _performanceBuilder(BuildContext context) => const MemoriaPerformancePage();

class _PageTile extends SettingsTile {
  final String _title;
  final String _subtitle;
  final WidgetBuilder _builder;

  const new({required String title, required String subtitle, required WidgetBuilder builder})
      : _title = title,
        _subtitle = subtitle,
        _builder = builder;

  @override
  List<String> get settingKeys => const [];

  @override
  String title(BuildContext context) => _title;

  @override
  Widget build(BuildContext context) => ListTile(
        title: Text(_title),
        subtitle: Text(_subtitle),
        onTap: () => Navigator.of(context).push(MaterialPageRoute(builder: _builder)),
      );
}
