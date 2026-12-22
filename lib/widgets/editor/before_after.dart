// Part of the Aves-based gallery fork.
//
// The before/after divider. One picture on each side of a handle the user drags,
// both drawn into the same box with the same fit, so the two sides line up pixel
// for pixel and the divider tells the truth about what the operation changed.

import 'package:flutter/material.dart';

import 'package:aves/view/refra/refra_theme.dart';

class BeforeAfterCompare extends StatefulWidget {
  final ImageProvider before;
  final ImageProvider after;
  final double aspectRatio;
  final String beforeLabel;
  final String afterLabel;
  final String? caption;

  const BeforeAfterCompare({
    super.key,
    required this.before,
    required this.after,
    required this.aspectRatio,
    this.beforeLabel = 'Original',
    this.afterLabel = 'Result',
    this.caption,
  });

  @override
  State<BeforeAfterCompare> createState() => _BeforeAfterCompareState();
}

class _BeforeAfterCompareState extends State<BeforeAfterCompare> {
  /// Where the divider sits, 0 at the left edge and 1 at the right.
  double _fraction = 0.5;

  void _moveTo(double dx, double width) {
    if (width <= 0) return;
    setState(() => _fraction = (dx / width).clamp(0.0, 1.0));
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: RefraSpacing.screenHorizontal),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          ClipRRect(
            borderRadius: BorderRadius.circular(RefraRadii.extraLarge),
            child: AspectRatio(
              aspectRatio: widget.aspectRatio <= 0 ? 1 : widget.aspectRatio,
              child: LayoutBuilder(
                builder: (context, constraints) {
                  final width = constraints.maxWidth;
                  return GestureDetector(
                    behavior: HitTestBehavior.opaque,
                    // The whole picture is the drag surface, so the divider can be
                    // grabbed anywhere instead of only on its handle.
                    onHorizontalDragStart: (details) => _moveTo(details.localPosition.dx, width),
                    onHorizontalDragUpdate: (details) => _moveTo(details.localPosition.dx, width),
                    onTapDown: (details) => _moveTo(details.localPosition.dx, width),
                    child: Stack(
                      fit: StackFit.expand,
                      children: [
                        Image(image: widget.after, fit: BoxFit.cover, gaplessPlayback: true),
                        ClipRect(
                          child: Align(
                            alignment: Alignment.centerLeft,
                            widthFactor: _fraction,
                            child: SizedBox(
                              width: width,
                              height: constraints.maxHeight,
                              child: Image(image: widget.before, fit: BoxFit.cover, gaplessPlayback: true),
                            ),
                          ),
                        ),
                        Positioned(
                          left: width * _fraction - 1,
                          top: 0,
                          bottom: 0,
                          child: Container(width: 2, color: Colors.white),
                        ),
                        Positioned(
                          left: width * _fraction - 18,
                          top: constraints.maxHeight / 2 - 18,
                          child: Container(
                            width: 36,
                            height: 36,
                            decoration: BoxDecoration(
                              color: Colors.white,
                              shape: BoxShape.circle,
                              boxShadow: [BoxShadow(color: Colors.black.withValues(alpha: .35), blurRadius: 6)],
                            ),
                            child: const Icon(Icons.drag_indicator, size: 20, color: Colors.black87),
                          ),
                        ),
                        Positioned(
                          left: 8,
                          top: 8,
                          child: _label(theme, widget.beforeLabel),
                        ),
                        Positioned(
                          right: 8,
                          top: 8,
                          child: _label(theme, widget.afterLabel),
                        ),
                      ],
                    ),
                  );
                },
              ),
            ),
          ),
          if (widget.caption != null) ...[
            const SizedBox(height: RefraSpacing.small),
            Text(
              widget.caption!,
              style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant),
            ),
          ],
        ],
      ),
    );
  }

  Widget _label(ThemeData theme, String text) => Container(
        padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
        decoration: BoxDecoration(
          color: Colors.black.withValues(alpha: .55),
          borderRadius: BorderRadius.circular(RefraRadii.small),
        ),
        child: Text(
          text,
          style: theme.textTheme.labelSmall?.copyWith(color: Colors.white, fontWeight: FontWeight.w600),
        ),
      );
}
