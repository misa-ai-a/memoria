import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:aves/view/refra/refra_theme.dart';
import 'package:aves/widgets/settings/models/upscale_models_page.dart';

Future<void> _loadFonts() async {
  const dir = '/home/sandbox/flutter/bin/cache/artifacts/material_fonts';
  final loader = FontLoader('Roboto');
  for (final name in ['Roboto-Regular.ttf', 'Roboto-Medium.ttf', 'Roboto-Bold.ttf']) {
    final bytes = await File('$dir/$name').readAsBytes();
    loader.addFont(Future.value(ByteData.view(bytes.buffer)));
  }
  await loader.load();
  final iconLoader = FontLoader('MaterialIcons');
  final iconBytes = await File('$dir/MaterialIcons-Regular.otf').readAsBytes();
  iconLoader.addFont(Future.value(ByteData.view(iconBytes.buffer)));
  await iconLoader.load();
}

void main() {
  setUpAll(() async {
    await _loadFonts();
  });

  setUp(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(
      const MethodChannel('plugins.flutter.io/path_provider'),
      (call) async => '/tmp/aves-test',
    );
  });

  testWidgets('render upscale models page', (tester) async {
    tester.view.physicalSize = const Size(1080, 2280);
    tester.view.devicePixelRatio = 3.0;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    await tester.pumpWidget(MaterialApp(
      theme: RefraTheme.theme(brightness: Brightness.light).copyWith(textTheme: ThemeData.light().textTheme.apply(fontFamily: 'Roboto')),
      home: const UpscaleModelsPage(),
    ));
    await tester.pump(const Duration(milliseconds: 300));
    await expectLater(find.byType(UpscaleModelsPage), matchesGoldenFile('goldens/upscale_models.png'));
  });
}
