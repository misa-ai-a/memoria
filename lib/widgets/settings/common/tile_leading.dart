import 'package:aves/theme/durations.dart';
import 'package:aves/theme/memoria_style.dart';
import 'package:aves/theme/styles.dart';
import 'package:aves/theme/themes.dart';
import 'package:aves/widgets/common/extensions/theme.dart';
import 'package:aves/widgets/common/identity/aves_filter_chip.dart';
import 'package:material_ui/material_ui.dart';

class const SettingsTileLeading({
  super.key,
  required final IconData icon,
  final Color? color,
}) extends StatelessWidget {
  @override
  Widget build(BuildContext context) {
    // A saturated chip, not an outline: the section's own colour fills the
    // circle and the icon sits on it in white, the way the rebuilt surfaces
    // mark a group.
    // One accent for every section chip. Ten sections in ten colours would be
    // decoration; a single accent means the chip marks "this is a section" and
    // nothing else, and it follows the user's accent choice.
    final spec = MStyleSpec.of(context);
    final tint = spec.tintFor(icon.codePoint.toString());
    if (!spec.bubbleLeading) {
      // Compact: a small monochrome icon, no bubble at all.
      return Icon(icon, size: 18, color: Theme.of(context).colorScheme.onSurfaceVariant);
    }
    final chipColor = spec.style == MStyle.editorial ? tint.withValues(alpha: 0.14) : tint.withValues(alpha: spec.glassy ? 0.22 : 1);
    return AnimatedContainer(
      padding: const EdgeInsets.all(9),
      decoration: BoxDecoration(
        color: chipColor,
        shape: BoxShape.circle,
      ),
      duration: ADurations.themeColorModeAnimation,
      child: Icon(
        icon,
        size: 19,
        color: spec.style == MStyle.editorial ? tint : Colors.white,
      ),
    );
  }
}
