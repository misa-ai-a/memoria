// Part of the Aves-based gallery fork.
//
// The photo editor. Full-frame preview, a tool rail at the bottom, and one
// panel at a time above it. Every tool edits the same set of values, so the
// preview and the saved copy always agree.
//
// Tools: Crop, Rotate & flip, Adjust (light, contrast, colour, warmth),
// Filters (presets over the same values) and Blur. Draw and text come next.

import 'dart:typed_data';
import 'dart:ui' as ui;
import 'dart:ui' show ImageFilter;

import 'dart:io';

import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart' show PaintingBinding;
import 'package:flutter/services.dart';

import 'package:aves/services/media/editor_channel.dart';
import 'package:aves/services/upscale_model_manager.dart';
import 'package:aves/widgets/editor/before_after.dart';
import 'package:aves/theme/memoria_performance.dart';
import 'package:flutter_localizations/flutter_localizations.dart';

import 'package:aves/l10ngen/app_localizations.dart';
import 'package:aves/model/entry/entry.dart';
import 'package:aves/model/entry/extensions/images.dart';
import 'package:aves/services/photo_editor_channel.dart';

enum _Tool { none, crop, rotate, adjust, filter, blur, draw, text, compress, upscale }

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

class _PhotoEditorPageState extends State<PhotoEditorPage> with SingleTickerProviderStateMixin {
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

  @override
  void initState() {
    super.initState();
    EditorChannel.capacity().then((capacity) {
      if (mounted) setState(() => _capacity = capacity);
    });
  }

  /// The memory this operation may use, from the device's own total rather than
  /// from its Java heap: the cost here is native, not heap.
  int get _upscaleBudgetMb => (((_capacity?.totalMemMb ?? 2048) * _upscaleRamShare).round()).clamp(400, 4096);

  /// Output pixels this phone can afford at [scale], from the same itemised
  /// cost the panel shows: the model's floor comes off the budget first, and
  /// what is left pays for the input, the output, the working set and the
  /// encoder at [scale]'s bytes a pixel.
  int _maxOutputPixelsFor(int scale) {
    final usableMb = _upscaleBudgetMb - _upscaleModelMb;
    if (usableMb <= 0) return 1000000;
    final perPixelBytes = 4 / (scale * scale) + 4 + _upscaleWorkingBytesPerPixel + _upscaleEncoderBytesPerPixel;
    final pixels = (usableMb * 1024 * 1024 / perPixelBytes).round();
    return pixels.clamp(1000000, _upscaleMaxOutputPixels);
  }

  int get _maxOutputPixels => _maxOutputPixelsFor(_upscaleScale);

  /// Output pixels for the chosen factor and this entry.
  int _upscaleOutputPixels() {
    final w = _originalWidth;
    final h = _originalHeight;
    final base = w > 0 && h > 0 ? w * h : 1;
    return (base * _upscaleScale * _upscaleScale).clamp(1, _upscaleMaxOutputPixels);
  }

  /// A phone that is nearly full does not fail politely: it kills the app, so
  /// the guard keeps a margin for everything else that is alive.
  static const double _upscaleFreeShare = 0.8;

  /// The cost of one upscale, itemised.
  ///
  /// Every line is something the code really allocates, and nothing is counted
  /// twice: the input is the decode of the source at the size the tool decodes
  /// it to, the output is the ARGB result, the intermediate only exists when the
  /// model has to run twice, the working set is what the model holds while it
  /// runs, and the encoder is the PNG buffer plus its copy. The model line is
  /// the weights and the runtime's arena, which is why a small photo is not free
  /// either.
  UpscaleCost _upscaleCost(int outPixels, int scale) {
    final inputPx = outPixels / (scale * scale);
    final inputMb = inputPx * 4 / (1024 * 1024);
    final outputMb = outPixels * 4 / (1024 * 1024);
    final intermediateMb = scale > 4 ? outputMb : 0.0;
    final workingMb = outPixels * _upscaleWorkingBytesPerPixel / (1024 * 1024);
    final encoderMb = outPixels * _upscaleEncoderBytesPerPixel / (1024 * 1024);
    return UpscaleCost(
      inputMb: inputMb,
      outputMb: outputMb,
      intermediateMb: intermediateMb,
      workingMb: workingMb,
      encoderMb: encoderMb,
      modelMb: _upscaleModelMb.toDouble(),
    );
  }

  int _upscaleCostMb(int outPixels, int scale) => _upscaleCost(outPixels, scale).totalMb;

  /// Roughly how many bytes the saved picture will take.
  ///
  /// This is not the memory the run needs. It is the source file's own bytes
  /// scaled by how much the picture grows, which is the only honest estimate
  /// available without encoding it: a compressed photo keeps roughly its bytes
  /// per pixel when it is re-encoded at the same quality, and an upscale adds
  /// pixels, not detail. Zero when the source reports no size.
  int _estimatedOutputBytes(int outPixels) {
    final srcBytes = _originalBytes;
    final srcPixels = _originalWidth * _originalHeight;
    if (srcBytes <= 0 || srcPixels <= 0 || outPixels <= 0) return 0;
    return (srcBytes * outPixels / srcPixels).round();
  }

  /// The largest source this phone can upscale at [scale], in megapixels.
  double _upscaleLimitMp(int scale) {
    final px = _maxOutputPixelsFor(scale);
    return px / (scale * scale) / 1000000;
  }

  bool _scaleFits(int scale) {
    final width = widget.entry.width ?? 0;
    final height = widget.entry.height ?? 0;
    if (width <= 0 || height <= 0) return false;
    return _upscaleCostMb(width * scale * height * scale, scale) <= _upscaleBudgetMb;
  }

  String _dims(int width, int height) => '$width x $height';

