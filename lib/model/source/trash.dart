import 'dart:async';
import 'dart:io';

import 'package:aves/model/entry/entry.dart';
import 'package:aves/model/entry/extensions/props.dart';
import 'package:aves/model/metadata/trash.dart';
import 'package:aves/model/source/collection_source.dart';
import 'package:aves/services/common/image_op_events.dart';
import 'package:aves/services/common/services.dart';
import 'package:aves/utils/android_file_utils.dart';
import 'package:collection/collection.dart';
import 'package:flutter/foundation.dart';

mixin TrashMixin on SourceBase {
  static const Duration binKeepDuration = Duration(days: 30);

  Future<void> loadTrashDetails() async {
    final saved = await localMediaDb.loadAllTrashDetails();
    saved.forEach((details) => getEntryById(details.id)?.trashDetails = details);
  }

  /// Re-attaches bin entries that exist in the database but not in the source.
  ///
  /// The trash table can hold rows for items that are no longer in the
  /// collection - a reload rebuilds entries from what the scan can see, and the
  /// app's trash folder is deliberately not scanned. The bin then looks empty
  /// while its rows are all still there, which is exactly what the walk showed:
  /// "No images - 19 rows in the trash table, none matched". This puts those
  /// entries back, from their own rows.
  Future<int> ensureTrashEntriesLoaded() async {
    final rows = await localMediaDb.loadAllTrashDetails();
    if (rows.isEmpty) return 0;
    final rowById = {for (final row in rows) row.id: row};
    final knownTrashedIds = allEntries.where((entry) => entry.trashed).map((entry) => entry.id).toSet();
    final missingIds = rowById.keys.where((id) => !knownTrashedIds.contains(id)).toSet();
    if (missingIds.isEmpty) return 0;
    final loaded = await localMediaDb.loadEntriesById(missingIds);
    if (loaded.isEmpty) {
      debugPrint('bin: ${missingIds.length} trash row(s) have no entry row to restore');
      return 0;
    }
    for (final entry in loaded) {
      entry.trashed = true;
      entry.trashDetails ??= rowById[entry.id];
      entry.contentId = null;
      final trashPath = entry.trashDetails?.path;
      if (trashPath != null) {
        entry.uri = Uri.file(trashPath).toString();
      }
    }
    // The mixin is declared on SourceBase, but it is only mixed into a
    // CollectionSource, which owns adding entries and refreshing the derived
    // filters.
    final source = this;
    if (source is CollectionSource) {
      source.addEntries(loaded);
      source.updateDerivedFilters(loaded);
    }
    debugPrint('bin: re-attached ${loaded.length} trashed entr(y/ies) from the trash table');
    return loaded.length;
  }

  Future<Set<String>> deleteExpiredTrash() async {
    final expiredEntries = trashedEntries.where((entry) => entry.isExpiredTrash).toSet();
    if (expiredEntries.isEmpty) return {};

    final processed = <ImageOpEvent>{};
    final opCompleter = Completer<Set<String>>();
    mediaEditService
        .delete(entries: expiredEntries)
        .listen(
          processed.add,
          onError: opCompleter.completeError,
          onDone: () async {
            final successOps = processed.where((e) => e.success).toSet();
            final deletedOps = successOps.where((e) => !e.skipped).toSet();
            final deletedUris = deletedOps.map((event) => event.uri).toSet();
            opCompleter.complete(deletedUris);
          },
        );
    return await opCompleter.future;
  }

  Future<Set<AvesEntry>> recoverUntrackedTrashItems() async {
    final newEntries = <AvesEntry>{};

    final knownPaths = allEntries.map((v) => v.trashDetails?.path).nonNulls.toSet();
    final untrackedPaths = await storageService.getUntrackedTrashPaths(knownPaths);
    if (untrackedPaths.isNotEmpty) {
      debugPrint('Recovering ${untrackedPaths.length} untracked bin items');
      final recoveryPath = pContext.join(androidFileUtils.picturesPath, AndroidFileUtils.recoveryDir);
      await Future.forEach(untrackedPaths, (untrackedPath) async {
        debugPrint('Recovering bin item at path=$untrackedPath');
        final isDirectory = await FileSystemEntity.isDirectory(untrackedPath);
        if (isDirectory) {
          await reportService.recordError('Untracked bin item at path=$untrackedPath is a directory. Deleting...');
          try {
            await Directory(untrackedPath).delete(recursive: true);
          } catch (error, stack) {
            await reportService.recordError('Failed to remove invalid untracked bin item at path=$untrackedPath with error=$error\n$stack');
          }
        } else {
          TrashDetails _buildTrashDetails(int id) => TrashDetails(
            id: id,
            path: untrackedPath,
            dateMillis: DateTime.now().millisecondsSinceEpoch,
          );

          final uri = Uri.file(untrackedPath).toString();
          final entry = allEntries.firstWhereOrNull((v) => v.uri == uri);
          if (entry != null) {
            // there is already a matching entry
            // but missing trash details, and possibly not marked as trash
            debugPrint('Recovering bin item at uri=$uri yielded known entry=$entry');
            final id = entry.id;
            entry.contentId = null;
            entry.trashed = true;
            entry.trashDetails = _buildTrashDetails(id);
            // persist
            await localMediaDb.updateEntry(id, entry);
            await localMediaDb.updateTrash(id, entry.trashDetails);
          } else {
            // there is no matching entry
            final sourceEntry = await mediaFetchService.getEntry(uri, null, allowUnsized: true);
            debugPrint('Recovering bin item at uri=$uri yielded new entry=$sourceEntry');
            if (sourceEntry != null) {
              final id = localMediaDb.nextId;
              sourceEntry.id = id;
              // The file is in the trash folder, so that is its path. Claiming
              // the recovery path made a recovered item look like it had been
              // restored to Lost & Found when it had not.
              sourceEntry.path = untrackedPath;
              sourceEntry.trashed = true;
              sourceEntry.trashDetails = _buildTrashDetails(id);
              newEntries.add(sourceEntry);
            } else {
              await reportService.recordError('Untracked bin item at uri=$uri is not a valid media file. Deleting...');
              try {
                await File(untrackedPath).delete();
              } catch (error, stack) {
                await reportService.recordError('Failed to remove invalid untracked bin item at path=$untrackedPath with error=$error\n$stack');
              }
            }
          }
        }
      });
    }
    return newEntries;
  }
}
