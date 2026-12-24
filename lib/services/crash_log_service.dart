import 'dart:io';

import 'package:aves/services/common/services.dart';
import 'package:flutter/foundation.dart';
import 'package:path_provider/path_provider.dart';

/// Crash capture for a phone we cannot debug on.
///
/// The app writes the full stack of anything uncaught to its own external files
/// directory, and tries the shared Download folder too, because that is where the
/// owner can actually pick it up. It also records what the device was when it
/// died - make, model, Android version, SDK and the memory it had - since the
/// same stack means different things on a 4 GB phone and an 8 GB one.
class CrashLogService {
  static const _folderName = 'memoria-crash';
  static const _maxFiles = 20;

  /// Where the newest log is, once it has been written.
  File? lastFile;

  Future<List<Directory>> _targets() async {
    final dirs = <Directory>[];
    try {
      final appDir = await getExternalStorageDirectory();
      if (appDir != null) dirs.add(Directory('${appDir.path}/$_folderName'));
    } catch (e) {
      debugPrint('crash log: no app external dir: $e');
    }
    // The shared folder is where the owner pulls files from; writing there can
    // fail on newer Android, which is not a reason to lose the log.
    try {
      dirs.add(Directory('/sdcard/Download/$_folderName'));
    } catch (e) {
      debugPrint('crash log: no shared dir: $e');
    }
    return dirs;
  }

  String _deviceBlock() {
    final buffer = StringBuffer();
    buffer.writeln('device: ${Platform.operatingSystem} ${Platform.operatingSystemVersion}');
    try {
      buffer.writeln('dart: ${Platform.version}');
      buffer.writeln('cpus: ${Platform.numberOfProcessors}');
    } catch (_) {}
    try {
      buffer.writeln('rss: ${(ProcessInfo.currentRss / (1024 * 1024)).round()} MB');
      buffer.writeln('max rss: ${(ProcessInfo.maxRss / (1024 * 1024)).round()} MB');
    } catch (_) {}
    return buffer.toString();
  }

  Future<File?> record(Object error, StackTrace? stack, {String source = 'uncaught'}) async {
    final now = DateTime.now();
    final stamp = '${now.year}${now.month.toString().padLeft(2, '0')}${now.day.toString().padLeft(2, '0')}'
        '-${now.hour.toString().padLeft(2, '0')}${now.minute.toString().padLeft(2, '0')}${now.second.toString().padLeft(2, '0')}';
    final body = StringBuffer()
      ..writeln('Memoria crash log')
      ..writeln('when: ${now.toIso8601String()}')
      ..writeln('source: $source')
      ..writeln(_deviceBlock())
      ..writeln('--- error ---')
      ..writeln(error)
      ..writeln('--- stack ---')
      ..writeln(stack ?? '(no stack)');

    File? written;
    for (final dir in await _targets()) {
      try {
        await dir.create(recursive: true);
        final file = File('${dir.path}/crash-$stamp.txt');
        await file.writeAsString(body.toString());
        written ??= file;
      } catch (e) {
        debugPrint('crash log: could not write to ${dir.path}: $e');
      }
    }
    if (written != null) {
      lastFile = written;
      await _trim();
    }
    // The report service keeps its own copy for the places that read it.
    try {
      await reportService.recordError(error, stack);
    } catch (_) {}
    return written;
  }

  Future<void> _trim() async {
    for (final dir in await _targets()) {
      try {
        if (!await dir.exists()) continue;
        final files = (await dir.list().toList()).whereType<File>().where((f) => f.path.contains('crash-')).toList()
          ..sort((a, b) => b.path.compareTo(a.path));
        for (final file in files.skip(_maxFiles)) {
          try {
            await file.delete();
          } catch (_) {}
        }
      } catch (_) {}
    }
  }

  /// The newest log on disk, including one written before this run.
  Future<File?> latest() async {
    File? newest;
    for (final dir in await _targets()) {
      try {
        if (!await dir.exists()) continue;
        await for (final entity in dir.list()) {
          if (entity is! File || !entity.path.contains('crash-')) continue;
          if (newest == null || entity.path.compareTo(newest.path) > 0) newest = entity;
        }
      } catch (_) {}
    }
    return newest ?? lastFile;
  }
}

final crashLogService = CrashLogService();
