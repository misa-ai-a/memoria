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

import 'package:aves/model/entry/entry.dart';
import 'package:aves/model/entry/extensions/images.dart';
import 'package:aves/model/entry/extensions/props.dart';
import 'package:aves/services/media/editor_channel.dart';
import 'package:aves/services/upscale_model_manager.dart';
import 'package:aves/view/refra/refra_theme.dart';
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
  String? _error;

  String _formatSize(int bytes) {
    if (bytes < 1024 * 1024) {
      return '${(bytes / 1024).round()} KB';
    }
    return '${(bytes / (1024 * 1024)).toStringAsFixed(1)} MB';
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
        SnackBar(content: Text('Saved ${_formatSize(result.bytes)} to Pictures/Aves')),
      );
    } on EditorException catch (e) {
      if (!mounted) {
        return;
      }
      setState(() => _error = e.message);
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
        SnackBar(content: Text('Saved ${result.width}x${result.height} PNG to Pictures/Aves')),
      );
    } on EditorException catch (e) {
      if (!mounted) {
        return;
      }
      setState(() => _error = e.message);
    } finally {
      if (mounted) {
        setState(() {
          _busy = false;
          _upscaleProgress = null;
        });
      }
    }
  }

  Widget _toolTile({required IconData icon, required String label, required VoidCallback? onTap, String? note}) {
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
        child: Row(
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
            if (enabled) const Icon(Icons.chevron_right),
          ],
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final entry = widget.entry;
    final theme = Theme.of(context);
    return Scaffold(
      appBar: AppBar(
        title: Text(
          entry.bestTitle ?? '',
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: Theme.of(context).appBarTheme.titleTextStyle?.copyWith(fontSize: 18),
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
                      borderRadius: BorderRadius.circular(RefraRadii.medium),
                      child: SizedBox(
                        width: 56,
                        height: 56,
                        child: entry.isVideo
                            ? Icon(Icons.videocam_outlined, color: theme.colorScheme.primary)
                            : Image(
                                image: entry.getThumbnail(extent: 112),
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
                          Text(entry.mimeType, style: theme.textTheme.bodyMedium),
                          Text(
                            _formatSize(entry.sizeBytes ?? 0),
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
          RefraSection(
            title: 'COMPRESS',
            children: [
              ListTile(
                title: const Text('Target size'),
                trailing: DropdownButton<int>(
                  value: _targetBytes,
                  underline: const SizedBox.shrink(),
                  items: [
                    for (final size in _targetSizes)
                      DropdownMenuItem(value: size, child: Text(_formatSize(size))),
                  ],
                  onChanged: _busy ? null : (value) => setState(() => _targetBytes = value ?? _targetBytes),
                ),
              ),
              _toolTile(
                icon: Icons.compress,
                label: 'Compress',
                note: _busy ? 'Working...' : 'Saves a copy to Pictures/Aves',
                onTap: _busy ? null : _compress,
              ),
            ],
          ),
          RefraSection(
            title: 'UPSCALE',
            children: [
              _toolTile(
                icon: Icons.hd_outlined,
                label: 'Upscale',
                note: _upscaleProgress != null
                    ? 'Upscaling: ${(_upscaleProgress! * 100).round()}%'
                    : '${_upscaleScale}x with a downloaded model',
                onTap: _busy ? null : _upscale,
              ),
            ],
          ),
          if (_error != null)
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: RefraSpacing.screenHorizontal),
              child: Text(_error!, style: theme.textTheme.bodyMedium?.copyWith(color: theme.colorScheme.error)),
            ),
          if (_lastUpscale != null)
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: RefraSpacing.screenHorizontal),
              child: Text(
                'Last upscale: ${_lastUpscale!.width}x${_lastUpscale!.height}, ${_formatSize(_lastUpscale!.bytes)}',
                style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant),
              ),
            ),
          if (_lastResult != null)
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: RefraSpacing.screenHorizontal),
              child: Text(
                'Last result: ${_lastResult!.width}x${_lastResult!.height}, ${_formatSize(_lastResult!.bytes)}',
                style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant),
              ),
            ),
        ],
      ),
    );
  }
}