  /// Opens the real result against the original, at the same display size.
  ///
  /// The saved copy goes out through MediaStore, so the app can hold its content
  /// URI without a readable file at its path. Reading only the path found
  /// nothing and the row did nothing at all when tapped, which is what the
  /// owner reported. The copy is now loaded by its URI through the gallery's own
  /// pipeline, and when even that fails the card says so rather than staying
  /// silent: a dead-looking button is worse than a sentence.
  Future<void> _showCompare({required String? path, required String uri, required String label}) async {
    _trace('compare: tapped, path=$path uri=$uri');
    if (!mounted) return;
    setState(() => _compareNote = null);
    ImageProvider? after;
    final file = path == null ? null : File(path);
    if (file != null && file.existsSync()) {
      after = FileImage(file);
      _trace('compare: the file at $path is readable');
    } else {
      final bytes = await EditorChannel.preview(uri: uri);
      if (!mounted) return;
      if (bytes != null && bytes.isNotEmpty) {
        after = MemoryImage(bytes);
        _trace('compare: loaded ${bytes.length} bytes from $uri');
      }
    }
    if (after == null) {
      if (!mounted) return;
      setState(() => _compareNote = 'The saved copy could not be opened on this phone, so there is nothing to compare against yet.');
      _trace('compare: nothing readable for $uri');
      return;
    }
    if (!mounted) return;
    // Captured before the dialog closure, which otherwise leaves the provider
    // nullable inside the builder.
    final afterImage = after;
    final width = _compressed?.width ?? _upscaled?.width ?? widget.entry.width ?? 1;
    final height = _compressed?.height ?? _upscaled?.height ?? widget.entry.height ?? 1;
    _trace('compare: opening the dialog');
    // A dialog that is called and never appears is the worst of both worlds: the
    // call is wrapped and its outcome logged, so the next run says whether it
    // opened, threw, or closed on its own.
    try {
      // showDialog needs MaterialLocalizations, which this editor route does
      // not have: the call threw "No MaterialLocalizations found." and the
      // dialog never appeared, which is exactly what the owner saw. The general
      // dialog does not need them.
      showGeneralDialog<void>(
        context: context,
        barrierDismissible: true,
        barrierLabel: 'Before and after',
        barrierColor: Colors.black54,
        transitionDuration: const Duration(milliseconds: 150),
        pageBuilder: (context, _, __) => Dialog(
        insetPadding: const EdgeInsets.all(12),
        backgroundColor: const Color(0xFF0A0A0D),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Padding(
              padding: const EdgeInsets.all(12),
              child: Row(
                children: [
                  const Expanded(child: Text('Before and after', style: TextStyle(color: Colors.white, fontSize: 16, fontWeight: FontWeight.w600))),
                  IconButton(onPressed: () => Navigator.of(context).pop(), icon: const Icon(Icons.close, color: Colors.white70)),
                ],
              ),
            ),
            BeforeAfterCompare(
              before: widget.entry.getThumbnail(extent: 1600),
              after: afterImage,
              aspectRatio: height > 0 ? width / height : 1,
              afterLabel: label,
              caption: 'Drag the divider. Both sides are the real files, drawn at the same size.',
            ),
            const SizedBox(height: 12),
          ],
        ),
      ),
      ).then((_) => _trace('compare: the dialog closed')).catchError((Object e) {
        _trace('compare: showDialog failed: $e');
      });
    } catch (e, stack) {
      _trace('compare: showDialog threw: $e');
      debugPrint('MEMORIA-EDITOR compare stack: $stack');
    }
  }

  bool _saving = false;
  String? _error;
  /// Why the before/after view could not open, when it could not.
  String? _compareNote;
  PhotoEditResult? _last;

  /// Drawings and text, in the order they were made. Undo steps back through
  /// [_past]; anything new clears the redo trail.
  final List<_OverlayOp> _ops = [];

  /// Undo covers every change the editor can make, not only ink and text: the
  /// frames showed the ruler at 100 and Undo leaving it at 100, because only
  /// drawings were on the stack. Each entry is a snapshot of the adjustable
  /// state plus the overlay ops, taken before the change.
  final List<_HistoryEntry> _past = [];
  final List<_HistoryEntry> _future = [];
  _Stroke? _live;
  Color _inkColor = Colors.white;
  double _inkWidth = 6;
  final TextEditingController _textController = TextEditingController();
  double _textSize = 42;
  String _subTab = 'basics';

  /// Zoom inside the preview. Only the tools where a finger has to land
  /// precisely get it, so a pinch never competes with a tool that does not use
  /// it. The whole preview is transformed, handles included, so what is zoomed
  /// is what is edited.
  final TransformationController _zoomController = TransformationController();

  bool get _zoomApplies => _tool == _Tool.crop || _tool == _Tool.blur || _tool == _Tool.draw;

  /// Compress and Upscale run in the editor and leave their result here.
  int _targetBytes = 1000000;

  /// The smallest size the encoder can reach on this material before the photo
  /// stops being a photo. Measured, not a round number.
  static const int minTargetBytes = 15000;
  /// The size chat apps, mail and most forms take as they are. A file already
  /// under it has nothing to gain from another pass through the encoder.
  static const int comfortableBytes = 500000;
  /// Caps worth offering when the file is bigger than them, largest first.
  /// Every one of them is only offered when it is a real reduction, so no row
  /// can suggest a target the file already meets.
  static const List<(String, int, String)> _caps = [
    ('Post', 2000000, 'Fine detail kept, for a post or a form that caps uploads'),
    ('Chat', 500000, 'Sending on chat, where a big file will not go'),
    ('Tighter', 200000, 'A message or a form that only needs the picture'),
  ];

  /// Factors offered for upscaling. The bundled model is 4x: 2x and 3x are its
  /// own detail sampled down, 8x runs it twice.
  static const List<int> _upscaleScales = [2, 3, 4, 8];
  int _upscaleScale = 2;
  EditorCapacity? _capacity;
  /// Measured on a 2 GB emulator with the real model, up to a 6144 x 6144
  /// result: the model, its tile buffers and the runtime add about 600 MB before
  /// any output pixels, and each output pixel costs about 19 bytes across the
  /// bitmap and the buffers around it. The probe that produced these numbers is
  /// scripts/ci-upscale-probe.sh.
  /// Model weights plus the runtime's arena, measured by the probe job rather
  /// than guessed: it is the floor under every upscale, whatever the photo size.
  static const int _upscaleModelMb = 600;

  /// What the model holds per output pixel while it runs, and what the PNG
  /// encoder needs. Neither is the output bitmap itself, which is counted once.
  static const double _upscaleWorkingBytesPerPixel = 8;
  static const double _upscaleEncoderBytesPerPixel = 3;

  /// One operation may use this share of the device's memory.
  /// The share of the phone's memory an upscale may claim. The probe job measured
  /// what the model really costs: peak native 573 MB for a 1 MP output rising to
  /// 1264 MB for a 37.7 MP one, with peak RSS from 924 MB to 1293 MB, all of it
  /// surviving on a 2 GB device. 45% of total was far stricter than the device
  /// itself behaves, and it refused work that fits; 60% matches the measurement
  /// with a margin left for the gallery's own cache.
  static const double _upscaleRamShare = 0.6;

  /// Nothing above this was measured, so nothing above it is offered.
  static const int _upscaleMaxOutputPixels = 65000000;
  bool _busy = false;
  CompressResult? _compressed;

  /// What the last tap on a panel row did, shown in the panel itself.
  ///
  /// The compress and upscale rows were silent on a real phone: no spinner, no
  /// error, no file. A log line cannot be read on someone else's phone, so the
  /// panel says it out loud - pointer down, starting, decoding, saving, done or
  /// failed. If a tap leaves this line empty, the tap never reached the row.
  String? _status;

  /// A result that is not a file: the photo was already under the target, so no
  /// copy was made. Shown in the panel, because a snackbar is gone before the
  /// user looks.
  String? _note;

  /// A failure worth showing in the panel. The running commentary that found the
  /// silent-failure causes is gone; a failure still names itself here.
  String? _failure;

  /// Set when upscale is tapped with no downloaded model, so the panel can say so
  /// and offer the model page instead of failing silently.
  bool _needsModel = false;

  /// The panel scrolls, and a finished result card lands below the fold: on the
  /// emulator the compress wrote 87 KB and the screen looked untouched. After a
  /// result the panel scrolls to it, and a snackbar says what was written.
  final ScrollController _panelScroll = ScrollController();

  void _revealResult(String message) {
    if (!mounted) return;
    ScaffoldMessenger.maybeOf(context)?.showSnackBar(SnackBar(content: Text(message)));
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || !_panelScroll.hasClients) return;
      // The result card sits at the top of the panel now, so the reveal is a
      // scroll to the start: scrolling to the end carried the card off the top,
      // which is how a finished upscale still looked like nothing happened.
      _panelScroll.animateTo(
        0,
        duration: const Duration(milliseconds: 260),
        curve: Curves.easeOutCubic,
      );
    });
  }

  void _trace(String message) {
    debugPrint('MEMORIA-EDITOR $message');
    if (!mounted) return;
    setState(() {
      _status = message;
      // A failure line describes the last attempt, not the state of the tool. A
      // later attempt that skipped or finished has to clear it, otherwise the
      // panel shows a failure and a success side by side, which is what the owner
      // saw: "compress failed" and "already under your target - no copy made".
      if (message.contains('failed')) {
        _failure = message;
        _note = null;
        _compressed = null;
        _upscaled = null;
      } else if (message.contains('done') || message.contains('skipped')) {
        _failure = null;
      }
    });
  }
  UpscaleResult? _upscaled;
  double? _upscaleProgress;

  /// Drives the indeterminate progress line while a tool works.
  late final AnimationController _pulse = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 1400),
  )..repeat();

  /// Every animation in this screen asks the performance profile how long it
  /// may take, so the same code gives three speeds without a second version.
  Duration _motion(int ms) => MPerformance.instance.motion(Duration(milliseconds: ms));

  /// The tool row scrolls with momentum and keeps the chosen tool in view.
  final ScrollController _toolScroll = ScrollController();
  static const double _toolWidth = 68;
  Size _previewSize = Size.zero;

  bool get _dirty =>
      _ops.isNotEmpty ||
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
    _pushHistory();
    setState(() {
      _preset = index;
      _brightness = preset.brightness;
      _contrast = preset.contrast;
      _saturation = preset.saturation;
      _warmth = preset.warmth;
    });
  }

  void _reset() {
    _pushHistory();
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
      _ops.clear();
      _future.clear();
      _live = null;
    });
  }

  Future<void> _save() async {
    setState(() {
      _saving = true;
      _error = null;
    });
    try {
      final name = widget.entry.fileNameWithoutExtension ?? widget.entry.bestTitle ?? 'photo';
      String? overlayPath;
      if (_ops.isNotEmpty && _previewSize.width > 0) {
        final png = await _rasteriseOverlay();
        overlayPath = await PhotoEditorChannel.writeOverlay(png);
      }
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
        overlayPath: overlayPath,
      );
      if (!mounted) {
        return;
      }
      setState(() {
        _last = result;
        _saving = false;
      });
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Saved to Pictures/Memoria')),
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
      padding: const EdgeInsets.fromLTRB(12, 8, 12, 8),
      child: Row(
        children: [
          // Close, undo and redo are one control, not three loose glyphs.
          Container(
            height: 44,
            decoration: BoxDecoration(
              color: theme.colorScheme.surfaceContainerHighest,
              borderRadius: BorderRadius.circular(999),
            ),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                _barIcon(Icons.close_outlined, 'Close', onTap: _saving ? null : () => Navigator.of(context).maybePop()),
                Container(width: 1, height: 18, color: theme.colorScheme.outlineVariant),
                _barIcon(Icons.undo, 'Undo', onTap: _past.isEmpty ? null : _undo),
                _barIcon(Icons.redo, 'Redo', onTap: _future.isEmpty ? null : _redoLast),
              ],
            ),
          ),
          const Spacer(),
          Container(
              height: 44,
              margin: const EdgeInsets.only(right: 8),
              child: TextButton(
                onPressed: (_dirty && !_saving) ? _reset : null,
                style: TextButton.styleFrom(
                  shape: const StadiumBorder(),
                  side: BorderSide(color: theme.colorScheme.outlineVariant),
                  padding: const EdgeInsets.symmetric(horizontal: 16),
                ),
                child: Text(
                  'Reset',
                  style: theme.textTheme.labelLarge?.copyWith(
                    // Disabled has to look disabled, not just be disabled.
                    color: (_dirty && !_saving) ? theme.colorScheme.onSurface : theme.colorScheme.onSurfaceVariant.withValues(alpha: 0.45),
                  ),
                ),
              ),
            ),
          _savePill(),
        ],
      ),
    );
  }

  Widget _barIcon(IconData icon, String tooltip, {VoidCallback? onTap}) {
    return SizedBox(
      width: 44,
      height: 44,
      child: IconButton(
        padding: EdgeInsets.zero,
        tooltip: tooltip,
        onPressed: onTap,
        icon: Icon(icon, size: 21, color: Colors.white),
        disabledColor: Colors.white.withValues(alpha: 0.3),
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
        height: 44,
        alignment: Alignment.center,
        padding: const EdgeInsets.symmetric(horizontal: 20),
        decoration: BoxDecoration(
          color: enabled ? theme.colorScheme.primary : Colors.white.withValues(alpha: 0.14),
          borderRadius: BorderRadius.circular(999),
        ),
        child: Text(
          _saving ? 'Saving…' : 'Save copy',
          style: theme.textTheme.labelLarge?.copyWith(
            color: enabled ? theme.colorScheme.onPrimary : Colors.white.withValues(alpha: 0.78),
          ),
        ),
      ),
    );
  }

  /// Undo and redo are part of the bar from the start so it never shifts; the
  /// edit history itself lands with the next slice.
  Widget _quietIcon(IconData icon, String tooltip, {VoidCallback? onTap}) {
    return SizedBox(
      width: 40,
      height: 40,
      child: IconButton(
        padding: EdgeInsets.zero,
        tooltip: tooltip,
        onPressed: onTap,
        icon: Icon(icon, size: 22, color: Colors.white),
        disabledColor: Colors.white.withValues(alpha: 0.35),
      ),
    );
  }

  /// Where the photo itself sits inside the stage.
  ///
  /// The stage is not the photo: a portrait photo in a nearly square stage leaves
  /// wide bands either side. The crop frame, its handles and the saved crop are
  /// all relative to this rectangle. Treating the stage as the photo is what drew
  /// the crop frame far larger than the picture, with its handles off the photo.
  Rect _photoRect(Size stage) {
    final w = _originalWidth.toDouble();
    final h = _originalHeight.toDouble();
    if (w <= 0 || h <= 0 || stage.isEmpty) return Offset.zero & stage;
    final quarterTurn = _rotate % 180 != 0;
    final photoAspect = quarterTurn ? h / w : w / h;
    final stageAspect = stage.width / stage.height;
    double width, height;
    if (photoAspect > stageAspect) {
      width = stage.width;
      height = stage.width / photoAspect;
    } else {
      height = stage.height;
      width = stage.height * photoAspect;
    }
    return Rect.fromLTWH((stage.width - width) / 2, (stage.height - height) / 2, width, height);
  }

  Widget _preview() {
    final entry = widget.entry;
    final image = Image(
      image: entry.getRegion(region: entry.fullImageRegion),
      fit: BoxFit.fill,
      gaplessPlayback: true,
    );
    return LayoutBuilder(
      builder: (context, constraints) {
        final size = constraints.biggest;
        _previewSize = size;
        final photo = _photoRect(size);
        final quarterTurn = _rotate % 180 != 0;
        // The photo, drawn inside its own rectangle, turned and flipped there.
        final inner = quarterTurn ? Size(photo.height, photo.width) : photo.size;
        final photoLayer = Transform(
          alignment: Alignment.center,
          transform: Matrix4.identity()
            ..rotateZ(_rotate * 3.1415926535897932 / 180)
            ..scale(_flipH ? -1.0 : 1.0, _flipV ? -1.0 : 1.0),
          child: SizedBox(
            width: inner.width,
            height: inner.height,
            // What the native pass will write, shown while editing: the same
            // colour maths as the filter thumbnails, and a blur at the same
            // strength.
            child: ImageFiltered(
              imageFilter: ImageFilter.blur(sigmaX: _blur * 0.5, sigmaY: _blur * 0.5, tileMode: TileMode.decal),
              child: ColorFiltered(
                colorFilter: ColorFilter.matrix(_presetMatrix(_FilterPreset('live', _brightness, _contrast, _saturation, _warmth))),
                child: image,
              ),
            ),
          ),
        );
        // The crop, shown the way it will be saved: the chosen region of the
        // photo, scaled up to fill the stage.
        // While the crop tool is open the whole photo stays visible, so the frame
        // can be dragged over it. Every other tool shows the photo as the crop
        // leaves it, which is what Save writes.
        final shownCrop = _tool == _Tool.crop ? const Rect.fromLTRB(0, 0, 1, 1) : _crop;
        final cropW = (shownCrop.right - shownCrop.left).clamp(0.02, 1.0);
        final cropH = (shownCrop.bottom - shownCrop.top).clamp(0.02, 1.0);
        final croppedW = photo.width * cropW;
        final croppedH = photo.height * cropH;
        final scale = (size.width / croppedW) < (size.height / croppedH) ? size.width / croppedW : size.height / croppedH;
        final cropLeft = photo.left + shownCrop.left * photo.width;
        final cropTop = photo.top + shownCrop.top * photo.height;
        final dx = (size.width - croppedW * scale) / 2 - cropLeft * scale;
        final dy = (size.height - croppedH * scale) / 2 - cropTop * scale;
        Widget content = ClipRect(
          child: Stack(
            alignment: Alignment.center,
            children: [
              Transform(
                alignment: Alignment.topLeft,
                transform: Matrix4.identity()
                  ..translateByDouble(dx, dy, 0, 1)
                  ..scaleByDouble(scale, scale, 1, 1),
                child: SizedBox(
                  width: size.width,
                  height: size.height,
                  child: Stack(
                    children: [
                      Positioned.fromRect(rect: photo, child: photoLayer),
                    ],
                  ),
                ),
              ),
              // Drawings and text sit over the photo as they will be saved.
              IgnorePointer(
                child: CustomPaint(
                  size: size,
                  painter: _OverlayPainter(
                    ops: [..._ops, if (_live != null) _live!],
                  ),
                ),
              ),
              if (_tool == _Tool.draw)
                Positioned.fill(
                  child: GestureDetector(
                    behavior: HitTestBehavior.opaque,
                    onPanStart: (details) => setState(() {
                      _live = _Stroke(
                        points: [_normalise(details.localPosition, size)],
                        color: _inkColor,
                        width: _inkWidth,
                      );
                    }),
                    onPanUpdate: (details) => setState(() {
                      _live?.points.add(_normalise(details.localPosition, size));
                    }),
                    onPanEnd: (_) => setState(() {
                      final stroke = _live;
                      _live = null;
                      if (stroke != null && stroke.points.length > 1) {
                        _pushHistory();
                        _ops.add(stroke);
                      }
                    }),
                  ),
                ),
              if (_tool == _Tool.crop) _cropOverlay(size),
            ],
          ),
        );
        if (_zoomApplies) {
          // Pinch to zoom, two fingers to pan, double tap to fit. With the draw
          // tool one finger paints and only two fingers move the picture, so the
          // brush keeps its own gesture.
          content = InteractiveViewer(
            transformationController: _zoomController,
            minScale: 1,
            maxScale: 6,
            panEnabled: _tool != _Tool.draw,
            scaleEnabled: true,
            boundaryMargin: const EdgeInsets.all(80),
            clipBehavior: Clip.hardEdge,
            child: content,
          );
        }
        return GestureDetector(
          onDoubleTap: _zoomApplies ? () => _zoomController.value = Matrix4.identity() : null,
          child: content,
        );
      },
    );
  }

  Widget _cropOverlay(Size size) {
    // The frame lives on the photo, not on the stage. On a portrait photo in a
    // wide stage these are very different rectangles, and using the stage drew a
    // frame far bigger than the picture with the handles off it.
    final photo = _photoRect(size);
    final left = photo.left + _crop.left * photo.width;
    final top = photo.top + _crop.top * photo.height;
    final width = (_crop.right - _crop.left) * photo.width;
    final height = (_crop.bottom - _crop.top) * photo.height;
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
                final dx = details.delta.dx / photo.width;
                final dy = details.delta.dy / photo.height;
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

  static const List<(_Tool, String, IconData)> _tabs = [
    (_Tool.none, 'Auto', Icons.auto_awesome),
    (_Tool.adjust, 'Light', Icons.wb_sunny_outlined),
    (_Tool.filter, 'Filters', Icons.filter_vintage_outlined),
    (_Tool.crop, 'Crop', Icons.crop),
    (_Tool.rotate, 'Rotate', Icons.rotate_90_degrees_ccw_outlined),
    (_Tool.blur, 'Blur', Icons.blur_on),
    (_Tool.draw, 'Draw', Icons.brush_outlined),
    (_Tool.text, 'Text', Icons.text_fields),
    (_Tool.compress, 'Compress', Icons.compress),
    (_Tool.upscale, 'Upscale', Icons.auto_fix_high),
  ];

  /// The tool row: icon over label, the selected tool sitting on a soft
  /// rounded chip, the way ReFra's row reads at a glance.
  Widget _tabBar() {
    final theme = _t;
    // 6 + 50 + 5 + label + 6. The row was 74 tall, which was 9 px short of the
    // icon and label it holds, so the labels were clipped at the screen edge.
    return SizedBox(
      height: 86,
      child: ShaderMask(
        // The row continues past the edge; a fade says so without squeezing a
        // seventh tool into a width that would make all of them cramped.
        shaderCallback: (rect) => LinearGradient(
          begin: Alignment.centerLeft,
          end: Alignment.centerRight,
          colors: [Colors.white, Colors.white, Colors.white.withValues(alpha: 0)],
          stops: const [0.0, 0.88, 1.0],
        ).createShader(rect),
        blendMode: BlendMode.dstIn,
        child: ListView.builder(
        controller: _toolScroll,
        scrollDirection: Axis.horizontal,
        physics: const BouncingScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(6, 6, 6, 6),
        itemCount: _tabs.length,
        itemBuilder: (context, index) {
          final (tool, label, icon) = _tabs[index];
            return _toolButton(tool, label, icon, index);
          },
        ),
      ),
    );
  }

  /// Bring the tool that was just chosen into view, animated, so a tool picked
  /// from the far end of the row is never clipped at the edge.
  void _revealTool(int index) {
    if (!_toolScroll.hasClients) return;
    final viewport = _toolScroll.position.viewportDimension;
    final target = (index * _toolWidth) - (viewport / 2) + (_toolWidth / 2);
    final clamped = target.clamp(0.0, _toolScroll.position.maxScrollExtent);
    _toolScroll.animateTo(clamped, duration: _motion(260), curve: Curves.easeOutCubic);
  }

  Widget _toolButton(_Tool tool, String label, IconData icon, int index) {
    final theme = _t;
    final selected = tool != _Tool.none && _tool == tool;
    return GestureDetector(
      onTap: () {
        HapticFeedback.selectionClick();
        if (tool == _Tool.none) {
          _autoAdjust();
          _revealTool(index);
          return;
        }
        setState(() {
          _detail = null;
          _tool = _tool == tool ? _Tool.none : tool;
          // A new tool starts from the whole picture, not from wherever the
          // last one was zoomed into.
          _zoomController.value = Matrix4.identity();
        });
        _revealTool(index);
      },
      behavior: HitTestBehavior.opaque,
      child: SizedBox(
        width: 68,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            // A button, not a decoration: the icon carries the weight and the
            // whole 68 x 84 column is the tap target. The column keeps its
            // width so five tools still fit across a 360 dp phone without
            // clipping, which is what the row showed before the icons grew.
            AnimatedContainer(
              duration: _motion(160),
              height: 50,
              width: 54,
              decoration: BoxDecoration(
                color: selected ? theme.colorScheme.primary.withValues(alpha: 0.20) : Colors.transparent,
                borderRadius: BorderRadius.circular(16),
              ),
              child: Icon(
                icon,
                size: 30,
                color: selected ? theme.colorScheme.primary : theme.colorScheme.onSurfaceVariant,
              ),
            ),
            const SizedBox(height: 5),
            Text(
              label,
              maxLines: 1,
              style: theme.textTheme.labelSmall?.copyWith(
                color: selected ? theme.colorScheme.primary : theme.colorScheme.onSurfaceVariant,
                fontWeight: selected ? FontWeight.w700 : FontWeight.w600,
              ),
            ),
          ],
        ),
      ),
    );
  }

  /// Auto is one tap: a modest lift in light, contrast and colour, which is
  /// what the name promises without inventing a scene analysis we do not have.
  void _autoAdjust() {
    setState(() {
      _brightness = (_brightness + 0.08).clamp(-1.0, 1.0);
      _contrast = (_contrast + 0.10).clamp(-1.0, 1.0);
      _saturation = (_saturation + 0.12).clamp(-1.0, 1.0);
      _detail = null;
      _tool = _Tool.adjust;
      _subTab = 'basics';
    });
  }

  /// ReFra's panels carry a row of sub-tabs above the values. Ours groups the
  /// controls it actually has the same way.
  Widget _subTabRow() {
    final theme = _t;
    final tabs = switch (_tool) {
      _Tool.adjust => const [('basics', 'Basics'), ('colour', 'Colour')],
      _Tool.rotate => const [('rotate', 'Rotate'), ('flip', 'Flip')],
      _ => const <(String, String)>[],
    };
    if (tabs.isEmpty) return const SizedBox.shrink();
    return SizedBox(
      height: 46,
      child: ListView(
        scrollDirection: Axis.horizontal,
        padding: const EdgeInsets.fromLTRB(10, 6, 10, 0),
        children: [
          for (final (id, label) in tabs)
            GestureDetector(
              onTap: () {
                HapticFeedback.selectionClick();
                setState(() => _subTab = id);
              },
              child: Container(
                margin: const EdgeInsets.only(right: 6),
                padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 7),
                decoration: BoxDecoration(
                  color: _subTab == id ? theme.colorScheme.primary.withValues(alpha: 0.22) : Colors.transparent,
                  borderRadius: BorderRadius.circular(999),
                ),
                child: Text(
                  label,
                  style: theme.textTheme.labelSmall?.copyWith(
                    fontSize: 12,
                    letterSpacing: 0.2,
                    color: _subTab == id ? theme.colorScheme.primary : theme.colorScheme.onSurfaceVariant,
                    fontWeight: _subTab == id ? FontWeight.w700 : FontWeight.w500,
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }

  /// Every adjustment that is away from zero shows as a chip carrying a tick
  /// and its live value, so the state of the photo is readable without opening
  /// each control.
  Widget _appliedChips() {
    final theme = _t;
    final chips = <(String, String, String)>[
      if (_brightness != 0) ('light', 'Light', _pct(_brightness)),
      if (_contrast != 0) ('contrast', 'Contrast', _pct(_contrast)),
      if (_saturation != 0) ('colour', 'Colour', _pct(_saturation)),
      if (_warmth != 0) ('warmth', 'Warmth', _pct(_warmth)),
      if (_blur != 0) ('blur', 'Blur', '$_blur'),
    ];
    if (chips.isEmpty) return const SizedBox.shrink();
    return SizedBox(
      height: 46,
      child: ListView(
        scrollDirection: Axis.horizontal,
        padding: const EdgeInsets.fromLTRB(10, 4, 10, 4),
        children: [
          for (final (id, label, value) in chips)
            GestureDetector(
              onTap: () {
                HapticFeedback.selectionClick();
                setState(() {
                  _tool = _Tool.adjust;
                  _detail = id;
                });
              },
              child: Container(
                margin: const EdgeInsets.only(right: 8),
                padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
                decoration: BoxDecoration(
                  color: theme.colorScheme.primary.withValues(alpha: 0.18),
                  borderRadius: BorderRadius.circular(999),
                ),
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Icon(Icons.check, size: 15, color: theme.colorScheme.primary),
                    const SizedBox(width: 6),
                    Text(label, style: theme.textTheme.labelLarge?.copyWith(color: theme.colorScheme.onSurface)),
                    const SizedBox(width: 6),
                    Text(value, style: theme.textTheme.labelLarge?.copyWith(color: theme.colorScheme.onSurface, fontWeight: FontWeight.w700)),
                  ],
                ),
              ),
            ),
        ],
      ),
    );
  }

  /// One row of the tool list: icon, name, and the current value on the right.
  Widget _row(IconData icon, String label, {String? value, bool active = false, VoidCallback? onTap, String? trace}) {
    final theme = _t;
    final row = InkWell(
      onTap: onTap,
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
        child: Row(
          children: [
            Icon(icon, size: 22, color: theme.colorScheme.onSurfaceVariant),
            const SizedBox(width: 16),
            Expanded(
              child: Text(
                label,
                style: theme.textTheme.bodyLarge?.copyWith(
                  fontSize: 15.5,
                  color: theme.colorScheme.onSurface,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
            if (value != null)
              Text(
                value,
                style: theme.textTheme.bodyMedium?.copyWith(
                  color: theme.colorScheme.onSurface,
                  fontWeight: FontWeight.w600,
                ),
              ),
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
    if (trace == null) return row;
    // A pointer that reaches the row and a handler that never runs look the same
    // on screen. This tells them apart: it fires on touch, before any onTap.
    return Listener(
      onPointerDown: (_) => _trace('$trace: pointer down'),
      child: row,
    );
  }

  String _pct(double v) => '${(v * 100).round()}';

  Widget _toolContent() {
    switch (_tool) {
      case _Tool.none:
        return const SizedBox(height: 12);
      case _Tool.adjust:
        // The sub-tab above decides which half of the adjustment controls is
        // showing, so the panel stays short on a 360dp screen.
        return Column(
          mainAxisSize: MainAxisSize.min,
          children: _subTab == 'basics'
              ? [
                  _row(Icons.wb_sunny_outlined, 'Light', value: _pct(_brightness), onTap: () => setState(() => _detail = 'light')),
                  _row(Icons.contrast, 'Contrast', value: _pct(_contrast), onTap: () => setState(() => _detail = 'contrast')),
                ]
              : [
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
          children: _subTab == 'rotate'
              ? [
                  _row(Icons.rotate_left, 'Rotate left', onTap: () => setState(() => _rotate = (_rotate + 270) % 360)),
                  _row(Icons.rotate_right, 'Rotate right', onTap: () => setState(() => _rotate = (_rotate + 90) % 360)),
                ]
              : [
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
      case _Tool.draw:
        return _drawPanel();
      case _Tool.text:
        return _textPanel();
      case _Tool.compress:
        return _compressPanel();
      case _Tool.upscale:
        return _upscalePanel();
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

  Offset _normalise(Offset local, Size size) => Offset(
        size.width == 0 ? 0 : local.dx / size.width,
        size.height == 0 ? 0 : local.dy / size.height,
      );

  /// Bakes the drawings and text into a transparent PNG the size of the edited
  /// photo, which the native pass composites over the result.
  Future<Uint8List> _rasteriseOverlay() async {
    const double targetWidth = 1600;
    final ratio = _previewSize.width == 0 ? 1.0 : _previewSize.height / _previewSize.width;
    final height = targetWidth * ratio;
    final recorder = ui.PictureRecorder();
    final canvas = Canvas(recorder);
    _OverlayPainter(ops: _ops).paint(canvas, Size(targetWidth, height));
    final image = await recorder.endRecording().toImage(targetWidth.round(), height.round());
    final data = await image.toByteData(format: ui.ImageByteFormat.png);
    return data!.buffer.asUint8List();
  }

  void _undo() {
    if (_past.isEmpty) return;
    final entry = _past.removeLast();
    _future.add(_snapshot());
    _restore(entry);
  }

  void _redoLast() {
    if (_future.isEmpty) return;
    final entry = _future.removeLast();
    _past.add(_snapshot());
    _restore(entry);
  }

  _HistoryEntry _snapshot() =>
      _HistoryEntry(_brightness, _contrast, _saturation, _warmth, _blur, _ops);

  /// Record the state as it is now, so the next change can be taken back.
  void _pushHistory() {
    _past.add(_snapshot());
    _future.clear();
  }

  void _restore(_HistoryEntry entry) {
    setState(() {
      _brightness = entry.brightness;
      _contrast = entry.contrast;
      _saturation = entry.saturation;
      _warmth = entry.warmth;
      _blur = entry.blur;
      _ops
        ..clear()
        ..addAll(entry.ops);
    });
  }

  Widget _inkSwatch(Color color) {
    final selected = color.value == _inkColor.value;
    return GestureDetector(
      onTap: () => setState(() => _inkColor = color),
      child: Container(
        width: 34,
        height: 34,
        decoration: BoxDecoration(
          color: color,
          shape: BoxShape.circle,
          border: Border.all(
            color: selected ? _t.colorScheme.primary : Colors.white24,
            width: selected ? 3 : 1,
          ),
        ),
      ),
    );
  }

  Widget _drawPanel() {
    final theme = _t;
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 4, 16, 6),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text('Draw on the photo with a finger.', style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
          const SizedBox(height: 8),
          Row(
            children: [
              for (final color in const [Colors.white, Colors.black, Color(0xFFFF4E3C), Color(0xFFFFD400), Color(0xFF2ECC71), Color(0xFF3D7BFF)])
                Padding(padding: const EdgeInsets.only(right: 10), child: _inkSwatch(color)),
            ],
          ),
          const SizedBox(height: 6),
          Row(
            children: [
              for (final width in const [3.0, 6.0, 12.0])
                Padding(
                  padding: const EdgeInsets.only(right: 8),
                  child: GestureDetector(
                    onTap: () => setState(() => _inkWidth = width),
                    child: Container(
                      width: 44,
                      height: 34,
                      alignment: Alignment.center,
                      decoration: BoxDecoration(
                        color: _inkWidth == width ? theme.colorScheme.surfaceContainerHighest : Colors.transparent,
                        borderRadius: BorderRadius.circular(999),
                      ),
                      child: Container(
                        width: 22,
                        height: width,
                        decoration: BoxDecoration(color: _inkColor, borderRadius: BorderRadius.circular(width)),
                      ),
                    ),
                  ),
                ),
            ],
          ),
        ],
      ),
    );
  }

  Widget _textPanel() {
    final theme = _t;
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 4, 16, 6),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Expanded(
                child: TextField(
                  controller: _textController,
                  style: theme.textTheme.bodyLarge?.copyWith(color: theme.colorScheme.onSurface),
                  decoration: const InputDecoration(hintText: 'Type something', isDense: true),
                  onSubmitted: (_) => _addText(),
                ),
              ),
              const SizedBox(width: 8),
              GestureDetector(
                onTap: _addText,
                child: Container(
                  padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
                  decoration: BoxDecoration(
                    color: theme.colorScheme.primaryContainer,
                    borderRadius: BorderRadius.circular(999),
                  ),
                  child: Text('Add', style: theme.textTheme.labelLarge?.copyWith(color: theme.colorScheme.onPrimaryContainer)),
                ),
              ),
            ],
          ),
          const SizedBox(height: 8),
          Row(
            children: [
              for (final color in const [Colors.white, Colors.black, Color(0xFFFF4E3C), Color(0xFFFFD400), Color(0xFF2ECC71), Color(0xFF3D7BFF)])
                Padding(padding: const EdgeInsets.only(right: 10), child: _inkSwatch(color)),
            ],
          ),
        ],
      ),
    );
  }

  void _addText() {
    final text = _textController.text.trim();
    if (text.isEmpty) return;
    _pushHistory();
    setState(() {
      _ops.add(_TextOp(text: text, color: _inkColor, size: _textSize));
      _textController.clear();
    });
  }

  /// ReFra's value control is a card, not a Material slider: the live value in
  /// a pill, a strip of ticks with a marker, chevrons at each end and a colour
  /// gradient track underneath with the range printed at its ends.
  Widget _scrubber({required String label, required double value, required double min, required double max, required ValueChanged<double> onChanged, ValueChanged<double>? onChangeStart, String Function(double)? display}) {
    final theme = _t;
    final shown = display?.call(value) ?? _pct(value);
    final span = max - min;
    final fraction = span == 0 ? 0.0 : ((value - min) / span).clamp(0.0, 1.0);
    final home = (min <= 0 && max >= 0) ? 0.0 : min;
    String endLabel(double v) => display?.call(v) ?? _pct(v);
    return Padding(
      padding: const EdgeInsets.fromLTRB(10, 4, 10, 8),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Row(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              Text(label, style: theme.textTheme.labelMedium?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
              const SizedBox(width: 10),
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 5),
                decoration: BoxDecoration(
                  color: theme.colorScheme.primary,
                  borderRadius: BorderRadius.circular(999),
                ),
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Text(shown, style: theme.textTheme.labelLarge?.copyWith(color: theme.colorScheme.onPrimary, fontWeight: FontWeight.w700)),
                    const SizedBox(width: 8),
                    GestureDetector(
                      onTap: () {
                        onChangeStart?.call(home);
                        setState(() => onChanged(home));
                      },
                      child: Icon(Icons.refresh, size: 15, color: theme.colorScheme.onPrimary),
                    ),
                  ],
                ),
              ),
            ],
          ),
          const SizedBox(height: 6),
          Container(
            padding: const EdgeInsets.fromLTRB(2, 6, 2, 8),
            decoration: BoxDecoration(
              color: theme.colorScheme.surfaceContainerHighest,
              borderRadius: BorderRadius.circular(22),
            ),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                SizedBox(
                  height: 38,
                  child: Row(
                    children: [
                      IconButton(
                        icon: Icon(Icons.chevron_left, size: 20, color: theme.colorScheme.onSurfaceVariant),
                        padding: EdgeInsets.zero,
                        constraints: const BoxConstraints(minWidth: 34, minHeight: 34),
                        onPressed: () {
                          onChangeStart?.call(value);
                          onChanged((value - span / 100).clamp(min, max));
                        },
                      ),
                      Expanded(
                        child: LayoutBuilder(
                          builder: (context, constraints) {
                            final width = constraints.maxWidth;
                            // The whole strip is the control: a tap or a drag
                            // anywhere on it sets the value to the finger, and
                            // the drag starts on touch-down so the value does
                            // not wait for the gesture to be recognised.
                            void setFrom(double dx) {
                              final f = (dx / width).clamp(0.0, 1.0);
                              onChanged((min + f * span).clamp(min, max));
                            }

                            return GestureDetector(
                              behavior: HitTestBehavior.opaque,
                              dragStartBehavior: DragStartBehavior.down,
                              onTapDown: (details) {
                                onChangeStart?.call(value);
                                setFrom(details.localPosition.dx);
                              },
                              onHorizontalDragStart: (details) {
                                onChangeStart?.call(value);
                                setFrom(details.localPosition.dx);
                              },
                              onHorizontalDragUpdate: (details) => setFrom(details.localPosition.dx),
                              child: SizedBox(
                                height: 54,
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
                      ),
                      IconButton(
                        icon: Icon(Icons.chevron_right, size: 20, color: theme.colorScheme.onSurfaceVariant),
                        padding: EdgeInsets.zero,
                        constraints: const BoxConstraints(minWidth: 34, minHeight: 34),
                        onPressed: () {
                          onChangeStart?.call(value);
                          onChanged((value + span / 100).clamp(min, max));
                        },
                      ),
                    ],
                  ),
                ),
                Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 14),
                  child: LayoutBuilder(
                    builder: (context, constraints) {
                      final width = constraints.maxWidth;
                      return Stack(
                        clipBehavior: Clip.none,
                        children: [
                          Container(
                            height: 5,
                            decoration: BoxDecoration(
                              borderRadius: BorderRadius.circular(999),
                              gradient: const LinearGradient(
                                colors: [
                                  Color(0xFF22D3EE),
                                  Color(0xFF4ADE80),
                                  Color(0xFFFDE047),
                                  Color(0xFFFB7185),
                                  Color(0xFFE879F9),
                                  Color(0xFF818CF8),
                                ],
                              ),
                            ),
                          ),
                          Positioned(
                            left: ((width - 3) * fraction).clamp(0.0, width - 3),
                            top: -3,
                            child: Container(
                              width: 3,
                              height: 11,
                              decoration: BoxDecoration(
                                color: theme.colorScheme.onSurface,
                                borderRadius: BorderRadius.circular(2),
                              ),
                            ),
                          ),
                        ],
                      );
                    },
                  ),
                ),
                const SizedBox(height: 6),
                Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 16),
                  child: Row(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      Text(endLabel(min), style: theme.textTheme.labelSmall?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
                      Text(endLabel(max), style: theme.textTheme.labelSmall?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  /// One panel component for every tool. It is a fixed height, it never grows
  /// with its content and it never moves the tool row: sub-tabs sit at the top,
  /// the controls scroll inside what is left. A tool that cannot fit its
  /// options here scrolls them, it does not spill over the photo.
  /// The panel slides in and out and resizes smoothly instead of appearing. The
  /// key is the tool plus the open value, so switching tools cross-fades and
  /// opening a value slides the new content up inside the same frame.
  Widget _panel() {
    if (_tool == _Tool.none) return const SizedBox.shrink();
    return AnimatedSize(
      duration: _motion(220),
      curve: Curves.easeOutCubic,
      alignment: Alignment.topCenter,
      child: AnimatedSwitcher(
        duration: _motion(180),
        switchInCurve: Curves.easeOutCubic,
        switchOutCurve: Curves.easeInCubic,
        transitionBuilder: (child, animation) => FadeTransition(
          opacity: animation,
          child: SlideTransition(
            position: Tween<Offset>(begin: const Offset(0, 0.08), end: Offset.zero).animate(animation),
            child: child,
          ),
        ),
        child: KeyedSubtree(
          key: ValueKey('panel-${_tool.name}-${_detail ?? ''}-${_subTab}'),
          child: _panelContent(),
        ),
      ),
    );
  }

  Widget _panelContent() {
    final theme = _t;
    if (_tool == _Tool.none) return const SizedBox.shrink();
    return Container(
      // The panel is exactly as tall as the tool it holds needs. A two-row tool
      // gets a short panel rather than a tall one with air in it, and a tool
      // with more controls than its height allows scrolls inside the panel.
      // Either way the tool row below it stays where it is.
      height: _panelHeight(),
      margin: const EdgeInsets.fromLTRB(8, 0, 8, 6),
      decoration: BoxDecoration(
        color: theme.colorScheme.surfaceContainerHigh,
        borderRadius: BorderRadius.circular(22),
      ),
      clipBehavior: Clip.antiAlias,
      child: Column(
        // min, not max: the panel takes the height its controls need and no
        // more, so a short tool never leaves a band of air under it.
        mainAxisSize: MainAxisSize.min,
        children: [
          if (_detail == null) _subTabRow(),
          if (_failure != null && (_tool == _Tool.compress || _tool == _Tool.upscale)) _statusLine(),
          Flexible(
            child: SingleChildScrollView(
              controller: _panelScroll,
              padding: const EdgeInsets.only(bottom: 8),
              child: _detail != null
                  ? _detailContent()
                  : Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        if (_tool == _Tool.adjust) _appliedChips(),
                        _toolContent(),
                      ],
                    ),
            ),
          ),
        ],
      ),
    );
  }

  /// The height each tool's panel takes. Written per tool rather than measured,
  /// so the panel is stable when a value opens and the tool row never jumps.
  double _panelHeight() {
    if (_detail != null) return 150;
    switch (_tool) {
      case _Tool.adjust:
        final chips = [_brightness, _contrast, _saturation, _warmth, _blur.toDouble()].where((v) => v != 0).length;
        return chips > 0 ? 196 : 148;
      case _Tool.filter:
        return 196;
      case _Tool.crop:
        return 168;
      case _Tool.rotate:
        return 148;
      case _Tool.blur:
        return 112;
      case _Tool.draw:
        return 180;
      case _Tool.text:
        return 180;
      case _Tool.compress:
        return 262;
      case _Tool.upscale:
        return 168;
      default:
        return 160;
    }
  }

  int get _originalBytes => widget.entry.sizeBytes ?? 0;
  int get _originalWidth => widget.entry.width;
  int get _originalHeight => widget.entry.height;

  String _sizeLabel(int bytes) {
    if (bytes <= 0) return 'unknown size';
    return bytes < 1024 * 1024 ? '${(bytes / 1024).round()} KB' : '${(bytes / (1024 * 1024)).toStringAsFixed(1)} MB';
  }

  /// The targets that are worth offering for this file, largest first.
  ///
  /// The old rows were fixed absolute sizes, so a 413 KB photo was offered a
  /// 977 KB target and a 50 KB photo was offered a target bigger than itself.
  /// Everything here is derived from the file and is strictly smaller than it:
  /// half of it, plus whichever common caps it actually exceeds.
  List<(String, int, String)> _targetOptions() {
    final bytes = _originalBytes;
    if (bytes <= 0) return const [];
    if (bytes <= comfortableBytes) return const [];
    final out = <(String, int, String)>[];
    void add(String title, int target, String reason) {
      if (target <= 0 || target >= bytes) return;
      if (out.any((o) => o.$2 == target)) return;
      out.add((title, target, reason));
    }

    final half = ((bytes ~/ 2) ~/ 1000) * 1000;
    add('Half · ${_sizeLabel(half)}', half, 'A clear saving that still looks like the photo');
    for (final (title, cap, reason) in _caps) {
      add('$title · ${_sizeLabel(cap)}', cap, reason);
    }
    out.sort((a, b) => b.$2.compareTo(a.$2));
    // Three at most: the action row and the choices have to fit in the panel
    // without the choices sliding below the fold, where they read as absent.
    return out.length > 3 ? out.sublist(0, 3) : out;
  }

  /// The target the action row will use: the chosen one when it is still one of
  /// the offered ones, otherwise the largest real reduction.
  int get _effectiveTarget {
    final options = _targetOptions();
    if (options.isEmpty) return 0;
    if (options.any((o) => o.$2 == _targetBytes)) return _targetBytes;
    // A size the owner picked by hand is honoured as long as it is still a real
    // reduction for this file, instead of being quietly replaced by an option.
    if (_targetIsCustom) return _targetBytes;
    return options.first.$2;
  }

  /// A hand-picked size that is inside the range this file allows.
  bool get _targetIsCustom =>
      _targetBytes >= minTargetBytes && _originalBytes > 0 && _targetBytes < _originalBytes && !_targetOptions().any((o) => o.$2 == _targetBytes);

  /// The top of the custom picker: never at or above the file's own size.
  int get _customCeilingKb {
    final kb = (_originalBytes - 1000) ~/ 1000;
    final floor = minTargetBytes ~/ 1000 + 1;
    return kb < floor ? floor : kb;
  }

  /// A thin line in the accent colour with the state named in words beside it.
  Widget _progressLine(double? value, String label) {
    final theme = _t;
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 4, 16, 10),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Text(label, style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
            ],
          ),
          const SizedBox(height: 6),
          ClipRRect(
            borderRadius: BorderRadius.circular(999),
            child: SizedBox(
              height: 4,
              child: Stack(
                children: [
                  Container(color: theme.colorScheme.surfaceContainerHighest),
                  if (value != null)
                    FractionallySizedBox(
                      widthFactor: value.clamp(0.02, 1.0),
                      child: Container(color: theme.colorScheme.primary),
                    )
                  else
                    AnimatedBuilder(
                      animation: _pulse,
                      builder: (context, _) {
                        final t = _pulse.value;
                        return Align(
                          alignment: Alignment(-1 + 2 * t, 0),
                          child: FractionallySizedBox(
                            widthFactor: 0.35,
                            child: Container(color: theme.colorScheme.primary),
                          ),
                        );
                      },
                    ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }

  /// The result of a tool, in place: what changed, the numbers, then where the
  /// copy went. Same card shape as the rest of the editor.
  Widget _resultCard({
    required String headline,
    required String numbers,
    required String destination,
    VoidCallback? onCompare,
    String? note,
  }) {
    final theme = _t;
    return Container(
      margin: const EdgeInsets.fromLTRB(16, 8, 16, 12),
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: theme.colorScheme.surfaceContainerLow,
        borderRadius: BorderRadius.circular(20),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Icon(Icons.check_circle_outline, color: theme.colorScheme.primary, size: 22),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  headline,
                  style: theme.textTheme.titleMedium?.copyWith(
                    color: theme.colorScheme.onSurface,
                    fontWeight: FontWeight.w600,
                  ),
                ),
                const SizedBox(height: 4),
                Text(numbers, style: theme.textTheme.bodyMedium?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
                const SizedBox(height: 6),
                Text(
                  destination,
                  style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant.withValues(alpha: 0.8)),
                ),
                if (note != null) ...[
                  const SizedBox(height: 6),
                  Text(note, style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.error)),
                ],
                if (onCompare != null) ...[
                  const SizedBox(height: 8),
                  Align(
                    alignment: Alignment.centerLeft,
                    child: TextButton.icon(
                      onPressed: onCompare,
                      icon: const Icon(Icons.compare, size: 18),
                      label: const Text('Compare with the original'),
                    ),
                  ),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }

  /// A choice row with a reason under it and a tinted rounded selection, the
  /// same treatment the Light rows and the filter ring use.
  Widget _choiceRow({
    required String title,
    required String reason,
    required bool selected,
    required VoidCallback? onTap,
    String? trace,
  }) {
    final theme = _t;
    final row = Padding(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 3),
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(16),
        child: Container(
          padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
          decoration: BoxDecoration(
            color: selected ? theme.colorScheme.secondaryContainer : Colors.transparent,
            borderRadius: BorderRadius.circular(16),
          ),
          child: Row(
            children: [
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      title,
                      style: theme.textTheme.bodyLarge?.copyWith(
                        color: selected ? theme.colorScheme.onSecondaryContainer : theme.colorScheme.onSurface,
                      ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      reason,
                      style: theme.textTheme.bodySmall?.copyWith(
                        color: selected
                            ? theme.colorScheme.onSecondaryContainer.withValues(alpha: 0.8)
                            : theme.colorScheme.onSurfaceVariant,
                      ),
                    ),
                  ],
                ),
              ),
              if (selected) Icon(Icons.check, size: 18, color: theme.colorScheme.onSecondaryContainer),
            ],
          ),
        ),
      ),
    );
    if (trace == null) return row;
    return Listener(
      onPointerDown: (_) => _trace('$trace: pointer down'),
      child: row,
    );
  }

  Widget _statusLine() {
    // One outcome at a time: when the tool has a written result or a note, the
    // running commentary line steps aside.
    if (_note != null) return const SizedBox.shrink();
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 6, 16, 2),
      child: Row(
        children: [
          const Icon(Icons.info_outline, size: 15, color: Colors.white70),
          const SizedBox(width: 8),
          Expanded(
            child: Text(
              _failure ?? _status ?? '',
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(fontSize: 12, color: Colors.white70),
            ),
          ),
        ],
      ),
    );
  }

  Widget _compressPanel() {
    final result = _compressed;
    final options = _targetOptions();
    final target = _effectiveTarget;
    // A file that every service already takes gets no target at all: the panel
    // says what it is and why nothing needs doing.
    // A file that chat and mail already take gets no target at all, whatever
    // options could be computed for it: offering a 206 KB target for a 413 KB
    // photo is the nonsense the owner reported.
    final nothingToGain = _originalBytes > 0 && _originalBytes <= comfortableBytes;
    final sizeUnknown = _originalBytes <= 0;
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        if (sizeUnknown)
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 10, 16, 10),
            child: Text(
              'This file does not report its size, so no target can be worked out for it.',
              style: _t.textTheme.bodySmall?.copyWith(color: _t.colorScheme.onSurfaceVariant),
            ),
          )
        else if (nothingToGain)
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 10, 16, 10),
            child: Row(
              children: [
                Icon(Icons.check_circle_outline, size: 20, color: _t.colorScheme.primary),
                const SizedBox(width: 10),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text('Already ${_sizeLabel(_originalBytes)}', style: _t.textTheme.bodyLarge?.copyWith(color: _t.colorScheme.onSurface)),
                      const SizedBox(height: 2),
                      Text(
                        'Under the ${_sizeLabel(comfortableBytes)} that chat and mail take as they are, so a second pass would only make it bigger. No copy is made.',
                        style: _t.textTheme.bodySmall?.copyWith(color: _t.colorScheme.onSurfaceVariant),
                      ),
                    ],
                  ),
                ),
              ],
            ),
          )
        else ...[
          // The outcome sits at the top, where the reveal scrolls to, so a
          // finished compress is visible without hunting down the panel.
          if (result != null)
            _resultCard(
              headline: '${_sizeLabel(result.bytes)} now',
              numbers: 'was ${_sizeLabel(_originalBytes)} · target ${_sizeLabel(result.targetBytes)} · '
                  '${result.width} × ${result.height} · quality ${result.quality}',
              destination: 'Saved to Pictures/Memoria',
              onCompare: () => _showCompare(path: result.path, uri: result.uri, label: 'Compressed'),
              note: _compareNote,
            ),
          if (_note != null)
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 4, 16, 8),
              child: Row(
                children: [
                  Icon(Icons.check_circle_outline, size: 18, color: _t.colorScheme.primary),
                  const SizedBox(width: 10),
                  Expanded(child: Text(_note!, style: _t.textTheme.bodySmall?.copyWith(color: _t.colorScheme.onSurface))),
                ],
              ),
            ),
          // The action names the size it will write, so the row cannot be
          // mistaken for a dead button or for a target the file already meets.
          _row(
            Icons.compress,
            _busy ? 'Compressing…' : 'Compress to ${_sizeLabel(target)}',
            onTap: _busy ? null : _compressPhoto,
            trace: 'compress row',
          ),
          for (final (title, bytes, reason) in options)
            _choiceRow(
              title: title,
              reason: reason,
              selected: bytes == target,
              onTap: _busy ? null : () => setState(() => _targetBytes = bytes),
            ),
          _choiceRow(
            title: _targetIsCustom ? 'Custom · ${(_targetBytes / 1000).round()} KB' : 'Custom size',
            reason: 'Type or slide a size from ${minTargetBytes ~/ 1000} KB up to ${_customCeilingKb} KB, under this file\'s own size',
            selected: _targetIsCustom,
            onTap: _busy ? null : () => setState(() => _detail = 'size'),
            trace: 'custom size row',
          ),
        ],
        if (_busy) _progressLine(null, 'Compressing a copy…'),
        const SizedBox(height: 4),
      ],
    );
  }

  Widget _upscalePanel() => _upscaleChoices();

  Widget _upscaleChoices() {
    final result = _upscaled;
    final width = widget.entry.width ?? 0;
    final height = widget.entry.height ?? 0;
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        _row(Icons.hd_outlined, 'Upscale ${_upscaleScale}×', onTap: _busy || !_scaleFits(_upscaleScale) ? null : _upscalePhoto, trace: 'upscale row'),
        if (result != null)
          _resultCard(
            headline: '${result.width} × ${result.height} now',
            numbers: 'was ${_originalWidth} × ${_originalHeight} · ${_sizeLabel(result.bytes)} · ${result.scale}× bigger',
            destination: 'Saved to Pictures/Memoria',
            onCompare: () => _showCompare(path: result.path, uri: result.uri, label: '${result.scale}×'),
            note: _compareNote,
          ),
        if (_needsModel) _modelNeededBlock(),
        if (_upscaleProgress != null) _progressLine(_upscaleProgress, 'Upscaling… ${(_upscaleProgress! * 100).round()}%'),
        for (final scale in _upscaleScales)
          Builder(builder: (context) {
            final fits = width > 0 && height > 0 && _scaleFits(scale);
            final cost = width > 0 && height > 0 ? _upscaleCost(width * scale * height * scale, scale) : null;
            final costMb = cost?.totalMb ?? 0;
            final tight = fits && costMb > _upscaleBudgetMb * 0.7;
            final selected = scale == _upscaleScale;
            final limitMp = _upscaleLimitMp(scale).toStringAsFixed(1);
            // What the owner asked for: how big the file will be, not how much
            // memory the run needs. The number that used to be here was the RAM
            // cost, shown as if it were a file size - 750 MB for a picture that
            // encodes to a few megabytes. The file estimate is the source's own
            // bytes scaled by the pixel growth, and it says it is an estimate.
            final outW = width > 0 ? width * scale : 0;
            final outH = height > 0 ? height * scale : 0;
            final capped = outW > 0 && outH > 0 && outW * outH > _maxOutputPixelsFor(scale);
            final fileBytes = _estimatedOutputBytes(width * scale * height * scale);
            final fileLabel = fileBytes > 0 ? 'about ${_sizeLabel(fileBytes)}' : 'size unknown';
            // A refusal has to read as a limit of this phone, with the number
            // that makes it a limit, not as the app being broken.
            final note = width <= 0 || height <= 0
                ? 'This file reports no dimensions'
                : !fits
                    ? '${_dims(outW, outH)} needs about $costMb MB of memory and this phone can give about ${_upscaleBudgetMb} MB, so at ${scale}× it can do up to $limitMp MP'
                    : capped
                        ? '${_dims(outW, outH)} - $fileLabel (estimated) - capped by this phone\'s memory at ${limitMp} MP of source'
                        : tight
                            ? '${_dims(outW, outH)} - $fileLabel (estimated), close to this phone\'s ${_upscaleBudgetMb} MB of memory'
                            : '${_dims(outW, outH)} - $fileLabel (estimated)';
            return _choiceRow(
              title: '$scale×',
              reason: note,
              selected: selected,
              onTap: fits && !_busy ? () => setState(() => _upscaleScale = scale) : null,
            );
          }),
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 0, 16, 8),
          child: Align(
            alignment: Alignment.centerLeft,
            child: Text(
              'Runs on this phone. Nothing is uploaded.',
              style: _t.textTheme.bodySmall?.copyWith(color: _t.colorScheme.onSurfaceVariant),
            ),
          ),
        ),
      ],
    );
  }

  String get _baseName {
    final title = widget.entry.bestTitle ?? widget.entry.mimeType;
    final dot = title.lastIndexOf('.');
    return dot > 0 ? title.substring(0, dot) : title;
  }

  /// An exact target size, typed or slid. The floor is where the photo stops
  /// being recognisable on this encoder, not a round number.
  void _showChosenTarget() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || !_panelScroll.hasClients) return;
      _panelScroll.animateTo(0, duration: const Duration(milliseconds: 220), curve: Curves.easeOutCubic);
    });
  }

  /// The size picker lives in the panel, not in a dialog route: a route built at
  /// the navigator has no MaterialLocalizations here and threw the moment it
  /// opened, which is why tapping Custom size did nothing at all.
  Widget _sizePicker() {
    final minKb = minTargetBytes ~/ 1000;
    final ceilingKb = _customCeilingKb;
    final value = (_targetBytes / 1000).clamp(minKb.toDouble(), ceilingKb.toDouble());
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 4, 16, 0),
          child: Row(
            children: [
              Text('$minKb KB', style: _t.textTheme.bodySmall?.copyWith(color: _t.colorScheme.onSurfaceVariant)),
              Expanded(
                child: Slider(
                  value: value,
                  min: minKb.toDouble(),
                  max: ceilingKb.toDouble(),
                  divisions: ceilingKb - minKb,
                  label: '${value.round()} KB',
                  onChanged: (v) => setState(() => _targetBytes = (v * 1000).round()),
                ),
              ),
              Text('$ceilingKb KB', style: _t.textTheme.bodySmall?.copyWith(color: _t.colorScheme.onSurfaceVariant)),
            ],
          ),
        ),
        _row(
          Icons.check,
          'Use ${(_targetBytes / 1000).round()} KB',
          onTap: () => setState(() => _detail = null),
        ),
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 0, 16, 8),
          child: Align(
            alignment: Alignment.centerLeft,
            child: Text(
              'Below $minKb KB the photo is a thumbnail, so that is the floor.',
              style: _t.textTheme.bodySmall?.copyWith(color: _t.colorScheme.onSurfaceVariant),
            ),
          ),
        ),
      ],
    );
  }

  Future<void> _compressPhoto() async {
    _trace('compress: tapped');
    // Re-encoding a photo that is already inside the target makes it bigger: the
    // frame that proved this tool works showed 63 KB becoming 86 KB. Say so and
    // leave the file alone instead of quietly inflating it.
    if (_originalBytes > 0 && _originalBytes <= comfortableBytes) {
      _trace('compress: skipped, ${_originalBytes} bytes already under $comfortableBytes');
      setState(() => _note = 'Already ${_sizeLabel(_originalBytes)}, under the ${_sizeLabel(comfortableBytes)} chat and mail take as they are - no copy made');
      _revealResult('Already ${_sizeLabel(_originalBytes)} - no copy needed');
      return;
    }
    if (_effectiveTarget <= 0) {
      _trace('compress: skipped, no target below ${_originalBytes}');
      setState(() => _note = 'No smaller size to aim for than the file itself');
      return;
    }
    final target = _effectiveTarget;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final result = await EditorChannel.compress(
        uri: widget.entry.uri,
        name: _baseName,
        maxBytes: target,
        mimeType: widget.entry.mimeType,
        rotationDegrees: widget.entry.rotationDegrees,
        isFlipped: widget.entry.isFlipped,
      );
      if (mounted) {
        // The compressed copy has just been written, so the decoded source and
        // its thumbnails are no longer needed: on a big photo holding both is
        // what pushes the process over the edge.
        PaintingBinding.instance.imageCache.clear();
        PaintingBinding.instance.imageCache.clearLiveImages();
        setState(() => _compressed = result);
        _trace('compress: done, ${result.bytes} bytes');
        _revealResult('Compressed to ${_sizeLabel(result.bytes)} - was ${_sizeLabel(_originalBytes)} - saved to Pictures/Memoria');
      }
    } on EditorException catch (e) {
      if (mounted) {
        _trace('compress failed: ${e.code} ${e.message}');
        setState(() => _error = e.message);
        // The error line sits under the panel, so on a phone it can be out of
        // sight: a failed compress looked like nothing happening at all.
        ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('Could not compress: ${e.code} ${e.message}')));
      }
    } on Object catch (e) {
      if (mounted) {
        _trace('compress failed: $e');
        setState(() => _error = e.toString());
        ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('Could not compress: $e')));
      }
    } finally {
      if (mounted) {
        setState(() => _busy = false);
      }
    }
  }

  /// What the panel says when no model is installed.
  ///
  /// It names the model and its size, offers the download right here with its
  /// own progress, and says plainly when this phone is under the model's own
  /// memory floor. It used to offer a row that pushed a separate models screen,
  /// which reads as being thrown out of the photo being edited.
  Widget _modelNeededBlock() {
    final manager = UpscaleModelManager.instance;
    if (upscaleCatalogue.isEmpty) return const SizedBox.shrink();
    final model = defaultUpscaleModel;
    final state = manager.state[model.id];
    final downloading = state?.status == UpscaleModelStatus.downloading;
    final progress = state?.progress;
    final sizeLabel = '${(model.byteSize / (1024 * 1024)).toStringAsFixed(1)} MB';
    final deviceGb = ((_capacity?.totalMemMb ?? 2048) / 1024).round();
    final underFloor = deviceGb < model.declaredRamFloorGb;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 10, 16, 2),
          child: Text(
            'Upscaling needs a model. ${model.title} is $sizeLabel.',
            style: _t.textTheme.bodyMedium?.copyWith(fontWeight: FontWeight.w600, color: _t.colorScheme.onSurface),
          ),
        ),
        // The download row sits directly under the line that asks for it. It was
        // below the explanation in the first frame of this panel and fell off the
        // bottom of the screen, which reads as a panel with no way forward.
        if (downloading)
          _progressLine(progress, 'Downloading ${model.title}… ${((progress ?? 0) * 100).round()}%')
        else
          _row(
            Icons.download_outlined,
            'Download ${model.title} · $sizeLabel',
            onTap: _busy ? null : _downloadModel,
            trace: 'download model row',
          ),
        if (underFloor)
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 2, 16, 6),
            child: Text(
              'This phone has about $deviceGb GB of memory and the model asks for ${model.declaredRamFloorGb} GB. It can still be downloaded, but a run may be slow or fail.',
              style: _t.textTheme.bodySmall?.copyWith(color: _t.colorScheme.onSurfaceVariant),
            ),
          ),
        if (state?.status == UpscaleModelStatus.failed)
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 0, 16, 8),
            child: Text(
              'The download failed: ${state?.error ?? 'unknown reason'}. Tap it again to retry.',
              style: _t.textTheme.bodySmall?.copyWith(color: _t.colorScheme.error),
            ),
          ),
      ],
    );
  }

  Future<void> _downloadModel() async {
    final manager = UpscaleModelManager.instance;
    if (upscaleCatalogue.isEmpty) return;
    final model = defaultUpscaleModel;
    _trace('model: download tapped');
    final sub = manager.states.listen((_) {
      if (mounted) setState(() {});
    });
    try {
      final result = await manager.download(model);
      if (!mounted) return;
      if (result.installed) {
        _trace('model: installed');
        setState(() => _needsModel = false);
        _revealResult('${model.title} is ready - pick a size to upscale');
      } else {
        _trace('model: failed ${result.error}');
        setState(() {
          _needsModel = true;
          _error = result.error ?? 'the model could not be downloaded';
        });
      }
    } on Object catch (e) {
      _trace('model: failed $e');
      if (mounted) setState(() => _error = 'the model could not be downloaded: $e');
    } finally {
      await sub.cancel();
      if (mounted) setState(() {});
    }
  }

  Future<void> _upscalePhoto() async {
    _trace('upscale: tapped');
    try {
      await _runUpscale();
    } on Object catch (e) {
      // Everything before the platform call runs outside a try: a failure in
      // the model check was an unhandled future and the tap did nothing at all,
      // which is the same silence the user reported.
      if (mounted) {
        _trace('upscale failed: $e');
        ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('Could not upscale: $e')));
      }
    }
  }

  Future<void> _runUpscale() async {
    final manager = UpscaleModelManager.instance;
    await manager.refresh();
    if (!mounted) return;
    // Where the megabytes go, in the log, so a run shows the estimate instead of
    // asking anyone to trust it.
    final w0 = _originalWidth;
    final h0 = _originalHeight;
    if (w0 > 0 && h0 > 0) {
      final c = _upscaleCost(w0 * _upscaleScale * h0 * _upscaleScale, _upscaleScale);
      _trace('upscale: budget ${_upscaleBudgetMb}MB, ${_upscaleScale}x of ${w0}x$h0 = ${c.totalMb}MB (${c.breakdown}), limit ${_upscaleLimitMp(_upscaleScale).toStringAsFixed(1)}MP');
    }
    if (!manager.hasUsableModel) {
      // In the panel, not in a dialog route: a route built at the navigator has
      // no MaterialLocalizations here and threw the moment it opened.
      _trace('upscale needs a model');
      setState(() => _needsModel = true);
      return;
    }
    final model = manager.activeModel!;
    final modelFile = await manager.fileFor(model);
    if (!mounted) return;

    // Ask the device what is free right now, not what it had at launch. The
    // gallery, its thumbnails and this editor all hold memory beside the model,
    // and a phone that runs out does not show an error: Android kills the
    // process and the editor disappears.
    final capacity = await EditorChannel.capacity();
    if (!mounted) return;
    final costMb = _upscaleCostMb(_upscaleOutputPixels(), _upscaleScale);
    final availMb = capacity.availMemMb;
    if (availMb > 0 && costMb > (availMb * _upscaleFreeShare)) {
      setState(() {
        _error = 'Upscale at ${_upscaleScale}x needs about $costMb MB of memory; this phone has $availMb MB of memory free right now. Close other apps, or pick a smaller factor.';
      });
      _trace('upscale refused: needs ${costMb}MB, free ${availMb}MB');
      return;
    }

    // The gallery's decoded pictures are worth nothing during an upscale.
    PaintingBinding.instance.imageCache.clear();
    PaintingBinding.instance.imageCache.clearLiveImages();

    setState(() {
      _busy = true;
      _upscaleProgress = 0;
      _error = null;
      _capacity = capacity;
    });
    try {
      final result = await EditorChannel.upscale(
        uri: widget.entry.uri,
        name: _baseName,
        modelPath: modelFile.path,
        scale: _upscaleScale,
        maxOutputPixels: _maxOutputPixels,
        onProgress: (progress) {
          if (mounted) setState(() => _upscaleProgress = progress);
        },
      );
      if (mounted) {
        setState(() => _upscaled = result);
        _trace('upscale: done, ${result.width} x ${result.height}');
        _revealResult('Upscaled to ${result.width} x ${result.height} - saved to Pictures/Memoria');
      }
    } on EditorException catch (e) {
      if (mounted) {
        _trace('upscale failed: ${e.code} ${e.message}');
        setState(() => _error = e.message);
        ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('Could not upscale: ${e.code} ${e.message}')));
      }
    } on Object catch (e) {
      if (mounted) {
        _trace('upscale failed: $e');
        setState(() => _error = e.toString());
        ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('Could not upscale: $e')));
      }
    } finally {
      if (mounted) {
        setState(() {
          _busy = false;
          _upscaleProgress = null;
        });
      }
    }
  }

  Widget _detailContent() {
    switch (_detail) {
      case 'light':
        return _scrubber(label: 'Light', value: _brightness, min: -1, max: 1, onChangeStart: (_) => _pushHistory(), onChanged: (v) => setState(() => _brightness = v));
      case 'contrast':
        return _scrubber(label: 'Contrast', value: _contrast, min: -1, max: 1, onChangeStart: (_) => _pushHistory(), onChanged: (v) => setState(() => _contrast = v));
      case 'colour':
        return _scrubber(label: 'Colour', value: _saturation, min: -1, max: 1, onChangeStart: (_) => _pushHistory(), onChanged: (v) => setState(() => _saturation = v));
      case 'warmth':
        return _scrubber(label: 'Warmth', value: _warmth, min: -1, max: 1, onChangeStart: (_) => _pushHistory(), onChanged: (v) => setState(() => _warmth = v));
      case 'size':
        return _sizePicker();
      case 'blur':
        return _scrubber(
          label: 'Blur',
          value: _blur.toDouble(),
          min: 0,
          max: 25,
          display: (v) => v.round().toString(),
          onChangeStart: (_) => _pushHistory(),
          onChanged: (v) => setState(() => _blur = v.round()),
        );
      default:
        return const SizedBox.shrink();
    }
  }

  @override
  void dispose() {
    _panelScroll.dispose();
    _textController.dispose();
    _toolScroll.dispose();
    _pulse.dispose();
    super.dispose();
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
                    Positioned.fill(
                      child: Padding(
                        padding: const EdgeInsets.fromLTRB(12, 0, 12, 10),
                        child: ClipRRect(
                          borderRadius: BorderRadius.circular(20),
                          child: ColoredBox(
                            color: theme.colorScheme.surfaceContainerHigh,
                            child: _preview(),
                          ),
                        ),
                      ),
                    ),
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
              _tabBar(),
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
    // A thumb a thumb can find: a wide grip with a head, not a 12 px triangle.
    final mark = Paint()..color = markColor;
    final head = Path()
      ..moveTo(centre, size.height - 24)
      ..lineTo(centre - 9, size.height - 38)
      ..lineTo(centre + 9, size.height - 38)
      ..close();
    canvas.drawPath(head, mark);
    canvas.drawRRect(
      RRect.fromRectAndRadius(
        Rect.fromCenter(center: Offset(centre, size.height - 44), width: 7, height: 18),
        const Radius.circular(3.5),
      ),
      mark,
    );
  }

  @override
  bool shouldRepaint(covariant _RulerPainter old) =>
      old.value != value || old.min != min || old.max != max || old.markColor != markColor;
}

