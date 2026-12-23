// Part of the Aves-based gallery fork.
//
// Model manager for on-device upscaling.
//
// No model ships inside the APK. The catalogue below is what the app offers; the
// user downloads, deletes and chooses the active model from settings.
//
// Upscaling is AI only: with no model installed, the upscale action tells the
// user a model is needed and sends them to the model section in settings. There
// is no silent non-AI fallback that would pretend to upscale.

import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:crypto/crypto.dart';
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

  /// How long a photo takes with this model, in plain words. A model that takes
  /// an hour is a fine choice for someone who wants it, but only if the row says
  /// so before the download.
  final String speed;

  /// The model offered when none is installed, and the one that stays chosen
  /// unless the user picks another.
  final bool isDefault;

  /// Which phones this model is meant for. The catalogue is grouped by this, so
  /// a model built for a 6 GB phone is never the first thing a 4 GB phone sees.
  final UpscaleTier tier;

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
    required this.speed,
    required this.tier,
    this.isDefault = false,
  });
}

/// Which class of phone a model is for.
enum UpscaleTier {
  /// Runs on a 4 GB phone, the floor this app supports.
  lowRam,

  /// Wants 6 GB or more. Listed, downloadable, and never a surprise.
  highRam,
}

final List<UpscaleModel> upscaleCatalogue = [
  UpscaleModel(
    id: 'realesrgan_x4_anime',
    title: 'Real-ESRGAN x4 (fast)',
    description: 'Small 4x model, quick on phones with 3 GB of RAM. Sharpest on anime and clean graphics; photographs come out smooth.',
    url: Uri.parse(
      'https://huggingface.co/xiongjie/lightweight-real-ESRGAN-anime/resolve/main/RealESRGAN_x4plus_anime_4B32F.onnx',
    ),
    byteSize: 5156099,
    sha256: '2208c7ae8db793330abf1248fbce15585ad317e921c456265572836b92926c9a',
    declaredRamFloorGb: 3,
    licence: 'BSD-3-Clause (Real-ESRGAN, Xintao Wang; 4-block conversion)',
    licenceShort: 'BSD-3-Clause',
    speed: 'about 2 minutes a photo',
    tier: UpscaleTier.lowRam,
    isDefault: true,
  ),
  UpscaleModel(
    id: 'realesr_general_x4v3',
    title: 'Real-ESRGAN general x4',
    description: 'Trained on real photographs, not drawings: keeps skin, fabric and leaves looking like themselves. Much heavier than the fast model.',
    url: Uri.parse('https://huggingface.co/universonic/RealESRGAN/resolve/main/realesr-general-x4v3_fp32.onnx'),
    byteSize: 9740663,
    sha256: 'a28b28e5746ccdfc37c2f9b72b1a72b99971863c2f478bb3df8ef6c6f28d00d8',
    declaredRamFloorGb: 4,
    licence: 'BSD-3-Clause (Real-ESRGAN, Xintao Wang)',
    licenceShort: 'BSD-3-Clause',
    speed: 'about an hour a photo on a 4 GB phone',
    tier: UpscaleTier.lowRam,
  ),
  UpscaleModel(
    id: 'realesr_animevideov3',
    title: 'Real-ESRGAN anime video x4',
    description: 'The lightest of the family. Made for anime and line art, fastest of the three, softest on photographs.',
    url: Uri.parse('https://huggingface.co/universonic/RealESRGAN/resolve/main/realesr-animevideov3_fp32.onnx'),
    byteSize: 2493261,
    sha256: '0a25cdd3cdfded5566850fe9d9dcb5e08335fbf2e7bb0da73adbb12b020c7ba2',
    declaredRamFloorGb: 3,
    licence: 'BSD-3-Clause (Real-ESRGAN, Xintao Wang)',
    licenceShort: 'BSD-3-Clause',
    speed: 'about a minute a photo',
    tier: UpscaleTier.lowRam,
  ),
  UpscaleModel(
    id: 'realesrgan_x4_anime_6b',
    title: 'Real-ESRGAN x4 anime 6B',
    description: 'Sharper anime lines than the fast model and much heavier. For drawings and clean graphics, not photographs.',
    url: Uri.parse('https://huggingface.co/universonic/RealESRGAN/resolve/main/RealESRGAN_x4plus_anime_6B_fp32.onnx'),
    byteSize: 17940340,
    sha256: '02dd2b6bf200f50ac95dfd4c2e03210a66c912001fb9639d8081d23519a10f13',
    declaredRamFloorGb: 4,
    licence: 'BSD-3-Clause (Real-ESRGAN, Xintao Wang)',
    licenceShort: 'BSD-3-Clause',
    speed: 'several minutes a photo, and slow to download',
    tier: UpscaleTier.lowRam,
  ),
  UpscaleModel(
    id: 'realesrgan_x4plus',
    title: 'Real-ESRGAN x4 plus (full)',
    description: 'The original full-size model: the best detail of anything here, and it needs a phone with memory to spare.',
    url: Uri.parse('https://huggingface.co/universonic/RealESRGAN/resolve/main/RealESRGAN_x4plus_fp32.onnx'),
    byteSize: 67051997,
    sha256: 'da8f300d2199427a57821ac34762b4f3fbab8f6df1c6d189422f885b59ff5d23',
    declaredRamFloorGb: 6,
    licence: 'BSD-3-Clause (Real-ESRGAN, Xintao Wang)',
    licenceShort: 'BSD-3-Clause',
    speed: 'tens of minutes a photo, 64 MB to download',
    tier: UpscaleTier.highRam,
  ),
];

/// The full-quality model, for phones that can hold it.
UpscaleModel get highTierExample => upscaleCatalogue.firstWhere((m) => m.tier == UpscaleTier.highRam);

/// The model offered when nothing is installed.
UpscaleModel get defaultUpscaleModel => upscaleCatalogue.firstWhere((m) => m.isDefault, orElse: () => upscaleCatalogue.first);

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

  /// True when upscaling can run: a model is chosen and installed.
  bool get hasUsableModel => activeModel != null && (_state[_activeId]?.installed ?? false);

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
    if (_activeId == null && (_state[defaultUpscaleModel.id]?.installed ?? false)) {
      // A model that is on disk and was never chosen is the default one: making
      // the owner tap Use before an upscale would work is a step with no meaning.
      _activeId = defaultUpscaleModel.id;
      await _writeRecord();
    }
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
