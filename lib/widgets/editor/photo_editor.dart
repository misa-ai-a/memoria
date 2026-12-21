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

  Widget _chromeButton({required IconData icon, required VoidCallback? onTap, String? tooltip, bool filled = false}) {
    final theme = Theme.of(context);
    return Material(
      color: filled ? theme.colorScheme.primary : Colors.black.withValues(alpha: 0.45),
      shape: const CircleBorder(),
      clipBehavior: Clip.antiAlias,
      child: IconButton(
        icon: Icon(icon, color: filled ? theme.colorScheme.onPrimary : Colors.white),
        tooltip: tooltip,
        onPressed: onTap,
      ),
    );
  }

  /// ReFra floats its controls over the photo instead of drawing a page under
  /// it: a round back button, one chrome pill for actions, and one pill bar for
  /// the tools.
  Widget _topBar() {
    return Padding(
      padding: const EdgeInsets.fromLTRB(8, 4, 8, 0),
      child: Row(
        children: [
          _chromeButton(icon: Icons.arrow_back, onTap: () => Navigator.of(context).maybePop()),
          const Spacer(),
          if (_dirty)
            Padding(
              padding: const EdgeInsets.only(right: 4),
              child: TextButton(
                onPressed: _reset,
                child: const Text('Reset'),
              ),
            ),
          Padding(
            padding: const EdgeInsets.only(left: 4),
            child: FilledButton(
              onPressed: _saving || !_dirty ? null : _save,
              style: FilledButton.styleFrom(
                shape: const StadiumBorder(),
                padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 12),
              ),
              child: Text(_saving ? 'Saving…' : 'Save'),
            ),
          ),
        ],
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
                      child: FittedBox(fit: BoxFit.contain, child: image),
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
              decoration: BoxDecoration(border: Border.all(color: Colors.white, width: 2)),
            ),
          ),
        ),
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

  /// A ReFra-style slider row: label on the left, the value in a pill on the
  /// right, the track underneath.
  Widget _sliderRow(String label, double value, double min, double max, ValueChanged<double> onChanged, {String? valueLabel}) {
    final theme = Theme.of(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Row(
          children: [
            Text(label, style: theme.textTheme.bodyMedium),
            const Spacer(),
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
              decoration: BoxDecoration(
                color: theme.colorScheme.surfaceContainerHighest,
                borderRadius: BorderRadius.circular(999),
              ),
              child: Text(valueLabel ?? value.toStringAsFixed(2), style: theme.textTheme.labelMedium),
            ),
          ],
        ),
        SliderTheme(
          data: SliderTheme.of(context).copyWith(
            trackHeight: 3,
            overlayShape: const RoundSliderOverlayShape(overlayRadius: 14),
          ),
          child: Slider(value: value.clamp(min, max), min: min, max: max, onChanged: onChanged),
        ),
      ],
    );
  }

  Widget _panelContent() {
    final theme = Theme.of(context);
    switch (_tool) {
      case _Tool.none:
        return const SizedBox.shrink();
      case _Tool.crop:
        return Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text('Drag the corner handles. Save keeps only the frame.', style: theme.textTheme.bodySmall),
            const SizedBox(height: RefraSpacing.small),
            Row(
              children: [
                _pill('Reset frame', () => setState(() => _crop = const Rect.fromLTRB(0, 0, 1, 1))),
                const SizedBox(width: RefraSpacing.small),
                _pill('Trim edges', () => setState(() => _crop = const Rect.fromLTRB(0.1, 0.1, 0.9, 0.9))),
              ],
            ),
          ],
        );
      case _Tool.rotate:
        return Row(
          children: [
            _tile(Icons.rotate_left, 'Left', () => setState(() => _rotate = (_rotate + 270) % 360)),
            const SizedBox(width: RefraSpacing.small),
            _tile(Icons.rotate_right, 'Right', () => setState(() => _rotate = (_rotate + 90) % 360)),
            const SizedBox(width: RefraSpacing.small),
            _tile(Icons.flip, 'Mirror', () => setState(() => _flipH = !_flipH), active: _flipH),
            const SizedBox(width: RefraSpacing.small),
            _tile(Icons.flip_camera_android, 'Upside', () => setState(() => _flipV = !_flipV), active: _flipV),
          ],
        );
      case _Tool.adjust:
        return Column(
          children: [
            _sliderRow('Light', _brightness, -1, 1, (v) => setState(() => _brightness = v)),
            _sliderRow('Contrast', _contrast, -1, 1, (v) => setState(() => _contrast = v)),
            _sliderRow('Colour', _saturation, -1, 1, (v) => setState(() => _saturation = v)),
            _sliderRow('Warmth', _warmth, -1, 1, (v) => setState(() => _warmth = v)),
          ],
        );
      case _Tool.filter:
        return SizedBox(
          height: 48,
          child: ListView.separated(
            scrollDirection: Axis.horizontal,
            itemCount: _presets.length,
            separatorBuilder: (_, __) => const SizedBox(width: RefraSpacing.small),
            itemBuilder: (context, index) {
              final selected = index == _preset;
              return Center(
                child: ChoiceChip(
                  label: Text(_presets[index].name),
                  selected: selected,
                  shape: const StadiumBorder(),
                  onSelected: (_) => _applyPreset(index),
                ),
              );
            },
          ),
        );
      case _Tool.blur:
        return _sliderRow('Blur', _blur.toDouble(), 0, 25, (v) => setState(() => _blur = v.round()), valueLabel: '$_blur');
    }
  }

  Widget _pill(String label, VoidCallback onTap) {
    return OutlinedButton(
      onPressed: onTap,
      style: OutlinedButton.styleFrom(shape: const StadiumBorder()),
      child: Text(label),
    );
  }

  /// ReFra's action tile: a soft rounded block with the icon above a
  /// sentence-case label, both centred.
  Widget _tile(IconData icon, String label, VoidCallback onTap, {bool active = false}) {
    final theme = Theme.of(context);
    return Expanded(
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(20),
        child: Container(
          padding: const EdgeInsets.symmetric(vertical: 14),
          decoration: BoxDecoration(
            color: active ? theme.colorScheme.secondaryContainer : theme.colorScheme.surfaceContainerHighest,
            borderRadius: BorderRadius.circular(20),
          ),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(icon, size: 22, color: active ? theme.colorScheme.onSecondaryContainer : theme.colorScheme.onSurfaceVariant),
              const SizedBox(height: 6),
              Text(label, style: theme.textTheme.labelMedium, textAlign: TextAlign.center),
            ],
          ),
        ),
      ),
    );
  }

  /// The tool sheet: glass, rounded top, grabber, and only the active tool's
  /// controls. Nothing is shown when no tool is open.
  Widget _panel() {
    final theme = Theme.of(context);
    if (_tool == _Tool.none) {
      return const SizedBox.shrink();
    }
    return Container(
      margin: const EdgeInsets.fromLTRB(8, 0, 8, 0),
      padding: const EdgeInsets.fromLTRB(RefraSpacing.medium, 8, RefraSpacing.medium, RefraSpacing.small),
      decoration: BoxDecoration(
        color: theme.colorScheme.surfaceContainerLow,
        borderRadius: const BorderRadius.vertical(top: Radius.circular(24)),
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Container(
            width: 36,
            height: 4,
            decoration: BoxDecoration(
              color: theme.colorScheme.onSurfaceVariant.withValues(alpha: 0.4),
              borderRadius: BorderRadius.circular(2),
            ),
          ),
          const SizedBox(height: RefraSpacing.small),
          _panelContent(),
        ],
      ),
    );
  }

  /// One floating bar of tool icons, the active one in a filled circle.
  Widget _rail() {
    final theme = Theme.of(context);
    final tools = <(_Tool, IconData)>[
      (_Tool.crop, Icons.crop),
      (_Tool.rotate, Icons.rotate_right),
      (_Tool.adjust, Icons.tune),
      (_Tool.filter, Icons.filter_vintage_outlined),
      (_Tool.blur, Icons.blur_on),
    ];
    return Container(
      margin: const EdgeInsets.fromLTRB(24, 8, 24, 12),
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 8),
      decoration: BoxDecoration(
        color: theme.colorScheme.surfaceContainerHigh.withValues(alpha: 0.92),
        borderRadius: BorderRadius.circular(28),
      ),
      child: Row(
        mainAxisAlignment: MainAxisAlignment.spaceEvenly,
        children: [
          for (final (tool, icon) in tools)
            GestureDetector(
              onTap: () => setState(() => _tool = _tool == tool ? _Tool.none : tool),
              child: AnimatedContainer(
                duration: const Duration(milliseconds: 160),
                padding: const EdgeInsets.symmetric(horizontal: 18, vertical: 12),
                decoration: BoxDecoration(
                  color: _tool == tool ? theme.colorScheme.secondaryContainer : Colors.transparent,
                  borderRadius: BorderRadius.circular(20),
                ),
                child: Icon(
                  icon,
                  color: _tool == tool ? theme.colorScheme.onSecondaryContainer : theme.colorScheme.onSurfaceVariant,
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
        backgroundColor: Colors.black,
        body: SafeArea(
          child: Column(
            children: [
              _topBar(),
              Expanded(
                child: Stack(
                  children: [
                    Positioned.fill(child: _preview()),
                    if (_error != null)
                      Positioned(
                        left: 16,
                        right: 16,
                        bottom: 12,
                        child: Text(
                          _error!,
                          style: TextStyle(color: theme.colorScheme.error),
                          textAlign: TextAlign.center,
                        ),
                      ),
                    if (_last != null)
                      Positioned(
                        left: 16,
                        right: 16,
                        bottom: 12,
                        child: Text(
                          'Saved ${_last!.width} × ${_last!.height} to Pictures/Aves',
                          style: const TextStyle(color: Colors.white70),
                          textAlign: TextAlign.center,
                        ),
                      ),
                  ],
                ),
              ),
              _panel(),
              _rail(),
            ],
          ),
        ),
      ),
    );
  }
}
