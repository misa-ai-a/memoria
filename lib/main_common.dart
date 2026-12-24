import 'dart:isolate';
import 'dart:ui' show PlatformDispatcher;

import 'package:aves/app_flavor.dart';
import 'package:aves/services/common/services.dart';
import 'package:aves/services/crash_log_service.dart';
import 'package:aves/widgets/aves_app.dart';
import 'package:aves/widgets/common/memoria_error_box.dart';
import 'package:equatable/equatable.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:leak_tracker/leak_tracker.dart';
import 'package:material_ui/material_ui.dart';

void mainCommon(AppFlavor flavor, {Map<String, Object?>? debugIntentData}) {
  debugProfilePlatformChannels = false;

  // HttpClient.enableTimelineLogging = true; // enable network traffic logging
  // debugPrintGestureArenaDiagnostics = true;
  // debugPrintRecognizerCallbacksTrace = true;
  // debugPrintResamplingMargin = true;

  EquatableConfig.stringify = true;
  initPlatformServices();

  // Nothing the app throws may vanish. A crash on a phone we cannot attach to is
  // a stack trace in a file or it is nothing, so both the framework's errors and
  // the ones that escape a future land in the crash log before anything else runs.
  final previousOnError = FlutterError.onError;
  FlutterError.onError = (details) {
    crashLogService.record(details.exception, details.stack, source: 'flutter');
    previousOnError?.call(details);
  };
  PlatformDispatcher.instance.onError = (error, stack) {
    crashLogService.record(error, stack, source: 'uncaught');
    return true;
  };

  Isolate.current.addErrorListener(
    RawReceivePort((pair) {
      final errorAndStacktrace = pair as List;
      final error = errorAndStacktrace[0] as String;
      final stackTraceString = errorAndStacktrace[1] as String?;
      final stackTrace = stackTraceString != null ? StackTrace.fromString(stackTraceString) : null;
      reportService.recordError(error, stackTrace);
    }).sendPort,
  );

  // Errors during the widget build phase will show by default:
  // - in debug mode: error on red background
  // - in profile/release mode: plain grey background
  // A grey block tells nobody which widget broke, so name the failure instead.
  // cf https://docs.flutter.dev/testing/errors
  ErrorWidget.builder = (details) => MemoriaErrorBox(details: details);

  LeakTracking.start();
  FlutterMemoryAllocations.instance.addListener(
    (event) => LeakTracking.dispatchObjectEvent(event.toMap()),
  );
  runApp(AvesApp(flavor: flavor, debugIntentData: debugIntentData));
}
