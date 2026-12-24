import 'dart:io';

import 'package:aves/model/app_inventory.dart';
import 'package:aves/services/common/services.dart';
import 'package:aves/utils/android_file_utils.dart';
import 'package:flutter/foundation.dart';

/// A bin that belongs to another app, or to the phone's own file manager.
///
/// Memoria never writes here. It only looks, so the owner can see what other
/// galleries and file managers are holding, and go to that app to restore it.
class ForeignBin {
  final String path;
  final String label;
  final bool isOwnBin;
  final List<ForeignBinItem> items;

  const ForeignBin({
    required this.path,
    required this.label,
    required this.items,
    this.isOwnBin = false,
  });

  int get sizeBytes => items.fold(0, (sum, item) => sum + item.sizeBytes);

  ForeignBin copyWith({required List<ForeignBinItem> items}) => ForeignBin(path: path, label: label, items: items, isOwnBin: isOwnBin);
}

class ForeignBinItem {
  final String path;
  final int sizeBytes;
  final DateTime? modified;

  const ForeignBinItem({required this.path, required this.sizeBytes, this.modified});

  String get name {
    final segments = path.split(androidFileUtils.separator);
    return segments.isEmpty ? path : segments.last;
  }
}

/// Where the bins of other apps usually sit, per Android flavour.
///
/// `Android/.Trash/<package>` is the Samsung gallery bin, `Android/data/<package>/files/trash`
/// is where apps that keep their own bin (Memoria included) put things, and the dot folders at
/// the volume root are used by file managers.
const _volumeRelativeBins = <String, String>{
  '.Trash': 'Android Trash',
  '.trashed': 'Trashed',
  '.recycle': 'Recycle',
  'Trash': 'Trash folder',
  'Android/.Trash': 'Android Trash',
};

const _appBinSuffixes = <String>['trash', 'bin', '.trash', '.recycle', 'recycle'];

class ForeignTrashScanner {
  static const _maxItemsPerBin = 500;

  // the app this screen runs in, so its own bin is labelled as ours
  static const _ownPackage = 'com.anurag008w.memoria';

  /// The name a package id belongs to, when the phone knows the app.
  Future<void> _loadAppLabels() async {
    try {
      await appInventory.initAppNames();
    } catch (e, stack) {
      await reportService.recordError(e, stack);
    }
  }

  String _labelForPackage(String packageName) {
    if (packageName == _ownPackage) return 'Memoria';
    final name = appInventory.getCurrentAppName(packageName);
    return name == null || name.isEmpty ? packageName : name;
  }

  Future<List<ForeignBin>> scan() async {
    await _loadAppLabels();
    final bins = <ForeignBin>[];

    for (final volume in androidFileUtils.storageVolumes) {
      final root = volume.path;

      for (final entry in _volumeRelativeBins.entries) {
        final dir = Directory('$root${androidFileUtils.separator}${entry.key}');
        if (!await dir.exists()) continue;

        // `Android/.Trash` holds one folder per app, the others hold the items directly
        if (entry.key == 'Android/.Trash') {
          bins.addAll(await _scanPerAppDir(dir));
        } else {
          final items = await _listItems(dir);
          if (items.isNotEmpty) {
            bins.add(ForeignBin(path: dir.path, label: entry.value, items: items));
          }
        }
      }

      // per-app bins under `Android/data/<package>/files/trash`
      final dataDir = Directory('$root${androidFileUtils.separator}Android${androidFileUtils.separator}data');
      if (await dataDir.exists()) {
        bins.addAll(await _scanDataDir(dataDir));
      }
    }

    bins.sort((a, b) => b.sizeBytes.compareTo(a.sizeBytes));
    return bins;
  }

  Future<List<ForeignBin>> _scanPerAppDir(Directory trashDir) async {
    final bins = <ForeignBin>[];
    try {
      await for (final entity in trashDir.list(followLinks: false)) {
        if (entity is! Directory) continue;
        final items = await _listItems(entity);
        if (items.isEmpty) continue;
        final packageName = entity.path.split(androidFileUtils.separator).last;
        bins.add(ForeignBin(path: entity.path, label: _labelForPackage(packageName), items: items));
      }
    } catch (e, stack) {
      await reportService.recordError(e, stack);
    }
    return bins;
  }

  Future<List<ForeignBin>> _scanDataDir(Directory dataDir) async {
    final bins = <ForeignBin>[];
    try {
      await for (final entity in dataDir.list(followLinks: false)) {
        if (entity is! Directory) continue;
        final packageName = entity.path.split(androidFileUtils.separator).last;
        final filesDir = Directory('${entity.path}${androidFileUtils.separator}files');
        if (!await filesDir.exists()) continue;
        for (final suffix in _appBinSuffixes) {
          final binDir = Directory('${filesDir.path}${androidFileUtils.separator}$suffix');
          if (!await binDir.exists()) continue;
          final items = await _listItems(binDir);
          if (items.isEmpty) continue;
          bins.add(
            ForeignBin(
              path: binDir.path,
              label: _labelForPackage(packageName),
              items: items,
              isOwnBin: packageName == _ownPackage,
            ),
          );
          break;
        }
      }
    } catch (e, stack) {
      // listing `Android/data` without all-files access throws, which is expected and reported on screen
      debugPrint('foreign bin scan could not list ${dataDir.path}: $e');
    }
    return bins;
  }

  Future<List<ForeignBinItem>> _listItems(Directory dir) async {
    final items = <ForeignBinItem>[];
    try {
      await for (final entity in dir.list(followLinks: false, recursive: false)) {
        if (items.length >= _maxItemsPerBin) break;
        var size = 0;
        DateTime? modified;
        if (entity is File) {
          try {
            final stat = await entity.stat();
            size = stat.size;
            modified = stat.modified;
          } catch (_) {}
        } else if (entity is Directory) {
          size = await _dirSize(entity);
        }
        items.add(ForeignBinItem(path: entity.path, sizeBytes: size, modified: modified));
      }
    } catch (e) {
      debugPrint('foreign bin scan could not list ${dir.path}: $e');
    }
    items.sort((a, b) => (b.modified ?? DateTime(0)).compareTo(a.modified ?? DateTime(0)));
    return items;
  }

  Future<int> _dirSize(Directory dir) async {
    var size = 0;
    try {
      await for (final entity in dir.list(followLinks: false, recursive: true)) {
        if (entity is File) {
          try {
            size += await entity.length();
          } catch (_) {}
        }
      }
    } catch (_) {}
    return size;
  }
}

final foreignTrashScanner = ForeignTrashScanner();
