import 'dart:ui' as ui;

import 'package:aves/model/entry/entry.dart';
import 'package:aves/model/entry/extensions/props.dart';
import 'package:aves/model/settings/settings.dart';
import 'package:aves/theme/format.dart';
import 'package:aves/theme/icons.dart';
import 'package:aves/theme/text.dart';
import 'package:aves/utils/file_utils.dart';
import 'package:aves/widgets/viewer/multipage/controller.dart';
import 'package:aves/widgets/viewer/overlay/top/details/details.dart';
import 'package:material_ui/material_ui.dart';

/// The date, the file size and the pixel size of the photo on screen.
///
/// These used to be a date on the left and the resolution pushed to the far
/// right of the same row, which read as scraped debug data, and the resolution
/// was whatever the catalog held: 1 x 1 for an entry whose metadata had not been
/// read, which is not a size any photo can have. They are one left-aligned line
/// now, each part dropped when it is not known, and the pixel size is read from
/// the image's own header when the catalog does not have it.
class const OverlayDateRow({
  super.key,
  required final AvesEntry entry,
  required final MultiPageController? multiPageController,
}) extends StatefulWidget {
  @override
  State<OverlayDateRow> createState() => _OverlayDateRowState();
}

class _OverlayDateRowState extends State<OverlayDateRow> {
  int? _headerWidth;
  int? _headerHeight;
  bool _reading = false;

  AvesEntry get _entry => widget.entry;

  @override
  void initState() {
    super.initState();
    _readHeaderSize();
  }

  @override
  void didUpdateWidget(covariant OverlayDateRow oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.entry != widget.entry) {
      _headerWidth = null;
      _headerHeight = null;
      _reading = false;
      _readHeaderSize();
    }
  }

  /// The catalog size is only trusted when it is a real one: an entry that has
  /// not been catalogued yet reports 1 x 1, which is what the owner saw.
  bool get _catalogSizeIsReal => _entry.width > 1 && _entry.height > 1;

  void _readHeaderSize() {
    if (_catalogSizeIsReal || _reading) return;
    final path = _entry.path;
    if (path == null) return;
    _reading = true;
    // Reading the encoded header gives the pixel size without decoding the
    // pixels, so this is cheap enough to do while the viewer is opening.
    Future(() async {
      int? width, height;
      try {
        final buffer = await ui.ImmutableBuffer.fromFilePath(path);
        final descriptor = await ui.ImageDescriptor.encoded(buffer);
        width = descriptor.width;
        height = descriptor.height;
        descriptor.dispose();
        buffer.dispose();
      } catch (_) {
        width = null;
        height = null;
      }
      if (!mounted) return;
      setState(() {
        _reading = false;
        _headerWidth = width;
        _headerHeight = height;
      });
    });
  }

  String? _resolutionText() {
    final w = _catalogSizeIsReal ? _entry.width : _headerWidth;
    final h = _catalogSizeIsReal ? _entry.height : _headerHeight;
    if (w == null || h == null || w <= 1 || h <= 1) return null;
    if (_entry.isSvg) return _entry.aspectRatioText;
    final format = settings.avesLocale.numberFormat('0');
    final ws = format.format(w);
    final hs = format.format(h);
    return _entry.isRotated ? '$hs${AText.resolutionSeparator}$ws' : '$ws${AText.resolutionSeparator}$hs';
  }

  @override
  Widget build(BuildContext context) {
    final locale = settings.avesLocale;
    final use24hour = MediaQuery.alwaysUse24HourFormatOf(context);

    final date = _entry.bestDate;
    final dateText = date != null ? formatDateTime(date, locale, use24hour) : null;
    final sizeBytes = _entry.sizeBytes;
    final sizeText = sizeBytes != null && sizeBytes > 0 ? formatFileSize(locale, sizeBytes, round: 0) : null;
    final resolutionText = _resolutionText();

    // A part that is still being read is shown as a neutral ellipsis; a part
    // that is genuinely unknown is left out rather than guessed.
    final parts = <String>[
      if (dateText != null) dateText else if (!_entry.isCatalogued) '…',
      if (sizeText != null) sizeText else if (!_entry.isCatalogued) '…',
      if (resolutionText != null) resolutionText else if (_reading) '…',
    ];
    if (parts.isEmpty) return const SizedBox.shrink();

    return Row(
      children: [
        Icon(
          AIcons.date,
          size: ViewerDetailOverlayContent.iconSize,
          shadows: ViewerDetailOverlayContent.shadows(context),
        ),
        const SizedBox(width: ViewerDetailOverlayContent.iconPadding),
        Expanded(
          child: Text(parts.join(AText.separator)),
        ),
      ],
    );
  }
}
