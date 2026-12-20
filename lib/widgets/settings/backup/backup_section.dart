// Part of the Aves-based gallery fork.
//
// Settings > Cloud backup. One row that opens the backup page.

import 'package:flutter/material.dart';

import 'package:aves/theme/colors.dart';
import 'package:aves/widgets/settings/backup_page.dart';
import 'package:aves/widgets/settings/common/tile_leading.dart';
import 'package:aves/widgets/settings/settings_definition.dart';
import 'package:provider/provider.dart';

class BackupSection extends SettingsSection {
  @override
  String get key => 'backup';

  @override
  Widget icon(BuildContext context) => SettingsTileLeading(
    icon: Icons.cloud_outlined,
    color: context.select<AvesColorsData, Color>((v) => v.backup),
  );

  @override
  String title(BuildContext context) => 'Cloud backup';

  @override
  Future<List<SettingsTile>> tiles(BuildContext context) => Future.value([_SettingsTileBackup()]);
}

class _SettingsTileBackup extends SettingsTile {
  _SettingsTileBackup();

  @override
  List<String> get settingKeys => const [];

  @override
  String title(BuildContext context) => 'Backup';

  @override
  Widget build(BuildContext context) {
    // Settings expansion children have no Material ancestor of their own, and
    // a bare ListTile throws without one.
    return Material(
      color: Colors.transparent,
      child: ListTile(
        leading: const Icon(Icons.cloud_outlined),
        title: const Text('Cloud backup'),
        subtitle: const Text('Keep a private copy in your own Hugging Face account'),
        trailing: const Icon(Icons.chevron_right),
        onTap: () => Navigator.of(context).push(MaterialPageRoute(builder: (_) => const BackupPage())),
      ),
    );
  }
}
