import 'package:aves/model/settings/settings.dart';
import 'package:aves/model/source/foreign_trash.dart';
import 'package:aves/services/common/services.dart';
import 'package:aves/theme/icons.dart';
import 'package:aves/utils/file_utils.dart';
import 'package:material_ui/material_ui.dart';
import 'package:intl/intl.dart' as intl;

/// Other apps' bins, shown next to Memoria's own Recycle Bin.
///
/// This screen only reads. Nothing here is ever moved or deleted by Memoria,
/// because another app's bin belongs to that app and its own bookkeeping.
class ForeignTrashPage extends StatefulWidget {
  static const routeName = '/foreign_bins';

  const ForeignTrashPage({super.key});

  @override
  State<ForeignTrashPage> createState() => _ForeignTrashPageState();
}

class _ForeignTrashPageState extends State<ForeignTrashPage> {
  bool _loading = true;
  bool _hasAllFilesAccess = false;
  List<ForeignBin> _bins = const [];

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() => _loading = true);
    bool access = false;
    List<ForeignBin> bins = const [];
    try {
      access = await storagePermissionService.hasAllFilesAccess();
      bins = await foreignTrashScanner.scan();
    } catch (e, stack) {
      await reportService.recordError(e, stack);
    }
    if (!mounted) return;
    setState(() {
      _hasAllFilesAccess = access;
      _bins = bins;
      _loading = false;
    });
  }

  Future<void> _requestAccess() async {
    await storagePermissionService.requestAllFilesAccess();
  }

  @override
  Widget build(BuildContext context) {
    final totalBytes = _bins.fold<int>(0, (sum, bin) => sum + bin.sizeBytes);

    return Scaffold(
      appBar: AppBar(
        title: const Text('Other apps\' bins'),
        actions: [
          IconButton(
            onPressed: _loading ? null : _load,
            icon: const Icon(AIcons.refresh),
            tooltip: 'Scan again',
          ),
        ],
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : RefreshIndicator(
              onRefresh: _load,
              child: ListView(
                padding: const EdgeInsets.symmetric(vertical: 8),
                children: [
                  _buildNote(context, totalBytes),
                  if (!_hasAllFilesAccess) _buildAccessCard(context),
                  if (_bins.isEmpty)
                    Padding(
                      padding: const EdgeInsets.fromLTRB(20, 32, 20, 32),
                      child: Text(
                        'No bins from other apps were found on this phone.\n\n'
                        'Memoria looks in Android/.Trash, Android/data/<app>/files/trash, '
                        'and the .trashed, .recycle and Trash folders at the top of each storage.',
                        style: Theme.of(context).textTheme.bodyMedium?.copyWith(height: 1.4),
                      ),
                    )
                  else
                    ..._bins.map((bin) => _buildBinTile(context, bin)),
                  const SizedBox(height: 24),
                ],
              ),
            ),
    );
  }

  Widget _buildNote(BuildContext context, int totalBytes) {
    final theme = Theme.of(context);
    final sizeText = formatFileSize(settings.avesLocale, totalBytes, round: 0);
    return Padding(
      padding: const EdgeInsets.fromLTRB(20, 8, 20, 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            _bins.isEmpty ? 'Nothing found yet' : '$sizeText in ${_bins.length} ${_bins.length == 1 ? 'bin' : 'bins'} from other apps',
            style: theme.textTheme.titleMedium,
          ),
          const SizedBox(height: 8),
          Text(
            'These belong to other apps. Memoria shows them so you can see what is being held, '
            'but it will never delete or move anything here: restore from the app that owns the bin.',
            style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant, height: 1.4),
          ),
          const SizedBox(height: 8),
          Text(
            'Cloud bins are not visible to any app on the phone. Google Photos\' bin lives in your Google account, '
            'so open Google Photos to empty or restore from it.',
            style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant, height: 1.4),
          ),
        ],
      ),
    );
  }

  Widget _buildAccessCard(BuildContext context) {
    final theme = Theme.of(context);
    return Card(
      margin: const EdgeInsets.fromLTRB(16, 4, 16, 12),
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text('Bins inside Android/ need file access', style: theme.textTheme.titleSmall),
            const SizedBox(height: 6),
            Text(
              'Without it, Memoria can still see the bins at the top of your storage, '
              'but not Android/.Trash or other apps\' own bins.',
              style: theme.textTheme.bodySmall?.copyWith(height: 1.4),
            ),
            const SizedBox(height: 12),
            FilledButton(
              onPressed: _requestAccess,
              child: const Text('Allow file access'),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildBinTile(BuildContext context, ForeignBin bin) {
    final theme = Theme.of(context);
    final sizeText = formatFileSize(settings.avesLocale, bin.sizeBytes, round: 0);
    final count = bin.items.length;
    return ExpansionTile(
      leading: Icon(bin.isOwnBin ? AIcons.bin : AIcons.folder),
      title: Text(bin.label),
      subtitle: Text(
        '$count ${count == 1 ? 'item' : 'items'} · $sizeText\n${bin.path}',
        style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant),
      ),
      initiallyExpanded: false,
      childrenPadding: const EdgeInsets.only(bottom: 8),
      children: [
        for (final item in bin.items.take(50))
          ListTile(
            dense: true,
            contentPadding: const EdgeInsets.symmetric(horizontal: 28),
            leading: const Icon(AIcons.image, size: 20),
            title: Text(item.name, maxLines: 1, overflow: TextOverflow.ellipsis),
            subtitle: Text(
              [
                formatFileSize(settings.avesLocale, item.sizeBytes, round: 0),
                if (item.modified != null) intl.DateFormat.yMMMd(settings.avesLocale.languageBcp47).format(item.modified!),
              ].join(' · '),
              style: theme.textTheme.bodySmall,
            ),
          ),
        Padding(
          padding: const EdgeInsets.fromLTRB(28, 4, 28, 0),
          child: Align(
            alignment: Alignment.centerLeft,
            child: Text(
              bin.isOwnBin
                  ? 'Memoria\'s own bin. Restore items from the Recycle Bin.'
                  : 'Restore these in ${bin.label}. Memoria will not touch this folder.',
              style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant),
            ),
          ),
        ),
      ],
    );
  }
}
