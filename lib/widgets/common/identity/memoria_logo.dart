import 'package:aves/model/settings/settings.dart';
import 'package:aves/theme/memoria_appearance.dart';
import 'package:aves/widgets/common/extensions/build_context.dart';
import 'package:aves/widgets/common/fx/borders.dart';
import 'package:aves/widgets/common/fx/colors.dart';
import 'package:aves_model/aves_model.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

/// Memoria's own mark: two stacked photos on a dark disc.
///
/// It is the same artwork as the launcher icon, drawn from one asset, so the
/// app and the launcher never disagree about what this project looks like.
class const MemoriaLogo({
  super.key,
  required final double size,
}) extends StatelessWidget {
  /// The mark follows whichever launcher icon is chosen, so the app and the
  /// launcher never show two different identities.
  static String assetFor(String key) => 'assets/logo/memoria_mark_$key.png';
  static const markBackground = Color(0xFF17181C);

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);

    Widget child = Padding(
      // The mark is cropped to its own bounds inside the asset, so it only
      // needs enough inset to clear the disc's border ring.
      padding: EdgeInsets.all(size * 0.04),
      child: Image.asset(
        assetFor(MAppearanceSettings.instance.iconKey),
        width: size,
        height: size,
        filterQuality: FilterQuality.medium,
        // The mark carries its own shading; the disc behind it is the flat
        // colour the launcher uses, so both read as one identity.
        semanticLabel: 'Memoria',
      ),
    );
    if (context.select<Settings, bool>((v) => v.themeColorMode == AvesThemeColorMode.monochrome)) {
      final tint = Color.lerp(theme.colorScheme.primary, Colors.white, .5)!;
      child = ColorFiltered(
        colorFilter: ColorFilter.mode(tint, BlendMode.modulate),
        child: ColorFiltered(
          colorFilter: MatrixColorFilters.greyscale,
          child: child,
        ),
      );
    }

    return Transform.flip(
      flipX: context.isRtl,
      child: CircleAvatar(
        backgroundColor: theme.dividerColor,
        radius: size / 2,
        child: CircleAvatar(
          backgroundColor: markBackground,
          radius: size / 2 - AvesBorder.curvedBorderWidth(context),
          child: child,
        ),
      ),
    );
  }
}
