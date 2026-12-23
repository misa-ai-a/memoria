import 'package:material_ui/material_ui.dart';

/// A slim, always-visible scrollbar.
///
/// The user's complaint was that long rows scroll without any sign that they do:
/// a settings list and the displayed-buttons row both looked like they ended at
/// the screen edge. A thumb that is always on tells them there is more.
class const MScrollbar({
  super.key,
  required final ScrollController controller,
  required final Widget child,
  final Axis axis = Axis.vertical,
  final double thickness = 3,
}) extends StatelessWidget {
  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final horizontal = axis == Axis.horizontal;
    final thumb = theme.colorScheme.onSurfaceVariant.withValues(alpha: 0.42);
    return Theme(
      data: theme.copyWith(
        scrollbarTheme: ScrollbarThemeData(
          thumbVisibility: const WidgetStatePropertyAll(true),
          thickness: WidgetStatePropertyAll(thickness),
          radius: const Radius.circular(2),
          crossAxisMargin: 1,
          mainAxisMargin: 2,
          interactive: true,
          thumbColor: WidgetStatePropertyAll(thumb),
        ),
      ),
      child: Scrollbar(
        controller: controller,
        thumbVisibility: true,
        scrollbarOrientation: horizontal ? ScrollbarOrientation.bottom : ScrollbarOrientation.right,
        child: child,
      ),
    );
  }
}