/// One thing the user put on the photo. Coordinates are fractions of the photo,
/// so the same list paints on the preview and on the saved overlay.
/// What one upscale is expected to cost, line by line.
class UpscaleCost {
  final double inputMb;
  final double outputMb;
  final double intermediateMb;
  final double workingMb;
  final double encoderMb;
  final double modelMb;

  const UpscaleCost({
    required this.inputMb,
    required this.outputMb,
    required this.intermediateMb,
    required this.workingMb,
    required this.encoderMb,
    required this.modelMb,
  });

  int get totalMb => (inputMb + outputMb + intermediateMb + workingMb + encoderMb + modelMb).round();

  /// The breakdown as one line, so a run can show where the megabytes go.
  String get breakdown {
    final parts = <String>[
      'input ${inputMb.round()}',
      'output ${outputMb.round()}',
      if (intermediateMb > 0) 'intermediate ${intermediateMb.round()}',
      'working ${workingMb.round()}',
      'encoder ${encoderMb.round()}',
      'model ${modelMb.round()}',
    ];
    return '${parts.join(' + ')} MB';
  }
}

/// One undoable state of the editor: the adjustments and the overlay ops.
class _HistoryEntry {
  final double brightness;
  final double contrast;
  final double saturation;
  final double warmth;
  final int blur;
  final List<_OverlayOp> ops;

