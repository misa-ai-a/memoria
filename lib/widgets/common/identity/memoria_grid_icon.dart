import 'package:material_ui/material_ui.dart';

/// Memoria's own collection mark: four rounded tiles, the first one carrying the
/// accent. It replaces the stock Material grid glyph, which every gallery app
/// uses and which made our grid control look like someone else's.
///
/// Drawn from one asset and tinted here, so it follows the theme and the accent
/// in every style, and stays legible down to 24 px.
class const MemoriaGridIcon({
  super.key,
  final double size = 22,
  final Color? color,
}) extends StatelessWidget {
  static const asset = 'assets/icons/grid_glyph.png';

  @override
  Widget build(BuildContext context) {
    final tint = color ?? IconTheme.of(context).color ?? Theme.of(context).colorScheme.onSurfaceVariant;
    return Image.asset(
      asset,
      width: size,
      height: size,
      filterQuality: FilterQuality.medium,
      color: tint,
      colorBlendMode: BlendMode.srcIn,
      semanticLabel: 'Layout',
    );
  }
}
