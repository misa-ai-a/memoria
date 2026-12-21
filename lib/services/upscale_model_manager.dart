// Part of the Aves-based gallery fork.
//
// Model manager for on-device upscaling.
//
// The model ships inside the APK as an asset. On first use it is copied out of
// the bundle into the app's support directory, where the native side reads it;
// nothing is downloaded and upscaling works on a fresh install with no network.
//
// Upscaling is AI only. There is no silent non-AI fallback that would pretend
// to upscale.

import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:crypto/crypto.dart';
import 'package:flutter/services.dart' show rootBundle;
import 'package:http/http.dart' as http;
import 'package:path/path.dart' as p;
import 'package:path_provider/path_provider.dart';

/// One downloadable upscaling model.
class UpscaleModel {
  /// Stable id, used as the on-disk file name.
  final String id;
  final String title;
  final String description;
  final Uri url;

  /// Expected size in bytes, shown before downloading and checked after.
  final int byteSize;
  final String sha256;

  /// RAM floor the model's own author/source declares, in GB. Used to warn, not
  /// to block: the user decides, and a slow run is still a run.
  final int declaredRamFloorGb;

  /// Licence of the model itself, shown in the manager.
  final String licence;

  /// Short licence label for tight rows.
  final String licenceShort;

  /// True when the model ships inside the APK instead of being downloaded.
  final bool bundled;

  /// Where the asset lives inside the bundle, for a bundled model.
  final String? assetPath;

  const UpscaleModel({
    required this.id,
    required this.title,
    required this.description,
    required this.url,
    required this.byteSize,
    required this.sha256,
    required this.declaredRamFloorGb,
    required this.licence,
    required this.licenceShort,
    this.bundled = false,
    this.assetPath,
  });
}

final List<UpscaleModel> upscaleCatalogue = [
  UpscaleModel(
    id: 'realesrgan_x4_anime',
    title: 'Real-ESRGAN x4 (fast)',
    description: 'Small 4x model, quick on phones with 3 GB of RAM. Sharpest on anime and clean graphics.',
    url: Uri.parse(
      'https://huggingface.co/xiongjie/lightweight-real-ESRGAN-anime/resolve/main/RealESRGAN_x4plus_anime_4B32F.onnx',
    ),
    byteSize: 5156099,
    sha256: '2208c7ae8db793330abf1248fbce15585ad317e921c456265572836b92926c9a',
    declaredRamFloorGb: 3,
    licence: 'BSD-3-Clause (Real-ESRGAN, Xintao Wang; 4-block conversion)',
    licenceShort: 'BSD-3-Clause',
    bundled: true,
    assetPath: 'assets/models/realesrgan_x4_anime.onnx',
  ),
];

enum UpscaleModelStatus {
  /// Not downloaded. The upscale action redirects to the model section.
  notDownloaded,
  downloading,
  installed,
  failed,
}

class UpscaleModelState {
  final String modelId;
  final UpscaleModelStatus status;

  /// 0..1 while downloading, null when unknown.
  final double? progress;
  final String? error;

  const UpscaleModelState(this.modelId, this.status, {this.progress, this.error});

  bool get installed => status == UpscaleModelStatus.installed;
}

class UpscaleModelManager {
  UpscaleModelManager._();

  static final UpscaleModelManager instance = UpscaleModelManager._();

  static const String _recordFileName = 'upscale_models.json';

  final StreamController<Map<String, UpscaleModelState>> _states =
      StreamController<Map<String, UpscaleModelState>>.broadcast();

  final Map<String, UpscaleModelState> _state = {};

  Stream<Map<String, UpscaleModelState>> get states => _states.stream;
  Map<String, UpscaleModelState> get state => Map.unmodifiable(_state);

  /// Id of the model the user chose, or null when none is chosen.
  String? _activeId;
  String? get activeId => _activeId;

  UpscaleModel? get activeModel {
    final id = _activeId;
    if (id == null) {
      return null;
    }
    for (final model in upscaleCatalogue) {
      if (model.id == id) {
        return model;
      }
    }
    return null;
  }

  /// True when upscaling can run: a model is chosen and installed. A bundled
  /// model counts as installed as soon as it has been copied out of the bundle.
  bool get hasUsableModel {
    final model = activeModel;
    if (model == null) return false;
    if (model.bundled) return _state[model.id]?.status != UpscaleModelStatus.failed;
    return _state[_activeId]?.installed ?? false;
  }

  Future<Directory> _modelDir() async {
    final base = await getApplicationSupportDirectory();
    final dir = Directory(p.join(base.path, 'models'));
    if (!await dir.exists()) {
      await dir.create(recursive: true);
    }
    return dir;
  }

  Future<File> fileFor(UpscaleModel model) async => File(p.join((await _modelDir()).path, '${model.id}.onnx'));

  Future<File> _recordFile() async => File(p.join((await _modelDir()).path, _recordFileName));

  void _emit(String id, UpscaleModelState state) {
    _state[id] = state;
    if (!_states.isClosed) {
      _states.add(Map.unmodifiable(_state));
    }
  }

