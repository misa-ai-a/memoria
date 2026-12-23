import 'package:flutter/foundation.dart';
import 'package:material_ui/material_ui.dart';

/// Shown in place of a widget that failed to build.
///
/// Flutter's own release-mode widget is a flat grey block with no text, so a
/// build failure looks like a styling problem and nobody can tell what broke.
/// This keeps the failure's own words on screen.
class const MemoriaErrorBox({
  super.key,
  required final FlutterErrorDetails details,
}) extends StatelessWidget {
  @override
  Widget build(BuildContext context) {
    final lines = details.exceptionAsString().split('\n').where((v) => v.trim().isNotEmpty).take(4).join('\n');
    return Directionality(
      textDirection: TextDirection.ltr,
      child: Container(
        padding: const EdgeInsets.all(8),
        color: const Color(0x33FF3B30),
        child: Text(
          'Build failed: $lines',
          maxLines: 8,
          overflow: TextOverflow.ellipsis,
          style: const TextStyle(
            color: Color(0xFFB3261E),
            fontSize: 10,
            height: 1.25,
          ),
        ),
      ),
    );
  }
}
