// Part of the Aves-based gallery fork.
//
// The in-app editor. Opened from the viewer's Edit action instead of Aves'
// intent handoff to other apps.
//
// Tools that exist today: Compress (real, runs the vendored Android code) and
// Upscale (needs a downloaded model; without one this screen sends the user to
// the model section). Anything not implemented is not shown - no placeholder
// buttons.

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';

import 'package:aves/l10ngen/app_localizations.dart';
import 'package:aves/model/entry/entry.dart';
import 'package:aves/model/entry/extensions/images.dart';
import 'package:aves/model/entry/extensions/props.dart';
import 'package:aves/services/media/editor_channel.dart';
import 'package:aves/services/upscale_model_manager.dart';
import 'package:aves/view/refra/refra_theme.dart';
import 'package:aves/widgets/editor/photo_editor.dart';
import 'package:aves/widgets/settings/models/upscale_models_page.dart';

class EditorPage extends StatefulWidget {
  final AvesEntry entry;

  const EditorPage({super.key, required this.entry});

  @override
  State<EditorPage> createState() => _EditorPageState();
}

class _EditorPageState extends State<EditorPage> {
  static const List<int> _targetSizes = [500000, 1000000, 2000000, 4000000];

  /// Scale of the catalogue model (RealESRGAN x4v3).
  static const int _upscaleScale = 4;

  int _targetBytes = 1000000;
  bool _busy = false;
  double? _upscaleProgress;
  CompressResult? _lastResult;
  UpscaleResult? _lastUpscale;
  TrimResult? _lastTrim;
  int? _lastTrimRequestedMs;
  RangeValues? _trimRange;
  String? _error;

  int get _durationMs => widget.entry.durationMillis ?? 0;

  /// The range the user is trimming to. Defaults to dropping a second at each
  /// end when the clip is long enough to afford it.
  RangeValues get _effectiveRange {
    final existing = _trimRange;
    if (existing != null) return existing;
    final total = _durationMs.toDouble();
    if (total > 4000) return RangeValues(1000, total - 1000);
    return RangeValues(0, total);
  }

  String _formatDuration(int millis) {
    final total = (millis / 1000).round();
    final minutes = total ~/ 60;
    final seconds = total % 60;
    return '$minutes:${seconds.toString().padLeft(2, '0')}';
  }

