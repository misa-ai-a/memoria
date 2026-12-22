import 'package:aves/theme/durations.dart';
import 'package:aves/theme/styles.dart';
import 'package:aves/theme/themes.dart';
import 'package:aves/widgets/common/extensions/theme.dart';
import 'package:aves/widgets/common/identity/aves_filter_chip.dart';
import 'package:material_ui/material_ui.dart';

class const SettingsTileLeading({
  super.key,
  required final IconData icon,
  required final Color color,
}) extends StatelessWidget {
  @override
  Widget build(BuildContext context) {
    // A saturated chip, not an outline: the section's own colour fills the
    // circle and the icon sits on it in white, the way the rebuilt surfaces
    // mark a group.
    return AnimatedContainer(
      padding: const EdgeInsets.all(9),
      decoration: BoxDecoration(
        color: color,
        shape: BoxShape.circle,
      ),
      duration: ADurations.themeColorModeAnimation,
      child: Icon(
        icon,
        size: 19,
        color: Colors.white,
      ),
    );
  }
}
