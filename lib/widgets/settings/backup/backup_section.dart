// Part of the Aves-based gallery fork.
//
// Settings > Cloud backup. One row that opens the backup page.

import 'package:flutter/material.dart';

import 'package:aves/widgets/settings/backup_page.dart';
import 'package:aves/widgets/settings/settings_definition.dart';

class BackupSection extends SettingsSection {
  @override
  String get key => 'backup';

  @override
  Widget icon(BuildContext context) => const Icon(Icons.cloud_outlined);

  @override
  String title(BuildContext context) => 'Cloud backup';

  @override
  Future<List<SettingsTile>> tiles(BuildContext context) => Future.value([const _SettingsTileBackup()]);
}

class _SettingsTileBackup extends SettingsTile {
  const _SettingsTileBackup();

  @override
  List<String> get settingKeys => const [];

  @override
  String title(BuildContext context) => 'Backup';

  @override
  Widget build(BuildContext context) {
    return ListTile(
      leading: const Icon(Icons.cloud_outlined),
      title: const Text('Cloud backup'),
      subtitle: const Text('Keep a private copy in your own Hugging Face account'),
      trailing: const Icon(Icons.chevron_right),
      onTap: () => Navigator.of(context).push(MaterialPageRoute(builder: (_) => const BackupPage())),
    );
  }
}
