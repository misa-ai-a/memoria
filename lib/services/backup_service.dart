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

  /// The MediaStore content uri, not a file path: on a modern Android the app
  /// cannot open a gallery file by path, but the resolver always can.
  final String contentUri;
  final int byteSize;

  const BackupFile({
    required this.remotePath,
    required this.contentUri,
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
  /// The one dataset backup may write to. It is created and owned outside the
  /// app; the app never creates repos, so a token scoped to this repo is enough
  /// and a wrong name shows up as a permission error, not as a new repo.
  static const datasetRepo = 'anuragw088/gallery-backup-private';
  static const datasetOwner = 'anuragw088';

  /// Empty in every normal build. A CI build can point the client at a stub
  /// server with --dart-define=BACKUP_BASE_URL=http://10.0.2.2:8000, which is
  /// the only way the upload path is exercised before a real token exists.
  static const String baseUrlOverride = String.fromEnvironment('BACKUP_BASE_URL');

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

  /// Checks the token belongs to the backup account, then keeps it.
  Future<ConnectResult> connect(String token) async {
    final trimmed = token.trim();
    final name = await _whoami(trimmed);
    if (name == null) {
      return const ConnectResult(failure: ConnectFailure.refused);
    }
    if (name.toLowerCase() != datasetOwner) {
      return ConnectResult(failure: ConnectFailure.wrongAccount, account: name);
    }
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(_tokenKey, trimmed);
    await prefs.setString(_repoKey, datasetRepo);
    return const ConnectResult(failure: ConnectFailure.none, account: datasetOwner, repo: datasetRepo);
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
      final result = await _channel.invokeMethod<String>('whoami', {
        'token': token,
        if (baseUrlOverride.isNotEmpty) 'baseUrl': baseUrlOverride,
      });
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
              'contentUri': f.contentUri,
              'size': f.byteSize,
            })
        .toList();
    try {
      final raw = await _channel.invokeMapMethod<String, dynamic>('uploadBatch', {
        'repo': repo,
        'token': token,
        'summary': summary,
        'files': payload,
        if (baseUrlOverride.isNotEmpty) 'baseUrl': baseUrlOverride,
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
      // The platform side sends a stage name only, never a message with a URL
      // and never any part of the token.
      throw BackupException(e.message ?? e.code);
    } on MissingPluginException {
      throw const BackupException('unavailable');
    }
  }
}

enum ConnectFailure { none, refused, wrongAccount, unavailable }

class ConnectResult {
  final ConnectFailure failure;
  final String? account;
  final String? repo;

  const ConnectResult({required this.failure, this.account, this.repo});
}

class BackupException implements Exception {
  final String stage;

  const BackupException(this.stage);

  String get plainReason {
    switch (stage) {
      case 'not-connected':
        return 'Backup is not connected yet.';
      case 'http-401':
        return 'Hugging Face refused the token. Connect again with a token for the backup dataset.';
      case 'http-403':
      case 'http-404':
        return 'This token cannot write to the backup dataset. Nothing was uploaded.';
      case 'http-429':
        return 'Hugging Face is rate limiting. Backup will try again later.';
      case 'unavailable':
        return 'Backup is not available in this build.';
      default:
        return 'The request failed ($stage). Nothing was marked as backed up.';
    }
  }

  @override
  String toString() => stage;
}
