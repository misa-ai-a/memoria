// Part of the Aves-based gallery fork.
//
// Cloud backup to a private Hugging Face dataset.
//
// The token lives in app-private storage and is handed to the platform side
// only for the duration of a request. It is never logged and never written
// into an error message.

import 'package:flutter/services.dart';
import 'package:shared_preferences/shared_preferences.dart';

class BackupFile {
  final String remotePath;
  final String localPath;
  final int byteSize;

  const BackupFile({
    required this.remotePath,
    required this.localPath,
    required this.byteSize,
  });
}

class BackupBatchResult {
  final List<String> uploaded;
  final List<String> failed;
  final int bytes;

  const BackupBatchResult({
    required this.uploaded,
    required this.failed,
    required this.bytes,
  });
}

class BackupService {
  static const _channel = MethodChannel('deckers.thibault.aves/backup');
  static const _tokenKey = 'backup.hf.token';
  static const _repoKey = 'backup.hf.repo';
  static const _enabledKey = 'backup.enabled';
  static const _wifiOnlyKey = 'backup.wifiOnly';

  static final BackupService instance = BackupService._();

  BackupService._();

  Future<String?> token() async {
    final prefs = await SharedPreferences.getInstance();
    final value = prefs.getString(_tokenKey);
    return (value == null || value.isEmpty) ? null : value;
  }

  Future<String?> repo() async {
    final prefs = await SharedPreferences.getInstance();
    return prefs.getString(_repoKey);
  }

  Future<bool> isConnected() async => (await token()) != null && (await repo()) != null;

  /// Returns the repo the token was accepted for, or null when it was refused.
  Future<String?> connect(String token) async {
    final name = await _whoami(token.trim());
    if (name == null) {
      return null;
    }
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(_tokenKey, token.trim());
    final repo = '$name/gallery-backup';
    await prefs.setString(_repoKey, repo);
    return repo;
  }

  Future<void> disconnect() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.remove(_tokenKey);
    await prefs.remove(_repoKey);
    await prefs.setBool(_enabledKey, false);
  }

  Future<bool> get enabled async {
    final prefs = await SharedPreferences.getInstance();
    return prefs.getBool(_enabledKey) ?? false;
  }

  Future<void> setEnabled(bool value) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setBool(_enabledKey, value);
  }

  Future<bool> get wifiOnly async {
    final prefs = await SharedPreferences.getInstance();
    return prefs.getBool(_wifiOnlyKey) ?? true;
  }

  Future<void> setWifiOnly(bool value) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setBool(_wifiOnlyKey, value);
  }

  Future<String?> _whoami(String token) async {
    try {
      final result = await _channel.invokeMethod<String>('whoami', {'token': token});
      if (result == null || result.isEmpty) {
        return null;
      }
      return result;
    } on PlatformException {
      return null;
    } on MissingPluginException {
      return null;
    }
  }

  Future<BackupBatchResult> uploadBatch(List<BackupFile> files, {String summary = 'Backup'}) async {
    final token = await this.token();
    final repo = await this.repo();
    if (token == null || repo == null) {
      throw const BackupException('not-connected');
    }
    final payload = files
        .map((f) => {
              'path': f.remotePath,
              'localPath': f.localPath,
              'size': f.byteSize,
            })
        .toList();
    try {
      final raw = await _channel.invokeMapMethod<String, dynamic>('uploadBatch', {
        'repo': repo,
        'token': token,
        'summary': summary,
        'files': payload,
      });
      if (raw == null) {
        throw const BackupException('request-failed');
      }
      return BackupBatchResult(
        uploaded: (raw['uploaded'] as List?)?.cast<String>() ?? const [],
        failed: (raw['failed'] as List?)?.cast<String>() ?? const [],
        bytes: (raw['bytes'] as num?)?.toInt() ?? 0,
      );
    } on PlatformException catch (e) {
      // The platform side sends a stage name only, never a message with a URL.
      throw BackupException(e.code);
    } on MissingPluginException {
      throw const BackupException('unavailable');
    }
  }
}

class BackupException implements Exception {
  final String stage;

  const BackupException(this.stage);

  String get plainReason {
    switch (stage) {
      case 'not-connected':
        return 'Backup is not connected yet.';
      case 'http-401':
      case 'http-403':
        return 'Hugging Face refused the token. Connect again with a token that can write to the backup dataset.';
      case 'http-429':
        return 'Hugging Face is rate limiting. Backup will try again later.';
      case 'unavailable':
        return 'Backup is not available in this build.';
      default:
        return 'The request failed. Nothing was marked as backed up.';
    }
  }

  @override
  String toString() => stage;
}
