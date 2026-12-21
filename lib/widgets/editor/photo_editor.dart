// Part of the Aves-based gallery fork.
//
// The photo editor. Full-frame preview, a tool rail at the bottom, and one
// panel at a time above it. Every tool edits the same set of values, so the
// preview and the saved copy always agree.
//
// Tools: Crop, Rotate & flip, Adjust (light, contrast, colour, warmth),
// Filters (presets over the same values) and Blur. Draw and text come next.

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';

import 'package:aves/l10ngen/app_localizations.dart';
import 'package:aves/model/entry/entry.dart';
import 'package:aves/model/entry/extensions/images.dart';
import 'package:aves/services/photo_editor_channel.dart';
import 'package:aves/view/refra/refra_theme.dart';

enum _Tool { none, crop, rotate, adjust, filter, blur }

class _FilterPreset {
  final String name;
  final double brightness;
  final double contrast;
  final double saturation;
  final double warmth;

  const _FilterPreset(this.name, this.brightness, this.contrast, this.saturation, this.warmth);
}

const List<_FilterPreset> _presets = [
  _FilterPreset('Original', 0, 0, 0, 0),
  _FilterPreset('Warm', 0.04, 0.06, 0.10, 0.35),
  _FilterPreset('Cool', 0.02, 0.08, 0.06, -0.35),
  _FilterPreset('Mono', 0.02, 0.12, -1.0, 0),
  _FilterPreset('Vivid', 0.05, 0.22, 0.45, 0.10),
  _FilterPreset('Fade', 0.10, -0.18, -0.25, 0.05),
  _FilterPreset('Deep', -0.04, 0.24, 0.15, -0.05),
];

class PhotoEditorPage extends StatefulWidget {
  final AvesEntry entry;

  const PhotoEditorPage({super.key, required this.entry});

  @override
  State<PhotoEditorPage> createState() => _PhotoEditorPageState();
}

class _PhotoEditorPageState extends State<PhotoEditorPage> {
  _Tool _tool = _Tool.none;

  int _rotate = 0;
  bool _flipH = false;
  bool _flipV = false;

  Rect _crop = const Rect.fromLTRB(0, 0, 1, 1);

  double _brightness = 0;
  double _contrast = 0;
  double _saturation = 0;
  double _warmth = 0;
  int _blur = 0;
  int _preset = 0;

  bool _saving = false;
  String? _error;
  PhotoEditResult? _last;

  bool get _dirty =>
      _rotate != 0 ||
      _flipH ||
      _flipV ||
      _crop != const Rect.fromLTRB(0, 0, 1, 1) ||
      _brightness != 0 ||
      _contrast != 0 ||
      _saturation != 0 ||
      _warmth != 0 ||
      _blur != 0;

  void _applyPreset(int index) {
    final preset = _presets[index];
    setState(() {
      _preset = index;
      _brightness = preset.brightness;
      _contrast = preset.contrast;
      _saturation = preset.saturation;
      _warmth = preset.warmth;
    });
  }

  void _reset() {
    setState(() {
      _tool = _Tool.none;
      _rotate = 0;
      _flipH = false;
      _flipV = false;
      _crop = const Rect.fromLTRB(0, 0, 1, 1);
      _brightness = 0;
      _contrast = 0;
      _saturation = 0;
      _warmth = 0;
      _blur = 0;
      _preset = 0;
      _error = null;
    });
  }