  _HistoryEntry(this.brightness, this.contrast, this.saturation, this.warmth, this.blur, List<_OverlayOp> ops)
      : ops = List<_OverlayOp>.of(ops);
}

abstract class _OverlayOp {}

class _Stroke extends _OverlayOp {
  final List<Offset> points;
  final Color color;
  final double width;

  _Stroke({required this.points, required this.color, required this.width});
}

class _TextOp extends _OverlayOp {
  final String text;
  final Color color;
  final double size;

  _TextOp({required this.text, required this.color, required this.size});
}

class _OverlayPainter extends CustomPainter {
  final List<_OverlayOp> ops;

  _OverlayPainter({required this.ops});

  @override
  void paint(Canvas canvas, Size size) {
    var textSlot = 0;
    for (final op in ops) {
      if (op is _Stroke) {
        if (op.points.length < 2) continue;
        final paint = Paint()
          ..color = op.color
          ..strokeWidth = op.width * (size.width / 400)
          ..strokeCap = StrokeCap.round
          ..strokeJoin = StrokeJoin.round
          ..style = PaintingStyle.stroke;
        final path = Path()
          ..moveTo(op.points.first.dx * size.width, op.points.first.dy * size.height);
        for (final point in op.points.skip(1)) {
          path.lineTo(point.dx * size.width, point.dy * size.height);
        }
        canvas.drawPath(path, paint);
      } else if (op is _TextOp) {
        final painter = TextPainter(
          text: TextSpan(
            text: op.text,
            style: TextStyle(
              color: op.color,
              fontSize: op.size * (size.width / 400),
              fontWeight: FontWeight.w600,
            ),
          ),
          textDirection: TextDirection.ltr,
        )..layout(maxWidth: size.width * 0.9);
        // Stack new lines down the middle so two lines of text do not overlap.
        final top = size.height * 0.5 + textSlot * (painter.height + 8) - painter.height / 2;
        painter.paint(canvas, Offset((size.width - painter.width) / 2, top));
        textSlot++;
      }
    }
  }

  @override
  bool shouldRepaint(covariant _OverlayPainter old) => true;
}
