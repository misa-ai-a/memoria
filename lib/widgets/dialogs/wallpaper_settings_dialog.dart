import 'package:aves/view/view.dart';
import 'package:aves/widgets/common/extensions/build_context.dart';
import 'package:aves/widgets/dialogs/aves_dialog.dart';
import 'package:aves/widgets/dialogs/selection_dialogs/radio_list_tile.dart';
import 'package:aves_model/aves_model.dart';
import 'package:material_ui/material_ui.dart';

class WallpaperSettingsDialog extends StatefulWidget {
  static const routeName = '/dialog/wallpaper_settings';

  const new({super.key});

  @override
  State<WallpaperSettingsDialog> createState() => _WallpaperSettingsDialogState();
}

class _WallpaperSettingsDialogState extends State<WallpaperSettingsDialog> {
  // Both screens by default: a wallpaper that silently skips the lock screen is
  // the exact complaint this dialog produced. The choice is still here for
  // anyone who wants only one of them.
  WallpaperTarget _selectedTarget = WallpaperTarget.homeLock;
  bool _useScrollEffect = true;

  @override
  Widget build(BuildContext context) {
    return AvesDialog(
      scrollableContent: [
        RadioGroup<WallpaperTarget>(
          groupValue: _selectedTarget,
          onChanged: (volume) => setState(() => _selectedTarget = volume!),
          child: Column(
            crossAxisAlignment: .start,
            children: [
              ...WallpaperTarget.values.map((value) {
                return SelectionRadioListTile<WallpaperTarget>(
                  value: value,
                  title: value.getName(context),
                );
              }),
              SwitchListTile(
                value: _useScrollEffect,
                onChanged: (v) => setState(() => _useScrollEffect = v),
                title: Text(context.l10n.wallpaperUseScrollEffect),
              ),
            ],
          ),
        ),
      ],
      actions: [
        const CancelButton(),
        TextButton(
          onPressed: () => Navigator.maybeOf(context)?.pop<(WallpaperTarget, bool)>((_selectedTarget, _useScrollEffect)),
          child: Text(context.l10n.applyButtonLabel),
        ),
      ],
    );
  }
}
