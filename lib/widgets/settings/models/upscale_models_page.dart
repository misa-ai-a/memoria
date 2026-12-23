// Part of the Aves-based gallery fork.
//
// Settings > Upscaling models.
//
// No model ships in the APK. This page lists what can be downloaded, shows the
// size before a download, and lets the user download, delete and choose the
// active model. With no model installed the upscale action sends the user here.

import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_localizations/flutter_localizations.dart' as gl;
import 'package:aves/l10ngen/app_localizations.dart';

import 'package:aves/services/upscale_model_manager.dart';
import 'package:aves/theme/memoria_appearance.dart';
import 'package:aves/theme/memoria_style.dart';
import 'package:aves/view/refra/refra_theme.dart';

class UpscaleModelsPage extends StatefulWidget {
  const UpscaleModelsPage({super.key});

  @override
  State<UpscaleModelsPage> createState() => _UpscaleModelsPageState();
}

class _UpscaleModelsPageState extends State<UpscaleModelsPage> {
  final _manager = UpscaleModelManager.instance;
  StreamSubscription<Map<String, UpscaleModelState>>? _sub;

  @override
  void initState() {
    super.initState();
    _sub = _manager.states.listen((_) {
      if (mounted) {
        setState(() {});
      }
    });
    _manager.refresh();
  }

  @override
  void dispose() {
    _sub?.cancel();
    super.dispose();
  }

  String _formatSize(int bytes) {
    if (bytes < 1024 * 1024) {
      return '${(bytes / 1024).round()} KB';
    }
    return '${(bytes / (1024 * 1024)).toStringAsFixed(1)} MB';
  }

  Future<void> _download(UpscaleModel model) async {
    final state = await _manager.download(model);
    if (!mounted) {
      return;
    }
    if (state.status == UpscaleModelStatus.installed) {
      _showMessage('${model.title} downloaded');
    } else if (state.error != null) {
      _showMessage('Download failed. Nothing was changed.');
    }
  }

  Future<void> _delete(UpscaleModel model) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text('Delete ${model.title}?'),
        content: const Text('Upscaling will ask for a model until you download one again.'),
        actions: [
          TextButton(onPressed: () => Navigator.of(context).pop(false), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.of(context).pop(true), child: const Text('Delete')),
        ],
      ),
    );
    if (confirmed != true) {
      return;
    }
    await _manager.delete(model);
    if (mounted) {
      _showMessage('${model.title} deleted');
    }
  }

  void _showMessage(String message) {
    ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(message)));
  }

  Widget _buildRow(UpscaleModel model) {
    final state = _manager.state[model.id];
    final status = state?.status ?? UpscaleModelStatus.notDownloaded;
    final installed = status == UpscaleModelStatus.installed;
    final downloading = status == UpscaleModelStatus.downloading;
    final active = _manager.activeId == model.id;

    // Size, the memory it asks for, and how long a photo takes: a slow model is
    // a fine choice as long as the row says so before the download.
    final summary = StringBuffer(_formatSize(model.byteSize));
    summary.write(' · ${model.speed}');
    if (model.declaredRamFloorGb > 0) {
      summary.write(' · ${model.declaredRamFloorGb} GB RAM');
    }

    Widget trailing;
    if (downloading) {
      trailing = SizedBox(
        width: 36,
        height: 36,
        child: Padding(
          padding: const EdgeInsets.all(8),
          child: CircularProgressIndicator(strokeWidth: 3, value: state?.progress),
        ),
      );
    } else if (installed) {
      trailing = Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (active)
            Icon(Icons.check_circle, color: Theme.of(context).colorScheme.primary)
          else
            TextButton(onPressed: () => _manager.setActive(model.id), child: const Text('Use')),
          IconButton(
            tooltip: 'Delete',
            onPressed: () => _delete(model),
            icon: const Icon(Icons.delete_outline),
          ),
        ],
      );
    } else {
      trailing = IconButton.filled(
        tooltip: 'Download',
        onPressed: () => _download(model),
        icon: const Icon(Icons.download),
      );
    }

    return RefraRow(
      icon: Icons.auto_awesome_outlined,
      title: model.title,
      summary: '${summary.toString()}\n${model.description}',
      trailing: trailing,
      onTap: installed && !active ? () => _manager.setActive(model.id) : null,
    );
  }

  @override
  Widget build(BuildContext context) {
    final installedCount = _manager.state.values.where((s) => s.installed).length;
    // This page is pushed from the editor, which keeps its own Localizations:
    // without this the AppBar throws "No MaterialLocalizations found" and the
    // page renders as a red error screen on top of a working download.
    // The page is pushed from the editor, which draws its own palette, so it has
    // to draw that palette too: it was rendering light inside the dark editor.
    final themed = Theme(
      data: MStyles.apply(Theme.of(context), style: MAppearanceSettings.instance.style, brightness: MStyleSpec.resolvedBrightness(context)),
      child: Builder(builder: (context) => _buildPage(context, installedCount)),
    );
    return Localizations(
      locale: Localizations.maybeLocaleOf(context) ?? const Locale('en'),
      delegates: [
        ...AppLocalizations.localizationsDelegates,
        ...gl.GlobalMaterialLocalizations.delegates,
      ],
      child: themed,
    );
  }

  Widget _buildPage(BuildContext context, int installedCount) {
    final spec = MStyleSpec.of(context);
    return Scaffold(
      backgroundColor: spec.page,
      appBar: AppBar(title: const Text('Upscaling models')),
      body: ListView(
        padding: const EdgeInsets.only(top: RefraSpacing.large),
        children: [
          // Grouped by the phone a model is built for, so the heavy ones are a
          // deliberate choice rather than the first thing on the page.
          RefraSection(
            title: 'FOR A 4 GB PHONE',
            children: [for (final model in upscaleCatalogue.where((m) => m.tier == UpscaleTier.lowRam)) _buildRow(model)],
          ),
          RefraSection(
            title: 'FOR A PHONE WITH 6 GB OR MORE',
            children: [for (final model in upscaleCatalogue.where((m) => m.tier == UpscaleTier.highRam)) _buildRow(model)],
          ),
          RefraSection(
            title: 'ABOUT',
            children: [
              RefraRow(
                icon: Icons.model_training_outlined,
                title: 'Upscaling needs a model',
                summary: installedCount == 0
                    ? 'Download one to use AI upscaling. Nothing is downloaded automatically.'
                    : 'Upscaling uses the model marked with a check.',
              ),
              RefraRow(
                icon: Icons.gavel_outlined,
                title: 'Model licence',
                summary: upscaleCatalogue.map((m) => m.licenceShort).toSet().join(', '),
              ),
              RefraRow(
                icon: Icons.verified_outlined,
                title: 'Downloads are verified',
                summary: 'Checked against SHA-256. A failed download changes nothing.',
              ),
            ],
          ),
        ],
      ),
    );
  }
}
