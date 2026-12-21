// Part of the Aves-based gallery fork.
//
// Settings > Backup.
//
// One field and one Connect button until the gallery backup has somewhere to
// go. The token is stored in app-private storage and is never shown again
// after it is saved; the page only ever says which account it belongs to.

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';

import 'package:aves/l10ngen/app_localizations.dart';
import 'package:aves/services/backup_runner.dart';
import 'package:aves/services/backup_service.dart';
import 'package:aves/view/refra/refra_theme.dart';

class BackupPage extends StatefulWidget {
  const BackupPage({super.key});

  @override
  State<BackupPage> createState() => _BackupPageState();
}

class _BackupPageState extends State<BackupPage> {
  final _service = BackupService.instance;
  final _tokenController = TextEditingController();

  bool _busy = false;
  bool _obscure = true;
  String? _repo;
  String? _error;
  bool _enabled = false;
  bool _wifiOnly = true;
  bool _showReplace = false;
  bool _backupRunning = false;
  String? _backupSummary;

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    _tokenController.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    final repo = await _service.repo();
    final connected = await _service.isConnected();
    final enabled = await _service.enabled;
    final wifiOnly = await _service.wifiOnly;
    if (!mounted) {
      return;
    }
    setState(() {
      _repo = connected ? repo : null;
      _enabled = enabled;
      _wifiOnly = wifiOnly;
    });
  }

  Future<void> _connect() async {
    final token = _tokenController.text.trim();
    if (token.isEmpty) {
      setState(() => _error = 'Paste a token first.');
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    final result = await _service.connect(token);
    if (!mounted) {
      return;
    }
    setState(() {
      _busy = false;
      _repo = result.repo;
      _tokenController.clear();
      switch (result.failure) {
        case ConnectFailure.none:
          _error = null;
          _enabled = true;
          break;
        case ConnectFailure.refused:
          _error = 'Hugging Face did not accept that token. Nothing was saved.';
          break;
        case ConnectFailure.wrongAccount:
          _error = 'That token belongs to ${result.account}, not ${BackupService.datasetOwner}. Nothing was saved, so nothing is written into another account.';
          break;
        case ConnectFailure.unavailable:
          _error = 'Backup is not available in this build.';
          break;
      }
    });
    if (result.failure == ConnectFailure.none) {
      await _service.setEnabled(true);
      if (mounted) {
        setState(() => _showReplace = false);
      }
    }
  }

  Future<void> _disconnect() async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Disconnect backup?'),
        content: const Text('Photos already backed up stay on Hugging Face. Nothing is deleted from this phone.'),
        actions: [
          TextButton(onPressed: () => Navigator.of(context).pop(false), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.of(context).pop(true), child: const Text('Disconnect')),
        ],
      ),
    );
    if (confirmed != true) {
      return;
    }
    await _service.disconnect();
    if (!mounted) {
      return;
    }
    setState(() {
      _repo = null;
      _enabled = false;
    });
  }

  Widget _buildConnect() {
    return RefraSection(
      title: _showReplace ? 'REPLACE TOKEN' : 'CONNECT',
      children: [
        Padding(
          padding: const EdgeInsets.symmetric(horizontal: RefraSpacing.screenHorizontal, vertical: RefraSpacing.small),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text(
                'Backup keeps a private copy in your own Hugging Face account. Paste a token that can write to your backup dataset.',
                style: Theme.of(context).textTheme.bodyMedium,
              ),
              const SizedBox(height: RefraSpacing.medium),
              TextField(
                controller: _tokenController,
                obscureText: _obscure,
                autocorrect: false,
                enableSuggestions: false,
                decoration: InputDecoration(
                  labelText: 'Hugging Face token',
                  border: const OutlineInputBorder(),
                  suffixIcon: IconButton(
                    tooltip: _obscure ? 'Show' : 'Hide',
                    icon: Icon(_obscure ? Icons.visibility_outlined : Icons.visibility_off_outlined),
                    onPressed: () => setState(() => _obscure = !_obscure),
                  ),
                ),
              ),
              const SizedBox(height: RefraSpacing.small),
              FilledButton(
                onPressed: _busy ? null : _connect,
                child: Text(_busy ? 'Checking…' : 'Connect'),
              ),
              if (_error != null) ...[
                const SizedBox(height: RefraSpacing.small),
                Text(_error!, style: TextStyle(color: Theme.of(context).colorScheme.error)),
              ],
              if (_showReplace) ...[
                const SizedBox(height: RefraSpacing.small),
                TextButton(
                  onPressed: _busy ? null : () => setState(() => _showReplace = false),
                  child: const Text('Cancel'),
                ),
              ],
            ],
          ),
        ),
      ],
    );
  }

  Future<void> _backUpNow() async {
    setState(() {
      _backupRunning = true;
      _backupSummary = null;
    });
    try {
      final result = await BackupRunner.instance.runOnce(byteBudget: 40 * 1024 * 1024);
      if (mounted) {
        setState(() => _backupSummary = result.summary);
      }
    } on BackupException catch (e) {
      if (mounted) {
        setState(() => _backupSummary = e.plainReason);
      }
    } catch (_) {
      if (mounted) {
        setState(() => _backupSummary = 'The backup stopped. Nothing was marked as done.');
      }
    } finally {
      if (mounted) {
        setState(() => _backupRunning = false);
      }
    }
  }

  Widget _buildConnected() {
    return RefraSection(
      title: 'BACKUP',
      children: [
        RefraRow(
          icon: Icons.cloud_outlined,
          title: _enabled ? 'Backing up to Hugging Face' : 'Backup paused',
          summary: _repo ?? '',
          trailing: Switch(
            value: _enabled,
            onChanged: (value) async {
              await _service.setEnabled(value);
              if (mounted) {
                setState(() => _enabled = value);
              }
            },
          ),
        ),
        RefraRow(
          icon: Icons.backup_outlined,
          title: 'Back up now',
          summary: _backupSummary ?? 'Uploads anything new, then stops. Photos already up are skipped.',
          trailing: _backupRunning
              ? const SizedBox(width: 24, height: 24, child: CircularProgressIndicator(strokeWidth: 3))
              : null,
          onTap: _backupRunning ? null : _backUpNow,
        ),
        RefraRow(
          icon: Icons.wifi_outlined,
          title: 'Wi-Fi only',
          summary: 'Uploads wait for Wi-Fi. A first backup of a large gallery takes hours.',
          trailing: Switch(
            value: _wifiOnly,
            onChanged: (value) async {
              await _service.setWifiOnly(value);
              if (mounted) {
                setState(() => _wifiOnly = value);
              }
            },
          ),
        ),
        RefraRow(
          icon: Icons.vpn_key_outlined,
          title: 'Replace token',
          summary: 'Use a new token without losing what is already backed up.',
          onTap: () async {
            setState(() => _showReplace = true);
          },
        ),
        RefraRow(
          icon: Icons.link_off,
          title: 'Disconnect',
          summary: 'Forget the token on this phone. Nothing is deleted from Hugging Face.',
          onTap: _disconnect,
        ),
      ],
    );
  }

  @override
  Widget build(BuildContext context) {
    // Pushed from Settings, which does not carry localizations onto the root
    // navigator: without this the AppBar and TextField throw
    // "No MaterialLocalizations found" and the page is an error screen.
    return Localizations(
      locale: Localizations.maybeLocaleOf(context) ?? const Locale('en'),
      delegates: const [
        ...AppLocalizations.localizationsDelegates,
        ...GlobalMaterialLocalizations.delegates,
      ],
      child: Scaffold(
      appBar: AppBar(title: const Text('Backup')),
      body: ListView(
        padding: const EdgeInsets.only(top: RefraSpacing.large),
        children: [
          if (_repo == null) _buildConnect() else if (_showReplace) _buildConnect() else _buildConnected(),
          RefraSection(
            title: 'ABOUT',
            children: [
              const RefraRow(
                icon: Icons.lock_outline,
                title: 'Private',
                summary: 'Uploads go to a private dataset in your own account. Nobody else can see them.',
              ),
              const RefraRow(
                icon: Icons.verified_outlined,
                title: 'Checked after upload',
                summary: 'Each file is compared by size and checksum. A file that does not match is uploaded again, never counted as done.',
              ),
              const RefraRow(
                icon: Icons.sd_storage_outlined,
                title: 'Nothing is deleted',
                summary: 'Backup only uploads. Deleting a photo on this phone does not delete it here.',
              ),
            ],
          ),
        ],
      ),
      ),
    );
  }
}