  Future<void> _trim() async {
    final range = _effectiveRange;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final result = await EditorChannel.trim(
        uri: widget.entry.uri,
        name: _baseName,
        startMs: range.start.round(),
        endMs: range.end.round(),
      );
      if (!mounted) {
        return;
      }
      setState(() {
        _lastTrim = result;
        _lastTrimRequestedMs = range.start.round();
      });
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Saved ${_formatSize(result.bytes)} to Pictures/Memoria')),
      );
    } on EditorException catch (e) {
      if (mounted) {
        setState(() => _error = e.message);
      }
    } finally {
      if (mounted) {
        setState(() => _busy = false);
      }
    }
  }

  String _formatSize(int bytes) {
    if (bytes < 1024 * 1024) {
      return '${(bytes / 1024).round()} KB';
    }
    return '${(bytes / (1024 * 1024)).toStringAsFixed(1)} MB';
  }

  String _targetLabel(int bytes) => switch (bytes) {
        _ when !_targetSizes.contains(bytes) => 'Custom · ${(bytes / 1000).round()} KB',
        500000 => 'Small · 500 KB',
        1000000 => 'Balanced · 1 MB',
        2000000 => 'High · 2 MB',
        _ => 'Best · 4 MB',
      };

  // Below this a photo stops being a photo. The number comes from measuring
  // the encoder on this material, not from a guess: see the pass notes.
  static const int minTargetBytes = 15000;

  Future<void> _pickTarget() async {
    final picked = await showModalBottomSheet<int>(
      context: context,
      showDragHandle: true,
      builder: (context) => SafeArea(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            for (final size in _targetSizes)
              ListTile(
                title: Text(_targetLabel(size)),
                trailing: size == _targetBytes ? const Icon(Icons.check) : null,
                onTap: () => Navigator.of(context).pop(size),
              ),
            const Divider(height: 1),
            ListTile(
              leading: const Icon(Icons.tune),
              title: const Text('Custom size'),
              subtitle: Text('Type or slide any size from ${minTargetBytes ~/ 1000} KB up'),
              trailing: _targetSizes.contains(_targetBytes) ? null : const Icon(Icons.check),
              onTap: () async {
                Navigator.of(context).pop();
                final custom = await _askCustomTarget();
                if (custom != null && mounted) {
                  setState(() => _targetBytes = custom);
                }
              },
            ),
          ],
        ),
      ),
    );
    if (picked != null && mounted) {
      setState(() => _targetBytes = picked);
    }
  }

  /// An exact target size, typed or slid. The floor is the point where a photo
  /// stops being recognisable, not an arbitrary round number.
  Future<int?> _askCustomTarget() async {
    final controller = TextEditingController(text: (_targetBytes / 1000).round().toString());
    var value = (_targetBytes / 1000).clamp(minTargetBytes / 1000, 4000).toDouble();
    final result = await showDialog<int>(
      context: context,
      builder: (context) => StatefulBuilder(
        builder: (context, setDialogState) => AlertDialog(
          title: const Text('Target size'),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              TextField(
                controller: controller,
                keyboardType: TextInputType.number,
                decoration: const InputDecoration(labelText: 'Size in KB', suffixText: 'KB'),
                onChanged: (text) {
                  final parsed = int.tryParse(text);
                  if (parsed == null) return;
                  setDialogState(() => value = parsed.clamp(minTargetBytes / 1000, 4000).toDouble());
                },
              ),
              const SizedBox(height: 16),
              Slider(
                value: value,
                min: minTargetBytes / 1000,
                max: 4000,
                divisions: 4000 - (minTargetBytes ~/ 1000),
                label: '${value.round()} KB',
                onChanged: (v) => setDialogState(() {
                  value = v;
                  controller.text = v.round().toString();
                }),
              ),
              Text(
                'Smallest usable is about ${minTargetBytes ~/ 1000} KB: below that the photo is a thumbnail.',
                style: Theme.of(context).textTheme.bodySmall,
              ),
            ],
          ),
          actions: [
            TextButton(onPressed: () => Navigator.of(context).pop(), child: const Text('Cancel')),
            FilledButton(
              onPressed: () => Navigator.of(context).pop((value * 1000).round()),
              child: const Text('Use this size'),
            ),
          ],
        ),
      ),
    );
    controller.dispose();
    return result;
  }

  String _summaryLine() {
    final entry = widget.entry;
    final parts = <String>[
      entry.mimeType,
      _formatSize(entry.sizeBytes ?? 0),
      if (entry.width != null && entry.height != null) '${entry.width} × ${entry.height}',
    ];
    return parts.join(' · ');
  }

  String get _baseName {
    final title = widget.entry.bestTitle ?? widget.entry.mimeType;
    final dot = title.lastIndexOf('.');
    return dot > 0 ? title.substring(0, dot) : title;
  }

  Future<void> _compress() async {
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final result = await EditorChannel.compress(
        uri: widget.entry.uri,
        name: _baseName,
        maxBytes: _targetBytes,
      );
      if (!mounted) {
        return;
      }
      setState(() => _lastResult = result);
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Saved ${_formatSize(result.bytes)} to Pictures/Memoria')),
      );
    } on EditorException catch (e) {
      if (!mounted) {
        return;
      }
      setState(() => _error = e.message);
      // The error card lives below the sections, so on a phone it can sit under
      // the fold: a failed compress used to look like nothing happening at all.
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('Could not compress: ${e.message}')));
    } on Object catch (e) {
      if (!mounted) {
        return;
      }
      setState(() => _error = e.toString());
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('Could not compress: $e')));
    } finally {
      if (mounted) {
        setState(() => _busy = false);
      }
    }
  }

  Future<void> _upscale() async {
    final manager = UpscaleModelManager.instance;
    await manager.refresh();
    if (!mounted) {
      return;
    }
    if (!manager.hasUsableModel) {
      final goToModels = await showDialog<bool>(
        context: context,
        builder: (context) => AlertDialog(
          title: const Text('A model is needed'),
          content: const Text('Upscaling runs on a downloaded model. Download one, then come back.'),
          actions: [
            TextButton(onPressed: () => Navigator.of(context).pop(false), child: const Text('Not now')),
            FilledButton(onPressed: () => Navigator.of(context).pop(true), child: const Text('Open models')),
          ],
        ),
      );
      if (goToModels == true && mounted) {
        await Navigator.of(context).push(MaterialPageRoute(builder: (_) => const UpscaleModelsPage()));
      }
      return;
    }
    final model = manager.activeModel!;
    final modelFile = await manager.fileFor(model);
    if (!mounted) {
      return;
    }
    setState(() {
      _busy = true;
      _upscaleProgress = 0;
      _error = null;
    });
    try {
      final result = await EditorChannel.upscale(
        uri: widget.entry.uri,
        name: _baseName,
        modelPath: modelFile.path,
        scale: _upscaleScale,
        onProgress: (progress) {
          if (mounted) {
            setState(() => _upscaleProgress = progress);
          }
        },
      );
      if (!mounted) {
        return;
      }
      setState(() => _lastUpscale = result);
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Saved ${result.width}x${result.height} PNG to Pictures/Memoria')),
      );
    } on EditorException catch (e) {
      if (!mounted) {
        return;
      }
      setState(() => _error = e.message);
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('Could not upscale: ${e.message}')));
    } on Object catch (e) {
      if (!mounted) {
        return;
      }
      setState(() => _error = e.toString());
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('Could not upscale: $e')));
    } finally {
      if (mounted) {
        setState(() {
          _busy = false;
          _upscaleProgress = null;
        });
      }
    }
  }

  Widget _toolTile({required IconData icon, required String label, required VoidCallback? onTap, String? note, double? progress}) {
    final theme = Theme.of(context);
    final enabled = onTap != null;
    return InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(RefraRadii.large),
      child: Padding(
        padding: const EdgeInsets.symmetric(
          horizontal: RefraSpacing.medium,
          vertical: RefraSpacing.medium,
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Icon(icon, color: enabled ? theme.colorScheme.primary : theme.disabledColor),
                const SizedBox(width: RefraSpacing.medium),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(label, style: theme.textTheme.titleMedium),
                      if (note != null)
                        Text(note, style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
                    ],
                  ),
                ),
                if (enabled && progress == null) const Icon(Icons.chevron_right),
              ],
            ),
            if (progress != null) ...[
              const SizedBox(height: RefraSpacing.small),
              ClipRRect(
                borderRadius: BorderRadius.circular(RefraRadii.extraSmall),
                child: LinearProgressIndicator(
                  value: progress > 0 ? progress : null,
                  minHeight: 3,
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }

  /// One card for a finished job: what changed, by how much, and where it went.
  Widget _resultCard({
    required String title,
    required String detail,
    required String path,
    required bool positive,
  }) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: RefraSpacing.screenHorizontal),
      child: Material(
        color: theme.colorScheme.surfaceContainer,
        borderRadius: BorderRadius.circular(RefraRadii.extraLarge),
        child: Padding(
          padding: const EdgeInsets.all(RefraSpacing.medium),
          child: Row(
            children: [
              Icon(
                positive ? Icons.check_circle_outline : Icons.info_outline,
                color: theme.colorScheme.primary,
              ),
              const SizedBox(width: RefraSpacing.medium),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(title, style: theme.textTheme.titleSmall),
                    const SizedBox(height: 2),
                    Text(detail, style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
                    Text(path, style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant), maxLines: 1, overflow: TextOverflow.ellipsis),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final entry = widget.entry;
    // Photos get the full editor; the sections below are the video tools.
    if (!entry.isVideo) {
      return PhotoEditorPage(entry: entry);
    }
    final base = Theme.of(context);
    // The editor family is a dark stage whatever the app theme is, exactly like
    // the photo editor: pushed routes were rendering this page light inside a
    // dark app.
    final theme = base.copyWith(
      colorScheme: ColorScheme.fromSeed(seedColor: base.colorScheme.primary, brightness: Brightness.dark),
      scaffoldBackgroundColor: const Color(0xFF0A0A0D),
    );
    // The editor is pushed on the root navigator from the viewer, which does not
    // carry the app's localizations with it: without this the AppBar throws
    // "No MaterialLocalizations found" and the screen is an error page.
    return Localizations(
      locale: Localizations.maybeLocaleOf(context) ?? const Locale('en'),
      delegates: const [
        ...AppLocalizations.localizationsDelegates,
        ...GlobalMaterialLocalizations.delegates,
      ],
      child: Theme(
        data: theme,
        child: Scaffold(
      appBar: AppBar(
        leadingWidth: 64,
        leading: Padding(
          padding: const EdgeInsets.only(left: 8, right: 4),
          child: Material(
            color: theme.colorScheme.surfaceContainerHigh,
            shape: const CircleBorder(),
            clipBehavior: Clip.antiAlias,
            child: IconButton(
              icon: const Icon(Icons.arrow_back),
              onPressed: () => Navigator.of(context).maybePop(),
            ),
          ),
        ),
        title: Text(
          entry.bestTitle ?? '',
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
        ),
      ),
      body: ListView(
        padding: const EdgeInsets.only(top: RefraSpacing.large),
        children: [
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: RefraSpacing.screenHorizontal),
            child: Material(
              color: theme.colorScheme.surfaceContainer,
              borderRadius: BorderRadius.circular(RefraRadii.extraLarge),
              child: Padding(
                padding: const EdgeInsets.all(RefraSpacing.medium),
                child: Row(
                  children: [
                    ClipRRect(
                      borderRadius: BorderRadius.circular(RefraRadii.large),
                      child: SizedBox(
                        width: 64,
                        height: 64,
                        child: entry.isVideo
                            ? Icon(Icons.videocam_outlined, color: theme.colorScheme.primary)
                            : Image(
                                image: entry.getThumbnail(extent: 128),
                                fit: BoxFit.cover,
                                errorBuilder: (context, error, stack) => Icon(Icons.image_outlined, color: theme.colorScheme.primary),
                              ),
                      ),
                    ),
                    const SizedBox(width: RefraSpacing.medium),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            entry.bestTitle ?? '',
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: theme.textTheme.titleMedium,
                          ),
                          const SizedBox(height: 2),
                          Text(
                            _summaryLine(),
                            style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant),
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),
          const SizedBox(height: RefraSpacing.large),
          if (entry.isVideo)
            RefraSection(
              title: 'Trim',
              children: [
                if (_durationMs <= 0)
                  const ListTile(
                    title: Text('Duration unknown'),
                    subtitle: Text('This video reports no length, so it cannot be trimmed here.'),
                  )
                else ...[
                  Padding(
                    padding: const EdgeInsets.fromLTRB(RefraSpacing.medium, RefraSpacing.medium, RefraSpacing.medium, 0),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          'Keep ${_formatDuration(_effectiveRange.start.round())} – ${_formatDuration(_effectiveRange.end.round())} of ${_formatDuration(_durationMs)}',
                          style: theme.textTheme.titleMedium,
                        ),
                        RangeSlider(
                          values: _effectiveRange,
                          max: _durationMs.toDouble(),
                          labels: RangeLabels(
                            _formatDuration(_effectiveRange.start.round()),
                            _formatDuration(_effectiveRange.end.round()),
                          ),
                          onChanged: _busy
                              ? null
                              : (values) {
                                  if (values.end - values.start < 500) return;
                                  setState(() => _trimRange = values);
                                },
                        ),
                      ],
                    ),
                  ),
                  _toolTile(
                    icon: Icons.content_cut,
                    label: 'Save trimmed copy',
                    note: _busy ? 'Trimming…' : 'Lossless copy to Pictures/Memoria',
                    onTap: _busy ? null : _trim,
                    progress: _busy ? 0 : null,
                  ),
                ],
              ],
            )
          else ...[
          RefraSection(
            title: 'Compress',
            children: [
              ListTile(
                title: const Text('Target size'),
                subtitle: Text(_targetLabel(_targetBytes)),
                trailing: const Icon(Icons.chevron_right),
                onTap: _busy ? null : _pickTarget,
              ),
              _toolTile(
                icon: Icons.compress,
                label: 'Compress',
                note: _busy ? 'Working…' : 'Saves a copy to Pictures/Memoria',
                onTap: _busy ? null : _compress,
                progress: _busy ? 0 : null,
              ),
            ],
          ),
          RefraSection(
            title: 'Upscale',
            children: [
              _toolTile(
                icon: Icons.hd_outlined,
                label: 'Upscale',
                note: _upscaleProgress != null
                    ? 'Upscaling: ${(_upscaleProgress! * 100).round()}%'
                    : '${_upscaleScale}× with a downloaded model',
                onTap: _busy ? null : _upscale,
                progress: _upscaleProgress,
              ),
            ],
          ),
          ],
          if (_error != null)
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: RefraSpacing.screenHorizontal),
              child: Text(_error!, style: theme.textTheme.bodyMedium?.copyWith(color: theme.colorScheme.error)),
            ),
          if (_lastResult != null) ...[
            _resultCard(
              title: 'Compressed copy saved',
              detail: _compressDetail(_lastResult!),
              path: 'Pictures/Memoria',
              positive: true,
            ),
            const SizedBox(height: RefraSpacing.small),
          ],
          if (_lastTrim != null) ...[
            _resultCard(
              title: 'Trimmed copy saved',
              detail: '${_formatDuration(_lastTrim!.durationMs)} · ${_formatSize(_lastTrim!.bytes)} · starts at ${_formatDuration(_lastTrim!.startMs)}',
              path: 'Pictures/Memoria',
              positive: true,
            ),
            if (_lastTrimRequestedMs != null && _lastTrim!.startMs + 300 < _lastTrimRequestedMs!)
              Padding(
                padding: const EdgeInsets.only(top: RefraSpacing.small, left: RefraSpacing.screenHorizontal, right: RefraSpacing.screenHorizontal),
                child: Text(
                  'Starts at ${_formatDuration(_lastTrim!.startMs)}. Lossless cuts start at the nearest point the video can be cut cleanly, so the copy can be a little longer than the range you picked.',
                  style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant),
                ),
              ),
          ],
          if (_lastUpscale != null)
            _resultCard(
              title: 'Upscaled copy saved',
              detail:
                  '${_lastUpscale!.width} × ${_lastUpscale!.height} · ${_formatSize(_lastUpscale!.bytes)} · ${_lastUpscale!.scale}× · was ${_formatSize(entry.sizeBytes ?? 0)}',
              path: 'Pictures/Memoria',
              positive: true,
            ),
        ],
      ),
      ),
      ),
    );
  }

  String _compressDetail(CompressResult result) {
    final before = widget.entry.sizeBytes ?? 0;
    final saved = before > 0 ? ((before - result.bytes) / before * 100).round() : 0;
    final delta = saved > 0 ? ' · $saved% smaller' : '';
    return '${_formatSize(before)} → ${_formatSize(result.bytes)}$delta · ${result.width} × ${result.height}';
  }
}
