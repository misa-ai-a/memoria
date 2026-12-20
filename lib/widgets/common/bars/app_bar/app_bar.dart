import 'dart:math';

import 'package:aves/model/settings/settings.dart';
import 'package:aves/theme/durations.dart';
import 'package:aves/widgets/aves_app.dart';
import 'package:aves/widgets/common/basic/font_size_icon_theme.dart';
import 'package:aves/widgets/common/basic/gestures/ink_well.dart';
import 'package:aves/widgets/common/basic/insets.dart';
import 'package:aves/view/refra/refra_theme.dart';
import 'package:aves/widgets/common/identity/aves_page_bar.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

class const AvesAppBar({
  super.key,
  required final double contentHeight,
  required final bool pinned,
  required final Widget? leading,
  required final Widget title,
  required final List<Widget> Function(BuildContext context, double maxWidth) actions,
  final Widget? bottom,
  final Object? transitionKey,
}) extends StatelessWidget {
  static const leadingHeroTag = 'appbar-leading';
  static const titleHeroTag = 'appbar-title';
  static const double _titleMinWidth = 96;
  // Plain, full-width bar: ReFra's top bar is not a floating card.
  static const margin = EdgeInsets.zero;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colorScheme = theme.colorScheme;
    final textScaler = MediaQuery.textScalerOf(context);
    final useTvLayout = settings.useTvLayout;

    Widget? _leading = leading;
    if (_leading != null) {
      _leading = FontSizeIconTheme(
        child: _leading,
      );
    }

    Widget _title = FontSizeIconTheme(
      child: LayoutBuilder(
        builder: (context, constraints) {
          final actionWidgets = actions(context, max(0, constraints.maxWidth - _titleMinWidth));
          return Row(
            key: ValueKey(transitionKey),
            children: [
              Expanded(child: title),
              if (actionWidgets.isNotEmpty) _RefraActionGroup(children: actionWidgets),
            ],
          );
        },
      ),
    );

    final animate = context.select<Settings, bool>((v) => v.animate);
    if (animate) {
      _title = Hero(
        tag: titleHeroTag,
        flightShuttleBuilder: _flightShuttleBuilder,
        transitionOnUserGestures: true,
        child: AnimatedSwitcher(
          duration: context.read<DurationsData>().iconAnimation,
          child: _title,
        ),
      );

      if (_leading != null) {
        _leading = Hero(
          tag: leadingHeroTag,
          flightShuttleBuilder: _flightShuttleBuilder,
          transitionOnUserGestures: true,
          child: _leading,
        );
      }
    }

    return SliverPersistentHeader(
      floating: !useTvLayout,
      pinned: pinned,
      delegate: _SliverAppBarDelegate(
        height: MediaQuery.paddingOf(context).top + appBarHeightForContentHeight(contentHeight),
        child: DirectionalSafeArea(
          start: !useTvLayout,
          bottom: false,
          child: AnnotatedRegion<SystemUiOverlayStyle>(
            value: AvesApp.themeSystemOverlayStyle(theme),
            child: AvesPageBar(
              margin: margin,
              builder: (context, child) {
                return Material(
                  type: .transparency,
                  child: AInkResponse(
                    // absorb taps while providing visual feedback
                    onTap: () {},
                    onLongPress: () {},
                    containedInkWell: true,
                    highlightShape: .rectangle,
                    longPressTimeout: settings.longPressTimeout,
                    child: child,
                  ),
                );
              },
              child: Theme(
                data: theme.copyWith(
                  colorScheme: colorScheme.copyWith(
                    onSurfaceVariant: colorScheme.onSurface,
                  ),
                ),
                child: Column(
                  children: [
                    SizedBox(
                      height: textScaler.scale(kToolbarHeight),
                      child: Row(
                        children: [
                          _leading != null
                              ? Padding(
                                  padding: const EdgeInsets.only(left: 8, right: 4),
                                  child: _RefraChromeButton(child: _leading),
                                )
                              : const SizedBox(width: 16),
                          Expanded(
                            child: DefaultTextStyle(
                              style: theme.appBarTheme.titleTextStyle!,
                              child: _title,
                            ),
                          ),
                        ],
                      ),
                    ),
                    ?bottom,
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  static Widget _flightShuttleBuilder(
    BuildContext flightContext,
    Animation<double> animation,
    HeroFlightDirection flightDirection,
    BuildContext fromHeroContext,
    BuildContext toHeroContext,
  ) {
    final pushing = flightDirection == HeroFlightDirection.push;
    Widget popBuilder(context, child) => Opacity(opacity: 1 - animation.value, child: child);
    Widget pushBuilder(context, child) => Opacity(opacity: animation.value, child: child);
    return Material(
      type: MaterialType.transparency,
      child: DefaultTextStyle(
        style: DefaultTextStyle.of(toHeroContext).style,
        child: Stack(
          children: [
            AnimatedBuilder(
              animation: animation,
              builder: pushing ? popBuilder : pushBuilder,
              child: fromHeroContext.widget,
            ),
            AnimatedBuilder(
              animation: animation,
              builder: pushing ? pushBuilder : popBuilder,
              child: toHeroContext.widget,
            ),
          ],
        ),
      ),
    );
  }

  static double appBarHeightForContentHeight(double contentHeight) => margin.vertical + contentHeight;
}

/// ReFra's joined top-bar action group: the actions share one chrome surface,
/// separated by a hairline of the page colour, rounded only on the outside.
/// Mirrors `GalleryPageTopBar` + `GallerySegmentedActionGroup`.
class const _RefraActionGroup({
  required final List<Widget> children,
}) extends StatelessWidget {
  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.only(right: 8),
      child: ClipRRect(
        borderRadius: const BorderRadius.all(Radius.circular(RefraChrome.toolbarCornerRadius)),
        child: Material(
          type: MaterialType.canvas,
          color: scheme.surfaceContainerHigh,
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              for (var i = 0; i < children.length; i++) ...[
                if (i > 0)
                  SizedBox(
                    width: RefraChrome.actionSegmentGap,
                    height: RefraChrome.toolbarButtonSize,
                    child: ColoredBox(color: scheme.surfaceContainerLowest),
                  ),
                children[i],
              ],
            ],
          ),
        ),
      ),
    );
  }
}

/// A round chrome button on the page colour, the shape ReFra gives the leading
/// button of a page top bar.
class const _RefraChromeButton({
  required final Widget child,
}) extends StatelessWidget {
  @override
  Widget build(BuildContext context) {
    return Material(
      color: Theme.of(context).colorScheme.surfaceContainerHigh,
      shape: const CircleBorder(),
      clipBehavior: Clip.antiAlias,
      child: SizedBox(
        width: RefraChrome.toolbarButtonSize,
        height: RefraChrome.toolbarButtonSize,
        child: Center(child: child),
      ),
    );
  }
}

class const _SliverAppBarDelegate({
  required final double height,
  required final Widget child,
}) extends SliverPersistentHeaderDelegate {
  @override
  double get minExtent => height;

  @override
  double get maxExtent => height;

  @override
  Widget build(BuildContext context, double shrinkOffset, bool overlapsContent) => child;

  @override
  bool shouldRebuild(covariant _SliverAppBarDelegate oldDelegate) => true;
}
