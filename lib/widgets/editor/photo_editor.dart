// Part of the Aves-based gallery fork.
//
// The photo editor. Full-frame preview, a tool rail at the bottom, and one
// panel at a time above it. Every tool edits the same set of values, so the
// preview and the saved copy always agree.
//
// Tools: Crop, Rotate & flip, Adjust (light, contrast, colour, warmth),
// Filters (presets over the same values) and Blur. Draw and text come next.

import 'dart:ui' show ImageFilter;

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';

import 'package:aves/l10ngen/app_localizations.dart';
import 'package:aves/model/entry/entry.dart';
import 'package:aves/model/entry/extensions/images.dart';
import 'package:aves/services/photo_editor_channel.dart';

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
  String? _detail;

  /// The editor's own dark theme. Helpers read this, not Theme.of(context),
  /// because that context is above the wrapper and would hand back the app's
  /// light scheme.
  ThemeData? _editorTheme;

  ThemeData get _t => _editorTheme ?? Theme.of(context);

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

  // ── Editor chrome, after ReFra's own editor source ───────────────────────
  // Read from IacobIonut01/ReFra (Apache-2.0), editor package: a black stage,
  // a borderless top bar with close and undo/redo on the left and one Save
  // pill on the right, a scrolling row of text tabs along the bottom, one list
  // of tool rows per tab, and a ruler scrubber for the value being changed.
  // The structure is theirs; the code here is ours.

  Widget _topBar() {
    final theme = _t;
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 4),
      child: Row(
        children: [
          SizedBox(
            width: 40,
            height: 40,
            child: IconButton(
              padding: EdgeInsets.zero,
              onPressed: _saving ? null : () => Navigator.of(context).maybePop(),
              icon: const Icon(Icons.close_outlined, color: Colors.white, size: 22),
            ),
          ),
          const SizedBox(width: 2),
          _quietIcon(Icons.undo, 'Undo'),
          _quietIcon(Icons.redo, 'Redo'),
          const Spacer(),
          if (_dirty)
            TextButton(
              onPressed: _saving ? null : _reset,
              style: TextButton.styleFrom(
                shape: const StadiumBorder(),
                side: BorderSide(color: Colors.white.withValues(alpha: 0.3)),
                padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
              ),
              child: const Text('Reset', style: TextStyle(color: Colors.white)),
            ),
          const SizedBox(width: 4),
          _savePill(),
        ],
      ),
    );
  }

  /// The Save pill. Its disabled state is a light label on a faint fill rather
  /// than a tinted container, because a tinted container on a black stage comes
  /// out as dark text on dark and reads as nothing at all.
  Widget _savePill() {
    final theme = _t;
    final enabled = _dirty && !_saving;
    return GestureDetector(
      onTap: enabled ? _save : null,
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 18, vertical: 10),
        decoration: BoxDecoration(
          color: enabled ? theme.colorScheme.primaryContainer : Colors.white.withValues(alpha: 0.14),
          borderRadius: BorderRadius.circular(999),
        ),
        child: Text(
          _saving ? 'Saving…' : 'Save copy',
          style: theme.textTheme.labelLarge?.copyWith(
            color: enabled ? theme.colorScheme.onPrimaryContainer : Colors.white.withValues(alpha: 0.78),
          ),
        ),
      ),
    );
  }

  /// Undo and redo are part of the bar from the start so it never shifts; the
  /// edit history itself lands with the next slice.
  Widget _quietIcon(IconData icon, String tooltip) {
    return SizedBox(
      width: 40,
      height: 40,
      child: IconButton(
        padding: EdgeInsets.zero,
        tooltip: tooltip,
        onPressed: null,
        icon: Icon(icon, size: 22),
        disabledColor: Colors.white.withValues(alpha: 0.35),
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
                      // What the native pass will write, shown while editing:
                      // the same colour maths as the filter thumbnails, and a
                      // blur at the same strength.
                      child: ImageFiltered(
                        imageFilter: ImageFilter.blur(sigmaX: _blur * 0.5, sigmaY: _blur * 0.5, tileMode: TileMode.decal),
                        child: ColorFiltered(
                          colorFilter: ColorFilter.matrix(_presetMatrix(_FilterPreset('live', _brightness, _contrast, _saturation, _warmth))),
                          child: FittedBox(fit: BoxFit.contain, child: image),
                        ),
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

  static const List<(_Tool, String)> _tabs = [
    (_Tool.adjust, 'Light'),
    (_Tool.filter, 'Filters'),
    (_Tool.crop, 'Crop'),
    (_Tool.rotate, 'Rotate'),
    (_Tool.blur, 'Blur'),
  ];

  /// ReFra's editor tabs are words in stadium chips, not an icon rail.
  Widget _tabBar() {
    final theme = _t;
    return Padding(
      padding: const EdgeInsets.fromLTRB(8, 10, 8, 14),
      child: Row(
        children: [
          for (final (tool, label) in _tabs)
            Expanded(
              child: GestureDetector(
                onTap: () => setState(() {
                  _detail = null;
                  _tool = _tool == tool ? _Tool.none : tool;
                }),
                child: Container(
                  margin: const EdgeInsets.symmetric(horizontal: 2),
                  padding: const EdgeInsets.symmetric(vertical: 10),
                  alignment: Alignment.center,
                  decoration: BoxDecoration(
                    color: _tool == tool ? theme.colorScheme.surfaceContainerHighest : Colors.transparent,
                    borderRadius: BorderRadius.circular(999),
                  ),
                  child: Text(
                    label,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: theme.textTheme.bodyMedium?.copyWith(
                      color: _tool == tool ? theme.colorScheme.onSurface : theme.colorScheme.onSurfaceVariant,
                    ),
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }

  /// One row of the tool list: icon, name, and the current value on the right.
  Widget _row(IconData icon, String label, {String? value, bool active = false, VoidCallback? onTap}) {
    final theme = _t;
    return InkWell(
      onTap: onTap,
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
        child: Row(
          children: [
            Icon(icon, size: 22, color: theme.colorScheme.onSurfaceVariant),
            const SizedBox(width: 16),
            Expanded(
              child: Text(label, style: theme.textTheme.bodyLarge?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
            ),
            if (value != null)
              Text(value, style: theme.textTheme.bodyMedium?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
            if (active)
              Padding(
                padding: const EdgeInsets.only(left: 8),
                child: Icon(Icons.check, size: 18, color: theme.colorScheme.primary),
              ),
            if (onTap != null)
              Padding(
                padding: const EdgeInsets.only(left: 6),
                child: Icon(Icons.chevron_right, size: 20, color: theme.colorScheme.onSurfaceVariant),
              ),
          ],
        ),
      ),
    );
  }

  String _pct(double v) => '${(v * 100).round()}';

  Widget _toolContent() {
    switch (_tool) {
      case _Tool.none:
        return const SizedBox(height: 12);
      case _Tool.adjust:
        return Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            _row(Icons.wb_sunny_outlined, 'Light', value: _pct(_brightness), onTap: () => setState(() => _detail = 'light')),
            _row(Icons.contrast, 'Contrast', value: _pct(_contrast), onTap: () => setState(() => _detail = 'contrast')),
            _row(Icons.palette_outlined, 'Colour', value: _pct(_saturation), onTap: () => setState(() => _detail = 'colour')),
            _row(Icons.thermostat_outlined, 'Warmth', value: _pct(_warmth), onTap: () => setState(() => _detail = 'warmth')),
          ],
        );
      case _Tool.blur:
        return Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            _row(Icons.blur_on, 'Blur', value: '$_blur', onTap: () => setState(() => _detail = 'blur')),
          ],
        );
      case _Tool.rotate:
        return Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            _row(Icons.rotate_left, 'Rotate left', onTap: () => setState(() => _rotate = (_rotate + 270) % 360)),
            _row(Icons.rotate_right, 'Rotate right', onTap: () => setState(() => _rotate = (_rotate + 90) % 360)),
            _row(Icons.flip, 'Mirror', active: _flipH, onTap: () => setState(() => _flipH = !_flipH)),
            _row(Icons.flip_camera_android, 'Upside down', active: _flipV, onTap: () => setState(() => _flipV = !_flipV)),
          ],
        );
      case _Tool.crop:
        final trimmed = _crop != const Rect.fromLTRB(0, 0, 1, 1);
        return Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 4, 16, 8),
              child: Align(
                alignment: Alignment.centerLeft,
                child: Text(
                  'Drag a corner handle. Save keeps only the frame.',
                  style: _t.textTheme.bodySmall?.copyWith(color: _t.colorScheme.onSurfaceVariant),
                ),
              ),
            ),
            _row(Icons.crop_free, 'Whole photo', active: !trimmed, onTap: () => setState(() => _crop = const Rect.fromLTRB(0, 0, 1, 1))),
            _row(Icons.crop_square, 'Trim the edges', active: trimmed, onTap: () => setState(() => _crop = const Rect.fromLTRB(0.1, 0.1, 0.9, 0.9))),
          ],
        );
      case _Tool.filter:
        return SizedBox(
          height: 108,
          child: ListView.separated(
            scrollDirection: Axis.horizontal,
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 4),
            itemCount: _presets.length,
            separatorBuilder: (_, __) => const SizedBox(width: 8),
            itemBuilder: (context, index) => _filterThumb(index),
          ),
        );
    }
  }

  /// ReFra shows each filter as the photo itself with that filter on it, and
  /// marks the chosen one with a thick ring.
  Widget _filterThumb(int index) {
    final theme = _t;
    final selected = index == _preset;
    final entry = widget.entry;
    return GestureDetector(
      onTap: () => _applyPreset(index),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Container(
            width: 72,
            height: 72,
            decoration: BoxDecoration(
              borderRadius: BorderRadius.circular(16),
              border: Border.all(
                color: selected ? theme.colorScheme.primary : Colors.transparent,
                width: 3,
              ),
            ),
            child: ClipRRect(
              borderRadius: BorderRadius.circular(13),
              child: ColorFiltered(
                colorFilter: ColorFilter.matrix(_presetMatrix(_presets[index])),
                child: Image(
                  image: entry.getRegion(region: entry.fullImageRegion),
                  fit: BoxFit.cover,
                  gaplessPlayback: true,
                ),
              ),
            ),
          ),
          const SizedBox(height: 6),
          Text(
            _presets[index].name,
            style: theme.textTheme.bodySmall?.copyWith(
              color: selected ? theme.colorScheme.onSurface : theme.colorScheme.onSurfaceVariant,
            ),
          ),
        ],
      ),
    );
  }

  /// The same four controls the native pass applies, as a colour matrix, so a
  /// thumbnail previews the filter it will actually save.
  List<double> _presetMatrix(_FilterPreset preset) {
    final contrast = 1 + preset.contrast;
    final sat = 1 + preset.saturation;
    const lumR = 0.2126, lumG = 0.7152, lumB = 0.0722;
    final sr = (1 - sat) * lumR, sg = (1 - sat) * lumG, sb = (1 - sat) * lumB;
    final warm = preset.warmth * 30;
    final shift = 128 * (1 - contrast) + preset.brightness * 120;
    return <double>[
      contrast * (sr + sat), contrast * sg, contrast * sb, 0, shift + warm,
      contrast * sr, contrast * (sg + sat), contrast * sb, 0, shift,
      contrast * sr, contrast * sg, contrast * (sb + sat), 0, shift - warm,
      0, 0, 0, 1, 0,
    ];
  }

  /// ReFra's value control is a ruler you drag, not a Material slider: the
  /// value sits above a strip of ticks with a marker in the middle.
  Widget _scrubber({required String label, required double value, required double min, required double max, required ValueChanged<double> onChanged, String Function(double)? display}) {
    final theme = _t;
    final shown = display?.call(value) ?? _pct(value);
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 4, 16, 14),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Row(
            children: [
              Text(label, style: theme.textTheme.bodyLarge?.copyWith(color: theme.colorScheme.onSurface)),
              const Spacer(),
              Text(shown, style: theme.textTheme.titleMedium?.copyWith(color: theme.colorScheme.onSurface)),
              const SizedBox(width: 12),
              SizedBox(
                width: 36,
                height: 36,
                child: Material(
                  color: theme.colorScheme.primaryContainer,
                  shape: const CircleBorder(),
                  clipBehavior: Clip.antiAlias,
                  child: IconButton(
                    padding: EdgeInsets.zero,
                    onPressed: () => setState(() => _detail = null),
                    icon: Icon(Icons.check, size: 20, color: theme.colorScheme.onPrimaryContainer),
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 6),
          LayoutBuilder(
            builder: (context, constraints) {
              final width = constraints.maxWidth;
              return GestureDetector(
                behavior: HitTestBehavior.opaque,
                // A tap anywhere on the ruler jumps to that spot; a drag nudges
                // it. Both are needed: the ruler is wide and a finger that lands
                // without moving should still do something.
                onTapDown: (details) {
                  final fraction = (details.localPosition.dx / width).clamp(0.0, 1.0);
                  onChanged((min + fraction * (max - min)).clamp(min, max));
                },
                onHorizontalDragUpdate: (details) {
                  // Half a screen width of drag covers half the range, whatever
                  // the range is, so a coarse control like blur moves as readily
                  // as a fine one like brightness.
                  final span = (max - min);
                  final delta = details.delta.dx / 220 * span * 0.5;
                  onChanged((value + delta).clamp(min, max));
                },
                child: SizedBox(
                  height: 44,
                  width: double.infinity,
                  child: CustomPaint(
                    painter: _RulerPainter(
                      value: value,
                      min: min,
                      max: max,
                      tickColor: theme.colorScheme.onSurfaceVariant.withValues(alpha: 0.35),
                      markColor: theme.colorScheme.primary,
                    ),
                  ),
                ),
              );
            },
          ),
        ],
      ),
    );
  }

  Widget _detailContent() {
    switch (_detail) {
      case 'light':
        return _scrubber(label: 'Light', value: _brightness, min: -1, max: 1, onChanged: (v) => setState(() => _brightness = v));
      case 'contrast':
        return _scrubber(label: 'Contrast', value: _contrast, min: -1, max: 1, onChanged: (v) => setState(() => _contrast = v));
      case 'colour':
        return _scrubber(label: 'Colour', value: _saturation, min: -1, max: 1, onChanged: (v) => setState(() => _saturation = v));
      case 'warmth':
        return _scrubber(label: 'Warmth', value: _warmth, min: -1, max: 1, onChanged: (v) => setState(() => _warmth = v));
      case 'blur':
        return _scrubber(
          label: 'Blur',
          value: _blur.toDouble(),
          min: 0,
          max: 25,
          display: (v) => v.round().toString(),
          onChanged: (v) => setState(() => _blur = v.round()),
        );
      default:
        return const SizedBox.shrink();
    }
  }

  @override
  Widget build(BuildContext context) {
    final base = Theme.of(context);
    // ReFra's editor is dark whatever the app theme is; light-theme labels on a
    // black stage are unreadable, so the editor carries its own dark scheme.
    final theme = base.copyWith(
      colorScheme: ColorScheme.fromSeed(
        seedColor: base.colorScheme.primary,
        brightness: Brightness.dark,
      ),
    );
    _editorTheme = theme;
    // Pushed on the root navigator, which carries no localizations of its own.
    return Localizations(
      locale: Localizations.maybeLocaleOf(context) ?? const Locale('en'),
      delegates: const [
        ...AppLocalizations.localizationsDelegates,
        ...GlobalMaterialLocalizations.delegates,
      ],
      child: Theme(
        data: theme,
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
              if (_detail != null) _detailContent() else ...[
                _toolContent(),
                _tabBar(),
              ],
            ],
          ),
        ),
        ),
      ),
    );
  }
}

