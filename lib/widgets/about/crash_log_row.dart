import 'package:aves/services/android_debug_service.dart';
import 'package:aves/services/crash_log_service.dart';
import 'package:material_ui/material_ui.dart';

/// The way a crash leaves the phone.
///
/// The app writes a stack to a file when it dies, but a file on his phone is no
/// use unless he can send it. This row shares the newest log, and when there is
/// none it says so instead of opening an empty sheet.
class CrashLogRow extends StatelessWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context) {
    return ListTile(
      leading: const Icon(Icons.bug_report_outlined),
      title: const Text('Share crash log'),
      subtitle: const Text('Sends the last crash, with the device and the memory it had'),
      onTap: () async {
        final messenger = ScaffoldMessenger.maybeOf(context);
        final file = await crashLogService.latest();
        if (file == null) {
          messenger?.showSnackBar(const SnackBar(content: Text('No crash log yet. Nothing has crashed since this build was installed.')));
          return;
        }
        String text;
        try {
          text = await file.readAsString();
        } catch (e) {
          messenger?.showSnackBar(SnackBar(content: Text('Could not read the crash log: $e')));
          return;
        }
        final opened = await AndroidDebugService.shareText(text, subject: 'Memoria crash log - ${file.path.split('/').last}');
        if (!opened) {
          messenger?.showSnackBar(SnackBar(content: Text('Could not open the share sheet. The log is at ${file.path}')));
        }
      },
    );
  }
}
