import 'package:aves/theme/durations.dart';
import 'package:aves/theme/themes.dart';
import 'package:aves/widgets/common/basic/divider.dart';
import 'package:aves/widgets/common/identity/highlight_title.dart';
import 'package:aves/widgets/settings/language/locales.dart';
import 'package:expansion_tile_card/expansion_tile_card.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

class const AvesExpansionTile({
  super.key,
  String? value,
  final Widget? leading,
  required final String title,
  final Widget? trailing,
  required final KnownLocale? locale,
  final Color? highlightColor,
  final ValueNotifier<String?>? expandedNotifier,
  final bool initiallyExpanded = false,
  final bool showHighlight = true,
  required final List<Widget> children,
}) extends StatelessWidget {
  final String value = value ?? title;

  @override
  Widget build(BuildContext context) {
    final enabled = children.isNotEmpty == true;
    Widget titleChild = HighlightTitle(
      title: title,
      locale: locale,
      color: highlightColor,
      enabled: enabled,
      showHighlight: showHighlight,
    );
    // Each section is a card with a title, a quiet line saying what it holds,
    // and its own saturated icon chip, so the whole Settings surface reads as
    // one thing instead of a plain list.
    final subtitle = _sectionBlurbs[value];
    final _leading = leading;
    final _trailing = trailing;
    if (_leading != null || _trailing != null) {
      titleChild = Row(
        children: [
          if (_leading != null) ...[
            _leading,
            const SizedBox(width: 14),
          ],
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              mainAxisSize: MainAxisSize.min,
              children: [
                titleChild,
                if (subtitle != null) ...[
                  const SizedBox(height: 2),
                  Text(
                    subtitle,
                    style: Theme.of(context).textTheme.bodySmall?.copyWith(
                          color: Theme.of(context).colorScheme.onSurfaceVariant,
                        ),
                  ),
                ],
              ],
            ),
          ),
          if (_trailing != null) ...[
            const SizedBox(width: 8),
            _trailing,
          ],
        ],
      );
    }

    final animationDuration = context.select<DurationsData, Duration>((v) => v.expansionTileAnimation);
    final theme = Theme.of(context);
    final colorScheme = theme.colorScheme;
    return Container(
      margin: const EdgeInsets.symmetric(horizontal: 12, vertical: 5),
      decoration: BoxDecoration(
        color: Themes.firstLayerColor(context),
        borderRadius: BorderRadius.circular(24),
        // A hairline keeps a collapsed card readable as a card on a surface
        // that is the same tone. It is neutral, never a status colour.
        border: Border.all(color: Theme.of(context).colorScheme.outlineVariant.withValues(alpha: 0.45)),
      ),
      clipBehavior: Clip.antiAlias,
      child: ExpansionTileCard(
      // key is expected by test driver
      key: Key('tilecard-$value'),
      value: value,
      expandedNotifier: expandedNotifier,
      title: titleChild,
      expandable: enabled,
      initiallyExpanded: initiallyExpanded,
      finalPadding: const EdgeInsets.symmetric(vertical: 6.0),
      baseColor: Themes.firstLayerColor(context),
      expandedTextColor: colorScheme.onSurface,
      duration: animationDuration,
      shadowColor: theme.shadowColor,
      child: Column(
        crossAxisAlignment: .start,
        children: [
          const ThinDivider(),
          const SizedBox(height: 4),
          if (enabled) ...children,
        ],
      ),
      ),
    );
  }
}

/// One quiet line per Settings section, keyed by the section's stable key.
const _sectionBlurbs = <String, String>{
  'navigation': 'Drawer, bottom bar and what each tab shows',
  'thumbnails': 'Grid size, spacing and how photos are sorted',
  'viewer': 'What opens when you tap a photo',
  'video': 'Playback and the video editor',
  'privacy': 'Hidden folders and what stays on the phone',
  'accessibility': 'Animation, text size and contrast',
  'display': 'Theme, colours and screen behaviour',
  'language': 'App language, dates and units',
  'memoria': 'Theme, AMOLED black, accent colour and performance',
  'backup': 'Where your photos are backed up to',
};
