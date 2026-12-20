// Part of the Aves-based gallery fork.
//
// Manages the bundled on-device upscaling model (RealESRGAN x4v3).
//
// The APK asset is the master copy: the model is copied out of the APK into app
// storage on first use, and deleting it removes only that working copy. Restore
// copies it back from the APK, so restore never needs a network connection.

import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:crypto/crypto.dart';
import 'package:flutter/services.dart' show rootBundle;
import 'package:path/path.dart' as p;
import 'package:path_provider/path_provider.dart';

enum UpscaleModelStatus {
  /// Working copy present, verified, and current with the bundled version.
  installed,

  /// No working copy: upscaling is unavailable until it is restored.
  missing,

  /// Working copy present but older than the version bundled in this APK.
  updateAvailable,

  /// A copy or verification is running right now.
  working,

  /// The last copy or verification did not finish; the previous state is kept.
  failed,
}

class UpscaleModelState {
  final UpscaleModelStatus status;
  final String? error;

  const UpscaleModelState(this.status, {this.error});

  bool get canUpscale => status == UpscaleModelStatus.installed || status == UpscaleModelStatus.updateAvailable;
}

class UpscaleModelManager {
  UpscaleModelManager._();

  static final UpscaleModelManager instance = UpscaleModelManager._();

  /// Asset inside the APK. This is the master copy and cannot be deleted.
  static const String assetPath = 'assets/models/realesrgan_x4v3.ort';

  /// Version of the model bundled in this APK. Bump when the asset changes, so
  /// an installed copy from an older APK is reported as an update.
  static const int bundledVersion = 1;

  static const String fileName = 'realesrgan_x4v3.ort';
  static const String displayName = 'RealESRGAN x4v3';
  static const int bundledByteSize = 2621440;
  static const String bundledSha256 = '8dbd9c316f436c6e1d35a11ed29dbea0ce8f5b5b3ef082c9358ec93603a0398b';

  static const String _recordFileName = 'upscale_model.json';

  final StreamController<UpscaleModelState> _states = StreamController<UpscaleModelState>.broadcast();
  UpscaleModelState _state = const UpscaleModelState(UpscaleModelStatus.missing);

  Stream<UpscaleModelState> get states => _states.stream;
  UpscaleModelState get state => _state;

  Future<Directory> _modelDir() async {
    final base = await getApplicationSupportDirectory();
    final dir = Directory(p.join(base.path, 'models'));
    if (!await dir.exists()) {
      await dir.create(recursive: true);
    }
    return dir;
  }

  Future<File> modelFile() async => File(p.join((await _modelDir()).path, fileName));

  Future<File> _recordFile() async => File(p.join((await _modelDir()).path, _recordFileName));

  void _emit(UpscaleModelState state) {
    _state = state;
    if (!_states.isClosed) {
      _states.add(state);
    }
  }

  /// Reads the installed state. Verifies the working copy against the recorded
  /// checksum; a working copy that fails verification counts as missing, because
  /// upscaling on a truncated model would fail at the end of a long run.
  Future<UpscaleModelState> refresh() async {
    try {
      final file = await modelFile();
      if (!await file.exists()) {
        _emit(const UpscaleModelState(UpscaleModelStatus.missing));
        return _state;
      }
      final record = await _readRecord();
      if (record == null) {
        // Copy exists without a record: treat as unusable rather than trusting it.
        _emit(const UpscaleModelState(UpscaleModelStatus.missing));
        return _state;
      }
      final digest = await _sha256Of(file);
      if (digest != record.sha256) {
        _emit(const UpscaleModelState(UpscaleModelStatus.missing, error: 'checksum mismatch'));
        return _state;
      }
      if (record.version < bundledVersion) {
        _emit(const UpscaleModelState(UpscaleModelStatus.updateAvailable));
        return _state;
      }
      _emit(const UpscaleModelState(UpscaleModelStatus.installed));
      return _state;
    } catch (e) {
      _emit(UpscaleModelState(UpscaleModelStatus.failed, error: e.toString()));
      return _state;
    }
  }

  /// Copies the model out of the APK. Works offline. Safe to call when the model
  /// is already installed and current: it does nothing.
  Future<UpscaleModelState> ensureInstalled({bool force = false}) async {
    final current = await refresh();
    if (!force && current.status == UpscaleModelStatus.installed) {
      return current;
    }
    _emit(const UpscaleModelState(UpscaleModelStatus.working));
    final file = await modelFile();
    final temp = File('${file.path}.part');
    try {
      final data = await rootBundle.load(assetPath);
      await temp.writeAsBytes(data.buffer.asUint8List(data.offsetInBytes, data.lengthInBytes), flush: true);
      final digest = await _sha256Of(temp);
      if (digest != bundledSha256) {
        await temp.delete();
        _emit(const UpscaleModelState(UpscaleModelStatus.failed, error: 'bundled asset checksum mismatch'));
        return _state;
      }
      await temp.rename(file.path);
      await _writeRecord(_ModelRecord(version: bundledVersion, sha256: bundledSha256));
      _emit(const UpscaleModelState(UpscaleModelStatus.installed));
      return _state;
    } catch (e) {
      if (await temp.exists()) {
        await temp.delete();
      }
      // The previous working copy, if any, is untouched.
      final previous = await refresh();
      _emit(UpscaleModelState(
        previous.status == UpscaleModelStatus.missing ? UpscaleModelStatus.failed : previous.status,
        error: e.toString(),
      ));
      return _state;
    }
  }

  /// Removes the working copy only. The model inside the APK is untouched, so
  /// [ensureInstalled] can always bring it back without a network.
  Future<UpscaleModelState> delete() async {
    try {
      final file = await modelFile();
      if (await file.exists()) {
        await file.delete();
      }
      final record = await _recordFile();
      if (await record.exists()) {
        await record.delete();
      }
      _emit(const UpscaleModelState(UpscaleModelStatus.missing));
      return _state;
    } catch (e) {
      _emit(UpscaleModelState(UpscaleModelStatus.failed, error: e.toString()));
      return _state;
    }
  }

  Future<_ModelRecord?> _readRecord() async {
    try {
      final file = await _recordFile();
      if (!await file.exists()) {
        return null;
      }
      final json = jsonDecode(await file.readAsString());
      if (json is! Map) {
        return null;
      }
      final version = json['version'];
      final sha = json['sha256'];
      if (version is! int || sha is! String) {
        return null;
      }
      return _ModelRecord(version: version, sha256: sha);
    } catch (_) {
      return null;
    }
  }

  Future<void> _writeRecord(_ModelRecord record) async {
    final file = await _recordFile();
    await file.writeAsString(jsonEncode({'version': record.version, 'sha256': record.sha256}), flush: true);
  }

  Future<String> _sha256Of(File file) async {
    final digest = await sha256.bind(file.openRead()).first;
    return digest.toString();
  }
}

class _ModelRecord {
  final int version;
  final String sha256;

  const _ModelRecord({required this.version, required this.sha256});
}