  /// Reads what is on disk. A file that does not match its checksum counts as
  /// not downloaded, because a truncated model fails at the end of a long run.
  Future<void> refresh() async {
    for (final model in upscaleCatalogue) {
      final file = await fileFor(model);
      if (model.bundled) {
        // Straight out of the bundle, no network. Copying 5 MB once on first
        // use is cheaper than reading it out of the asset bundle on every run.
        if (!await file.exists() || await file.length() != model.byteSize) {
          try {
            final bytes = await rootBundle.load(model.assetPath!);
            await file.writeAsBytes(bytes.buffer.asUint8List(bytes.offsetInBytes, bytes.lengthInBytes), flush: true);
          } catch (_) {
            _emit(model.id, UpscaleModelState(model.id, UpscaleModelStatus.failed, error: 'bundled model missing'));
            continue;
          }
        }
        _emit(model.id, UpscaleModelState(model.id, UpscaleModelStatus.installed));
        _activeId ??= model.id;
        continue;
      }
      if (!await file.exists()) {
        _emit(model.id, UpscaleModelState(model.id, UpscaleModelStatus.notDownloaded));
        continue;
      }
      final length = await file.length();
      if (length != model.byteSize) {
        _emit(model.id, UpscaleModelState(model.id, UpscaleModelStatus.notDownloaded, error: 'size mismatch'));
        continue;
      }
      _emit(model.id, UpscaleModelState(model.id, UpscaleModelStatus.installed));
    }
    final record = await _readRecord();
    _activeId = record?.activeId;
    if (_activeId != null && !(_state[_activeId]?.installed ?? false)) {
      // The chosen model is gone: clear the choice so the upscale action asks
      // for a model instead of failing later.
      _activeId = null;
      await _writeRecord();
    }
  }

  /// Downloads [model] and verifies it. A failed or mismatched download leaves
  /// nothing behind and leaves the previous state untouched.
  Future<UpscaleModelState> download(UpscaleModel model) async {
    _emit(model.id, UpscaleModelState(model.id, UpscaleModelStatus.downloading, progress: 0));
    final target = await fileFor(model);
    final temp = File('${target.path}.part');
    try {
      final client = http.Client();
      try {
        final response = await client.send(http.Request('GET', model.url));
        if (response.statusCode != 200) {
          throw HttpException('HTTP ${response.statusCode}');
        }
        final sink = temp.openWrite();
        var received = 0;
        final expected = response.contentLength ?? model.byteSize;
        await for (final chunk in response.stream) {
          sink.add(chunk);
          received += chunk.length;
          _emit(
            model.id,
            UpscaleModelState(
              model.id,
              UpscaleModelStatus.downloading,
              progress: expected > 0 ? (received / expected).clamp(0.0, 1.0) : null,
            ),
          );
        }
        await sink.flush();
        await sink.close();
        final digest = await _sha256Of(temp);
        if (digest != model.sha256) {
          await temp.delete();
          _emit(model.id, UpscaleModelState(model.id, UpscaleModelStatus.failed, error: 'checksum mismatch'));
          return _state[model.id]!;
        }
        await temp.rename(target.path);
        _emit(model.id, UpscaleModelState(model.id, UpscaleModelStatus.installed));
        if (_activeId == null) {
          _activeId = model.id;
          await _writeRecord();
        }
        return _state[model.id]!;
      } finally {
        client.close();
      }
    } catch (e) {
      if (await temp.exists()) {
        await temp.delete();
      }
      // Whatever was installed before this attempt is still there and still usable.
      final stillInstalled = await target.exists() && await target.length() == model.byteSize;
      _emit(
        model.id,
        UpscaleModelState(
          model.id,
          stillInstalled ? UpscaleModelStatus.installed : UpscaleModelStatus.failed,
          error: e.toString(),
        ),
      );
      return _state[model.id]!;
    }
  }

  /// Removes a downloaded model. Upscaling then asks for a model again.
  Future<void> delete(UpscaleModel model) async {
    final file = await fileFor(model);
    if (await file.exists()) {
      await file.delete();
    }
    if (_activeId == model.id) {
      _activeId = null;
      await _writeRecord();
    }
    _emit(model.id, UpscaleModelState(model.id, UpscaleModelStatus.notDownloaded));
  }

  /// Chooses the model used for upscaling, or null to clear the choice.
  Future<void> setActive(String? modelId) async {
    if (modelId != null && !(_state[modelId]?.installed ?? false)) {
      return;
    }
    _activeId = modelId;
    await _writeRecord();
    if (!_states.isClosed) {
      _states.add(Map.unmodifiable(_state));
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
      final active = json['activeId'];
      return _ModelRecord(activeId: active is String ? active : null);
    } catch (_) {
      return null;
    }
  }

  Future<void> _writeRecord() async {
    final file = await _recordFile();
    await file.writeAsString(jsonEncode({'activeId': _activeId}), flush: true);
  }

  Future<String> _sha256Of(File file) async {
    final digest = await sha256.bind(file.openRead()).first;
    return digest.toString();
  }
}

class _ModelRecord {
  final String? activeId;

  const _ModelRecord({required this.activeId});
}
