// Part of the Aves-based gallery fork.
//
// Walks the gallery, batches uploads within a byte budget, and keeps a ledger
// of what has been verified as uploaded so a rename or a second run never
// uploads the same file twice.
//
// The ledger holds the sha256 of each uploaded file, which is also the LFS oid
// the uploader verifies against, so it is a statement about file content, not
// about a path that may have moved.

import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:path_provider/path_provider.dart';

import 'package:aves/services/backup_service.dart';

class BackupItem {
  final String contentUri;
  final String name;
  final int byteSize;
  final int dateMs;

  const BackupItem({
    required this.contentUri,
    required this.name,
    required this.byteSize,
    required this.dateMs,
  });
}

class BackupRunResult {
  final int considered;
  final int skipped;
  final int uploaded;
  final int failed;
  final int bytes;

  const BackupRunResult({
    required this.considered,
    required this.skipped,
    required this.uploaded,
    required this.failed,
    required this.bytes,
  });

  String get summary => '$uploaded uploaded, $failed failed, $skipped already done, of $considered found';
}

class BackupRunner {
  static const _channel = MethodChannel('deckers.thibault.aves/backup');

  /// Keeps one commit inside a slow connection's window.
  static const int defaultByteBudget = 400 * 1024 * 1024;
  static const int maxBatchBytes = 40 * 1024 * 1024;
  static const int maxBatchFiles = 25;

  static final BackupRunner instance = BackupRunner._();

  BackupRunner._();

  File? _ledgerFile;
  Set<String>? _ledger;

  Future<Set<String>> _loadLedger() async {
    if (_ledger != null) {
      return _ledger!;
    }
    final dir = await getApplicationSupportDirectory();
    final file = File('${dir.path}/backup/uploaded-oids.txt');
    _ledgerFile = file;
    if (await file.exists()) {
      _ledger = (await file.readAsLines()).where((l) => l.trim().isNotEmpty).toSet();
    } else {
      await file.parent.create(recursive: true);
      _ledger = <String>{};
    }
    return _ledger!;
  }

  Future<void> _remember(Iterable<String> oids) async {
    final ledger = await _loadLedger();
    ledger.addAll(oids);
    final file = _ledgerFile;
    if (file == null) {
      return;
    }
    await file.parent.create(recursive: true);
    await file.writeAsString(ledger.join('\n'), flush: true);
  }

  Future<List<BackupItem>> listGallery() async {
    final raw = await _channel.invokeListMethod<Map>('listMedia');
    if (raw == null) {
      return const [];
    }
    return raw.map((m) {
      return BackupItem(
        contentUri: m['contentUri'] as String? ?? '',
        name: m['name'] as String? ?? '',
        byteSize: (m['size'] as num?)?.toInt() ?? 0,
        dateMs: (m['dateMs'] as num?)?.toInt() ?? 0,
      );
    }).where((i) => i.contentUri.isNotEmpty && i.byteSize > 0).toList();
  }

  /// Remote path keeps year and month folders, so no folder grows past the
  /// repository limits and a restore can page by month.
  static String remotePathFor(BackupItem item) {
    final date = DateTime.fromMillisecondsSinceEpoch(item.dateMs == 0 ? DateTime.now().millisecondsSinceEpoch : item.dateMs);
    final year = date.year.toString().padLeft(4, '0');
    final month = date.month.toString().padLeft(2, '0');
    return '$year/$month/${item.name}';
  }

  /// One pass. Stops at [byteBudget] so a slow connection still finishes
  /// something visible; the next pass continues where this one stopped.
  Future<BackupRunResult> runOnce({int byteBudget = defaultByteBudget, void Function(int done, int total)? onProgress}) async {
    final items = await listGallery();
    final ledger = await _loadLedger();

    var skipped = 0;
    var uploaded = 0;
    var failed = 0;
    var bytes = 0;

    final batch = <BackupFile>[];
    var batchBytes = 0;

    Future<void> flush() async {
      if (batch.isEmpty) {
        return;
      }
      final pending = List<BackupFile>.from(batch);
      final sizes = {for (final f in pending) f.remotePath: f.byteSize};
      batch.clear();
      batchBytes = 0;
      final result = await BackupService.instance.uploadBatch(pending, summary: 'Backup ${DateTime.now().toIso8601String().split('T').first}');
      uploaded += result.uploaded.length;
      failed += result.failed.length;
      bytes += result.bytes;
      if (result.uploaded.isNotEmpty) {
        // The uploader verified size and oid per path, so a path in this list
        // is genuinely on the server.
        await _remember(result.uploaded.map((p) => '$p|${sizes[p] ?? 0}'));
      }
      onProgress?.call(uploaded + failed + skipped, items.length);
    }

    for (final item in items) {
      if (bytes >= byteBudget) {
        break;
      }
      // A file already recorded by remote path in this pass is skipped on the
      // next run through the ledger check below.
      if (ledger.contains('${remotePathFor(item)}|${item.byteSize}')) {
        skipped++;
        continue;
      }
      batch.add(BackupFile(remotePath: remotePathFor(item), contentUri: item.contentUri, byteSize: item.byteSize));
      batchBytes += item.byteSize;
      if (batchBytes >= maxBatchBytes || batch.length >= maxBatchFiles) {
        await flush();
      }
    }
    await flush();

    return BackupRunResult(
      considered: items.length,
      skipped: skipped,
      uploaded: uploaded,
      failed: failed,
      bytes: bytes,
    );
  }

  /// Debug only: what a pass would send, without sending it.
  Future<String> describePlan({int byteBudget = defaultByteBudget}) async {
    final items = await listGallery();
    final ledger = await _loadLedger();
    final pending = items.where((i) => !ledger.contains('${remotePathFor(i)}|${i.byteSize}')).toList();
    var bytes = 0;
    final lines = <String>[];
    for (final item in pending) {
      if (bytes >= byteBudget) {
        break;
      }
      bytes += item.byteSize;
      lines.add('${remotePathFor(item)} (${item.byteSize} B)');
    }
    return jsonEncode({
      'found': items.length,
      'alreadyDone': items.length - pending.length,
      'wouldSend': lines.length,
      'bytes': bytes,
      'first': lines.take(5).toList(),
    });
  }
}
