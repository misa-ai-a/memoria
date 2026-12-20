import 'package:aves/model/settings/settings.dart';
import 'package:aves/theme/themes.dart';
import 'package:aves/widgets/common/extensions/theme.dart';
import 'package:aves/widgets/common/fx/blurred.dart';
import 'package:aves/widgets/common/fx/borders.dart';
import 'package:material_ui/material_ui.dart';

class const OverlayButton({
  super.key,
  final Animation<double> scale = kAlwaysCompleteAnimation,
  final BorderRadius? borderRadius,
  final FocusNode? focusNode,

  /// Set when the button is one segment of a connected action group: it paints the
  /// group's shared surface with square corners and no outline, and the group's own
  /// rounded clip shapes the ends.
  final bool flush = false,
  required final Widget child,
}) extends StatefulWidget {
  @override
  State<OverlayButton> createState() => _OverlayButtonState();

  // icon (24) + icon padding (8) + button padding (16)
  static double getSize(BuildContext context) => 48;
}

class _OverlayButtonState extends State<OverlayButton> {
  final ValueNotifier<bool> _focusedNotifier = ValueNotifier(false);

  @override
  void initState() {
    super.initState();
    _registerWidget(widget);
  }

  @override
  void didUpdateWidget(covariant OverlayButton oldWidget) {
    super.didUpdateWidget(oldWidget);
    _unregisterWidget(oldWidget);
    _registerWidget(widget);
  }

  @override
  void dispose() {
    _unregisterWidget(widget);
    _focusedNotifier.dispose();
    super.dispose();
  }

  void _registerWidget(OverlayButton widget) {
    widget.focusNode?.addListener(_onFocusChanged);
  }

  void _unregisterWidget(OverlayButton widget) {
    widget.focusNode?.removeListener(_onFocusChanged);
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colorScheme = theme.colorScheme;
    final borderRadius = widget.borderRadius;

    final blurred = settings.enableBlurEffect;
    final overlayBackground = Themes.overlayBackgroundColor(
      brightness: colorScheme.brightness,
      blurred: blurred,
    );

    return Theme(
      data: theme.copyWith(
        colorScheme: colorScheme.copyWith(
          onSurfaceVariant: colorScheme.onSurface,
        ),
      ),
      child: ScaleTransition(
        scale: widget.scale,
        child: ValueListenableBuilder<bool>(
          valueListenable: _focusedNotifier,
          builder: (context, focused, child) {
            final border = AvesBorder.border(
              context,
              width: AvesBorder.curvedBorderWidth(context) * (focused ? 3 : 1),
            );
            if (widget.flush) {
              return Material(
                type: MaterialType.canvas,
                color: colorScheme.surfaceContainer,
                child: widget.child,
              );
            }
            return borderRadius != null
                ? BlurredRRect(
                    enabled: blurred,
                    borderRadius: borderRadius,
                    child: Material(
                      type: MaterialType.button,
                      borderRadius: borderRadius,
                      color: overlayBackground,
                      child: AnimatedContainer(
                        foregroundDecoration: BoxDecoration(
                          border: border,
                          borderRadius: borderRadius,
                        ),
                        duration: const Duration(milliseconds: 200),
                        child: widget.child,
                      ),
                    ),
                  )
                // ReFra's viewer actions are one group on a single surface, not
                // separate translucent circles that pick up the photo's colours.
                : BlurredRRect(
                    enabled: blurred,
                    borderRadius: const BorderRadius.all(Radius.circular(12)),
                    child: Material(
                      type: MaterialType.canvas,
                      color: colorScheme.surfaceContainer,
                      child: AnimatedContainer(
                        foregroundDecoration: BoxDecoration(
                          border: border,
                          borderRadius: const BorderRadius.all(Radius.circular(12)),
                        ),
                        duration: const Duration(milliseconds: 200),
                        child: widget.child,
                      ),
                    ),
                  );
          },
        ),
      ),
    );
  }

  void _onFocusChanged() => _focusedNotifier.value = widget.focusNode?.hasFocus ?? false;
}

class const ScalingOverlayTextButton({
  super.key,
  required final Animation<double> scale,
  final VoidCallback? onPressed,
  required final Widget child,
}) extends StatelessWidget {
  @override
  Widget build(BuildContext context) {
    return SizeTransition(
      sizeFactor: scale,
      child: OverlayTextButton(
        onPressed: onPressed,
        child: child,
      ),
    );
  }
}

class const OverlayTextButton({
  super.key,
  final VoidCallback? onPressed,
  required final Widget child,
}) extends StatelessWidget {
  static const _borderRadius = 123.0;
  static final _minSize = WidgetStateProperty.all<Size>(const Size(kMinInteractiveDimension, kMinInteractiveDimension));

  @override
  Widget build(BuildContext context) {
    final blurred = settings.enableBlurEffect;
    final theme = Theme.of(context);
    final foreground = theme.colorScheme.onSurface;
    return BlurredRRect.all(
      enabled: blurred,
      borderRadius: _borderRadius,
      child: OutlinedButton(
        onPressed: onPressed,
        style: ButtonStyle(
          backgroundColor: WidgetStateProperty.all<Color>(Themes.overlayBackgroundColor(brightness: theme.brightness, blurred: blurred)),
          foregroundColor: WidgetStateProperty.all<Color>(foreground),
          overlayColor: theme.isDark ? WidgetStateProperty.all<Color>(Colors.white.withValues(alpha: .12)) : null,
          minimumSize: _minSize,
          iconColor: WidgetStateProperty.all<Color>(foreground),
          side: WidgetStateProperty.all<BorderSide>(AvesBorder.curvedSide(context)),
          shape: WidgetStateProperty.all<OutlinedBorder>(
            const RoundedRectangleBorder(
              borderRadius: BorderRadius.all(Radius.circular(_borderRadius)),
            ),
          ),
        ),
        child: child,
      ),
    );
  }
}
