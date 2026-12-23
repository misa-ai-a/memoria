// Part of the Aves-based gallery fork.
//
// One entry in Settings that opens the two pages the rebuild owns: Appearance
// (theme, AMOLED, accent) and Performance (profile, animations, thumbnails,
// cache). Both are built in the app's card language rather than the old list.

import 'package:aves/widgets/settings/common/tile_leading.dart';
import 'package:aves/widgets/settings/common/tiles/sub_page.dart';
import 'package:aves/widgets/settings/memoria/memoria_settings_pages.dart';
import 'package:aves/widgets/settings/models/upscale_models_page.dart';
import 'package:aves/widgets/settings/settings_definition.dart';
import 'package:flutter/material.dart';

class MemoriaLookSection extends SettingsSection {
  @override
  String get key => 'memoria';

  @override
  Widget icon(BuildContext context) => const SettingsTileLeading(icon: Icons.palette_outlined);

  @override
  String title(BuildContext context) => 'Appearance & performance';

  @override
  Future<List<SettingsTile>> tiles(BuildContext context) => Future.value([
        _PageTile(
          title: 'Appearance',
          subtitle: 'Light, dark or auto, AMOLED black and the accent colour',
          builder: _appearanceBuilder,
        ),
        _PageTile(
          title: 'Performance',
          subtitle: 'Profile, animations, thumbnail quality and cache',
          builder: _performanceBuilder,
        ),
        // The editor downloads the model in the upscale panel, so nobody has to
        // come here to get one. This is where an installed model is seen and
        // removed, which the panel has no room for.
        _PageTile(
          title: 'Upscaling model',
          subtitle: 'What is installed, and removing it',
          builder: _modelsBuilder,
        ),
      ]);
}

Widget _appearanceBuilder(BuildContext context) => const MemoriaAppearancePage();

Widget _performanceBuilder(BuildContext context) => const MemoriaPerformancePage();

Widget _modelsBuilder(BuildContext context) => const UpscaleModelsPage();

class _PageTile extends SettingsTile {
  final String _title;
  final String _subtitle;
  final WidgetBuilder _builder;

  new({required String title, required String subtitle, required WidgetBuilder builder})
      : _title = title,
        _subtitle = subtitle,
        _builder = builder;

  @override
  List<String> get settingKeys => const [];

  @override
  String title(BuildContext context) => _title;

  // The same sub-page tile every other Settings section uses, so this row
  // behaves and looks like the rest of the list instead of being a one-off.
  @override
  Widget build(BuildContext context) => SettingsSubPageTile(
        title: (_) => _title,
        subtitle: (_) => Text(_subtitle),
        routeName: '/settings/memoria/${_title.toLowerCase()}',
        builder: _builder,
        trailing: const Icon(Icons.chevron_right),
      );
}