/// Draws the ruler strip: a row of ticks centred on the current value with a
/// marker in the middle, the same shape as ReFra's scrubber.
class _RulerPainter extends CustomPainter {
  final double value;
  final double min;
  final double max;
  final Color tickColor;
  final Color markColor;

  _RulerPainter({required this.value, required this.min, required this.max, required this.tickColor, required this.markColor});

  @override
  void paint(Canvas canvas, Size size) {
    final centre = size.width / 2;
    final span = max - min;
    final pxPerUnit = size.width / (span <= 0 ? 1 : span);
    final tick = Paint()
      ..color = tickColor
      ..strokeWidth = 1.5
      ..strokeCap = StrokeCap.round;
    final minorGap = 9.0;
    final count = (size.width / minorGap).ceil() + 1;
    for (var i = -count; i <= count; i++) {
      final x = centre + i * minorGap;
      if (x < 0 || x > size.width) continue;
      final unit = value + i * (minorGap / pxPerUnit);
      final major = (unit / 0.1).round() % 5 == 0;
      final h = major ? 16.0 : 9.0;
      canvas.drawLine(Offset(x, size.height - h), Offset(x, size.height), tick);
    }
    final mark = Paint()..color = markColor;
    final path = Path()
      ..moveTo(centre, size.height - 30)
      ..lineTo(centre - 6, size.height - 40)
      ..lineTo(centre + 6, size.height - 40)
      ..close();
    canvas.drawPath(path, mark);
  }

  @override
  bool shouldRepaint(covariant _RulerPainter old) =>
      old.value != value || old.min != min || old.max != max || old.markColor != markColor;
}