  Future<void> _save() async {
    setState(() {
      _saving = true;
      _error = null;
    });
    try {
      final name = widget.entry.fileNameWithoutExtension ?? widget.entry.bestTitle ?? 'photo';
      final result = await PhotoEditorChannel.apply(
        uri: widget.entry.uri,
        name: name.isEmpty ? 'photo' : name,
        rotate: _rotate,
        flipH: _flipH,
        flipV: _flipV,
        cropLeft: _crop.left,
        cropTop: _crop.top,
        cropRight: _crop.right,
        cropBottom: _crop.bottom,
        brightness: _brightness,
        contrast: _contrast,
        saturation: _saturation,
        warmth: _warmth,
        blur: _blur,
      );
      if (!mounted) {
        return;
      }
      setState(() {
        _last = result;
        _saving = false;
      });
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Saved to Pictures/Aves')),
      );
    } on PhotoEditException catch (e) {
      if (mounted) {
        setState(() {
          _error = e.plainReason;
          _saving = false;
        });
      }
    }
  }

  Widget _chromeButton({required IconData icon, required VoidCallback? onTap, String? tooltip}) {
    final theme = Theme.of(context);
    return Material(
      color: theme.colorScheme.surfaceContainerHigh,
      shape: const CircleBorder(),
      clipBehavior: Clip.antiAlias,
      child: IconButton(
        icon: Icon(icon),
        tooltip: tooltip,
        onPressed: onTap,
      ),
    );
  }

  Widget _preview() {
    final entry = widget.entry;
    final image = Image(
      image: entry.getRegion(region: entry.fullImageRegion),
      fit: BoxFit.contain,
      gaplessPlayback: true,
    );
    return LayoutBuilder(
      builder: (context, constraints) {
        final size = constraints.biggest;
        // Rotating by 90 or 270 swaps the box the photo has to fit into.
        final quarterTurn = _rotate % 180 != 0;
        final inner = quarterTurn ? Size(size.height, size.width) : size;
        return ClipRect(
          child: Stack(
            alignment: Alignment.center,
            children: [
              Transform(
                alignment: Alignment.center,
                transform: Matrix4.identity()
                  ..rotateZ(_rotate * 3.1415926535897932 / 180)
                  ..scale(_flipH ? -1.0 : 1.0, _flipV ? -1.0 : 1.0),
                child: SizedBox(
                  width: inner.width,
                  height: inner.height,
                  child: ClipRect(
                    child: FractionallySizedBox(
                      alignment: Alignment.center,
                      widthFactor: (_crop.right - _crop.left).clamp(0.05, 1.0),
                      heightFactor: (_crop.bottom - _crop.top).clamp(0.05, 1.0),
                      child: FittedBox(
                        fit: BoxFit.contain,
                        child: image,
                      ),
                    ),
                  ),
                ),
              ),
              if (_tool == _Tool.crop) _cropOverlay(size),
            ],
          ),
        );
      },
    );
  }

  Widget _cropOverlay(Size size) {
    final left = _crop.left * size.width;
    final top = _crop.top * size.height;
    final width = (_crop.right - _crop.left) * size.width;
    final height = (_crop.bottom - _crop.top) * size.height;
    return Stack(
      children: [
        Positioned(
          left: left,
          top: top,
          width: width,
          height: height,
          child: IgnorePointer(
            child: DecoratedBox(
              decoration: BoxDecoration(
                border: Border.all(color: Colors.white, width: 2),
              ),
            ),
          ),
        ),
        // Corner handles: drag one to move that corner, clamped inside.
        for (final corner in const ['tl', 'tr', 'bl', 'br'])
          Positioned(
            left: corner.contains('l') ? left - 18 : left + width - 18,
            top: corner.startsWith('t') ? top - 18 : top + height - 18,
            child: GestureDetector(
              onPanUpdate: (details) {
                final dx = details.delta.dx / size.width;
                final dy = details.delta.dy / size.height;
                setState(() {
                  var l = _crop.left, t = _crop.top, r = _crop.right, b = _crop.bottom;
                  if (corner.contains('l')) l = (l + dx).clamp(0.0, r - 0.1);
                  if (corner.contains('r')) r = (r + dx).clamp(l + 0.1, 1.0);
                  if (corner.startsWith('t')) t = (t + dy).clamp(0.0, b - 0.1);
                  if (corner.startsWith('b')) b = (b + dy).clamp(t + 0.1, 1.0);
                  _crop = Rect.fromLTRB(l, t, r, b);
                });
              },
              child: Container(
                width: 36,
                height: 36,
                alignment: Alignment.center,
                child: Container(
                  width: 18,
                  height: 18,
                  decoration: BoxDecoration(
                    color: Colors.white,
                    shape: BoxShape.circle,
                    border: Border.all(color: Colors.black26),
                  ),
                ),
              ),
            ),
          ),
      ],
    );
  }

  Widget _sliderRow(String label, double value, double min, double max, ValueChanged<double> onChanged, {String? valueLabel}) {
    final theme = Theme.of(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Row(
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          children: [
            Text(label, style: theme.textTheme.bodyMedium),
            Text(valueLabel ?? value.toStringAsFixed(2), style: theme.textTheme.bodySmall),
          ],
        ),
        Slider(value: value.clamp(min, max), min: min, max: max, onChanged: onChanged),
      ],
    );
  }

  Widget _panel() {
    final theme = Theme.of(context);
    Widget child;
    switch (_tool) {
      case _Tool.none:
        return const SizedBox.shrink();
      case _Tool.crop:
        child = Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text('Drag the corner handles. Save keeps only the frame.', style: theme.textTheme.bodySmall),
            const SizedBox(height: RefraSpacing.small),
            Row(
              children: [
                TextButton(
                  onPressed: () => setState(() => _crop = const Rect.fromLTRB(0, 0, 1, 1)),
                  child: const Text('Reset frame'),
                ),
                TextButton(
                  onPressed: () => setState(() => _crop = const Rect.fromLTRB(0.1, 0.1, 0.9, 0.9)),
                  child: const Text('Trim edges'),
                ),
              ],
            ),
          ],
        );
        break;
      case _Tool.rotate:
        child = Row(
          mainAxisAlignment: MainAxisAlignment.spaceEvenly,
          children: [
            TextButton.icon(
              onPressed: () => setState(() => _rotate = (_rotate + 270) % 360),
              icon: const Icon(Icons.rotate_left),
              label: const Text('Left'),
            ),
            TextButton.icon(
              onPressed: () => setState(() => _rotate = (_rotate + 90) % 360),
              icon: const Icon(Icons.rotate_right),
              label: const Text('Right'),
            ),
            TextButton.icon(
              onPressed: () => setState(() => _flipH = !_flipH),
              icon: const Icon(Icons.flip),
              label: const Text('Mirror'),
            ),
            TextButton.icon(
              onPressed: () => setState(() => _flipV = !_flipV),
              icon: const Icon(Icons.flip_camera_android),
              label: const Text('Upside'),
            ),
          ],
        );
        break;
      case _Tool.adjust:
        child = Column(
          children: [
            _sliderRow('Light', _brightness, -1, 1, (v) => setState(() => _brightness = v)),
            _sliderRow('Contrast', _contrast, -1, 1, (v) => setState(() => _contrast = v)),
            _sliderRow('Colour', _saturation, -1, 1, (v) => setState(() => _saturation = v)),
            _sliderRow('Warmth', _warmth, -1, 1, (v) => setState(() => _warmth = v)),
          ],
        );
        break;
      case _Tool.filter:
        child = SizedBox(
          height: 44,
          child: ListView.separated(
            scrollDirection: Axis.horizontal,
            itemCount: _presets.length,
            separatorBuilder: (_, __) => const SizedBox(width: RefraSpacing.small),
            itemBuilder: (context, index) {
              final selected = index == _preset;
              return ChoiceChip(
                label: Text(_presets[index].name),
                selected: selected,
                onSelected: (_) => _applyPreset(index),
              );
            },
          ),
        );
        break;
      case _Tool.blur:
        child = _sliderRow('Blur', _blur.toDouble(), 0, 25, (v) => setState(() => _blur = v.round()));
        break;
    }
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: RefraSpacing.screenHorizontal, vertical: RefraSpacing.small),
      decoration: BoxDecoration(
        color: theme.colorScheme.surfaceContainerLow,
        borderRadius: const BorderRadius.vertical(top: Radius.circular(20)),
      ),
      child: child,
    );
  }

  Widget _rail() {
    final tools = <(_Tool, IconData, String)>[
      (_Tool.crop, Icons.crop, 'Crop'),
      (_Tool.rotate, Icons.rotate_right, 'Rotate'),
      (_Tool.adjust, Icons.tune, 'Adjust'),
      (_Tool.filter, Icons.filter_vintage_outlined, 'Filters'),
      (_Tool.blur, Icons.blur_on, 'Blur'),
    ];
    return Container(
      padding: const EdgeInsets.symmetric(vertical: RefraSpacing.small, horizontal: RefraSpacing.small),
      child: Row(
        mainAxisAlignment: MainAxisAlignment.spaceAround,
        children: [
          for (final (tool, icon, label) in tools)
            InkWell(
              onTap: () => setState(() => _tool = _tool == tool ? _Tool.none : tool),
              borderRadius: BorderRadius.circular(16),
              child: Padding(
                padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 6),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Icon(icon, color: _tool == tool ? Theme.of(context).colorScheme.primary : null),
                    const SizedBox(height: 2),
                    Text(label, style: Theme.of(context).textTheme.labelSmall),
                  ],
                ),
              ),
            ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    // Pushed on the root navigator, which carries no localizations of its own.
    return Localizations(
      locale: Localizations.maybeLocaleOf(context) ?? const Locale('en'),
      delegates: const [
        ...AppLocalizations.localizationsDelegates,
        ...GlobalMaterialLocalizations.delegates,
      ],
      child: Scaffold(
        appBar: AppBar(
          leadingWidth: 64,
          leading: Padding(
            padding: const EdgeInsets.only(left: 8, right: 4),
            child: _chromeButton(icon: Icons.arrow_back, onTap: () => Navigator.of(context).maybePop()),
          ),
          title: const Text('Edit'),
          actions: [
            Padding(
              padding: const EdgeInsets.only(right: 12),
              child: Center(
                child: FilledButton(
                  onPressed: _saving || !_dirty ? null : _save,
                  child: Text(_saving ? 'Saving…' : 'Save copy'),
                ),
              ),
            ),
          ],
        ),
        body: Column(
          children: [
            Expanded(child: Padding(padding: const EdgeInsets.all(8), child: _preview())),
            if (_error != null)
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: RefraSpacing.screenHorizontal),
                child: Text(_error!, style: TextStyle(color: theme.colorScheme.error)),
              ),
            if (_last != null)
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: RefraSpacing.screenHorizontal, vertical: 4),
                child: Text(
                  'Saved ${_last!.width} × ${_last!.height} to Pictures/Aves',
                  style: theme.textTheme.bodySmall,
                ),
              ),
            _panel(),
            SafeArea(top: false, child: _rail()),
          ],
        ),
      ),
    );
  }
}
