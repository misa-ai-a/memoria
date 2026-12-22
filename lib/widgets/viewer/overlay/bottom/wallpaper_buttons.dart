import 'dart:math';

import 'package:aves/model/entry/entry.dart';
import 'package:aves/widgets/common/extensions/build_context.dart';
import 'package:aves/widgets/common/identity/buttons/overlay_button.dart';
import 'package:aves/widgets/viewer/action/set_wallpaper_action.dart';
import 'package:aves/widgets/viewer/overlay/bottom/bottom.dart';
import 'package:aves/widgets/viewer/overlay/bottom/viewer_buttons.dart';
import 'package:material_ui/material_ui.dart';

class const WallpaperButtons({
  super.key,
  required final AvesEntry entry,
  required final Animation<double> scale,
}) extends StatelessWidget {
  @override
  Widget build(BuildContext context) {
    const padding = ViewerButtonRowContent.padding;
    return SafeArea(
      top: false,
      bottom: false,
      child: Padding(
        padding: const EdgeInsets.only(left: padding / 2, right: padding / 2, bottom: padding),
        child: Row(
          textDirection: ViewerBottomOverlay.actionsDirection,
          children: [
            const Spacer(),
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: padding / 2),
              child: ScalingOverlayTextButton(
                scale: scale,
                onPressed: () => setEntryAsWallpaper(context, entry, exitOnSuccess: true),
                child: Text(context.l10n.viewerSetWallpaperButtonLabel),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
