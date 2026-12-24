import 'dart:async';
import 'dart:math';
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:aves/model/entry/entry.dart';
import 'package:aves/model/entry/extensions/images.dart';
import 'package:aves/model/entry/extensions/props.dart';
import 'package:aves/services/wallpaper_service.dart';
import 'package:aves/widgets/common/action_mixins/feedback.dart';
import 'package:aves/widgets/common/extensions/build_context.dart';
import 'package:aves/widgets/dialogs/aves_dialog.dart';
import 'package:aves/widgets/dialogs/wallpaper_settings_dialog.dart';
import 'package:aves/widgets/viewer/video/conductor.dart';
import 'package:aves/widgets/viewer/view/conductor.dart';
import 'package:aves_model/aves_model.dart';
import 'package:flutter/services.dart';
import 'package:latlong2/latlong.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

class _WallpaperFeedback with FeedbackMixin {}

final _feedback = _WallpaperFeedback();

/// Sets the current entry as wallpaper, from the wallpaper mode row and from the
/// normal viewer action list. In wallpaper mode the app closes afterwards; from
/// the normal viewer it stays and confirms.
Future<void> setEntryAsWallpaper(BuildContext context, AvesEntry entry, {bool exitOnSuccess = false}) async {
  final l10n = context.l10n;
  final value = await showAvesDialog<(WallpaperTarget, bool)>(
    context: context,
    builder: (context) => const WallpaperSettingsDialog(),
    routeSettings: const RouteSettings(name: WallpaperSettingsDialog.routeName),
  );
  if (value == null) return;

  final reportController = StreamController.broadcast();
  unawaited(
    _feedback.showOpReport(
      context: context,
      opStream: reportController.stream,
    ),
  );

  var region = _getVisibleRegion(context, entry);
  if (region == null) return;

  final (target, useScrollEffect) = value;
  if (useScrollEffect) {
    final deltaX = min(region.left, entry.displaySize.width - region.right);
    region = Rect.fromLTRB(region.left - deltaX, region.top, region.right + deltaX, region.bottom);
  }

  final bytes = await _getBytes(context, entry, region);

  final applied = bytes == null ? const <String, Object?>{} : await WallpaperService.set(bytes, target, uri: entry.uri.toString());
  unawaited(reportController.close());

  // Say which screens took the picture, and when the lock screen did not, hand
  // the photo to the phone's own wallpaper app instead of claiming the phone
  // cannot do it. The lock id is the test: on several OEM builds (Vivo/Funtouch,
  // Xiaomi, Huawei) the framework ignores FLAG_LOCK without an error, so the id
  // never moves even though the call "succeeded".
  final wantedLock = target != WallpaperTarget.home;
  final homeOk = (applied['homeOk'] as int? ?? 0) > 0;
  final lockOk = (applied['lockOk'] as int? ?? 0) > 0;

  // What the phone itself says about its lock screen, when it says anything.
  final lockChangeEnabled = applied['lockChangeEnabled'] as int? ?? -1;
  final lockTheme = (applied['lockTheme'] as String?) ?? '';

  final lockEmptySlot = (applied['lockEmptySlot'] as int? ?? 0) > 0;
  final lockStyleBlocked = (applied['lockStyleBlocked'] as int? ?? 0) > 0;
  final blockedStyleName = (applied['lockStyle'] as String?) ?? '';

  if (wantedLock && lockStyleBlocked) {
    // A downloaded lock-screen style draws its own picture and its own clock, and
    // it overrides both the framework call and the cropper. Nothing was set, so
    // nothing is claimed: the message names the style and opens the screen where
    // the owner switches it, because that is the only thing that will work.
    if (context.mounted) {
      ScaffoldMessenger.maybeOf(context)?.showSnackBar(
        SnackBar(
          duration: const Duration(seconds: 10),
          content: Text(
            blockedStyleName.isEmpty
                ? 'Your lock screen is using a downloaded style, which keeps its own picture. Open Lock screen style, pick Light, then set this photo again.'
                : 'Your lock screen is using the "$blockedStyleName" style, which keeps its own picture. Open Lock screen style, pick Light, then set this photo again.',
          ),
          action: SnackBarAction(
            label: 'Open',
            onPressed: () => WallpaperService.openLockStyleSettings(),
          ),
        ),
      );
    }
    return;
  }

  if (wantedLock && !lockOk && lockEmptySlot) {
    // The phone had no framework lock wallpaper before we ran, so there was
    // nothing to change and nothing we did removed it. This is the state where
    // the phone's own wallpaper app is the only route, and the message says so
    // instead of blaming the call.
    final opened = await WallpaperService.openChooser(entry.uri.toString());
    if (context.mounted) {
      final String reason;
      if (lockChangeEnabled == 0) {
        reason = 'Lock-screen wallpaper changes are turned off on this phone';
      } else {
        reason = 'This phone has no framework lock wallpaper to set';
      }
      final message = opened
          ? '$reason. Its own wallpaper app is open with your photo: tap Set wallpaper, then choose Lock screen.'
          : '$reason. Open its own wallpaper app with this photo and choose Lock screen.';
      ScaffoldMessenger.maybeOf(context)?.showSnackBar(SnackBar(content: Text(message)));
    }
    return;
  }

  if (wantedLock && !lockOk) {
    // This phone did not take the lock wallpaper from us, so nothing here may
    // say it did. Hand the photo to the phone's own wallpaper app and say what
    // actually happened, including the home screen when that one did take it.
    final opened = await WallpaperService.openChooser(entry.uri.toString());
    if (context.mounted) {
      const nextSteps = 'tap Set wallpaper, then choose Lock screen.';
      final message = opened
          ? (homeOk
              ? 'Home screen wallpaper set. This phone keeps lock wallpapers in its own app, which is open with your photo: $nextSteps'
              : 'This phone keeps lock wallpapers in its own app, which is open with your photo: $nextSteps')
          : (homeOk
              ? 'Home screen wallpaper set. Open your phone\'s own wallpaper app with this photo and $nextSteps'
              : 'This phone keeps lock wallpapers in its own app. Open it with this photo and $nextSteps');
      ScaffoldMessenger.maybeOf(context)?.showSnackBar(SnackBar(content: Text(message)));
    }
    return;
  }

  final lockResKnown = (applied['lockResKnown'] as int? ?? 0) > 0;
  final lockResOurs = (applied['lockResOurs'] as int? ?? 0) > 0;
  final lockResPackage = (applied['lockResPackage'] as String?) ?? '';
  if (wantedLock && lockOk && lockResKnown && !lockResOurs) {
    // The id moved, but the phone's own record says another package set the lock
    // wallpaper. That contradiction is reported, not smoothed over.
    if (context.mounted) {
      ScaffoldMessenger.maybeOf(context)?.showSnackBar(
        SnackBar(
          content: Text('The lock screen changed, but this phone records $lockResPackage as the app that set it.'),
        ),
      );
    }
    return;
  }

  final success = homeOk || lockOk;
  if (success) {
    if (exitOnSuccess) {
      await SystemNavigator.pop();
    } else if (context.mounted) {
      final message = !wantedLock
          ? 'Wallpaper set on the home screen'
          : homeOk
              ? 'Wallpaper set on the home and lock screens'
              : 'Wallpaper set on the lock screen';
      ScaffoldMessenger.maybeOf(context)?.showSnackBar(SnackBar(content: Text(message)));
    }
  } else {
    ScaffoldMessenger.maybeOf(context)?.showSnackBar(SnackBar(content: Text(l10n.genericFailureFeedback)));
  }
}

Rect? _getVisibleRegion(BuildContext context, AvesEntry entry) {
  final viewState = context.read<ViewStateConductor>().getOrCreateController(entry).viewState;
  final viewportSize = viewState.viewportSize;
  final contentSize = viewState.contentSize;
  final scale = viewState.scale;
  if (viewportSize == null || contentSize == null || contentSize.isEmpty || scale == null) return null;

  final center = (contentSize / 2 - viewState.position / scale) as Size;
  final regionSize = viewportSize / scale;
  final regionTopLeft = (center - regionSize / 2) as Offset;
  return regionTopLeft & regionSize;
}

Future<Uint8List?> _getBytes(BuildContext context, AvesEntry entry, Rect displayRegion) async {
  final viewState = context.read<ViewStateConductor>().getOrCreateController(entry).viewState;
  final scale = viewState.scale;

  final displaySize = entry.displaySize;
  if (displaySize.isEmpty || scale == null) return null;

  var storageRegion = Rectangle(
    displayRegion.left,
    displayRegion.top,
    displayRegion.width,
    displayRegion.height,
  );

  final rotationDegrees = entry.rotationDegrees;
  final isFlipped = entry.isFlipped;
  var needCrop = false, needOrientation = false;

  ImageProvider? provider;
  if (entry.isSvg) {
    provider = entry.getRegion(
      scale: scale,
      region: storageRegion,
    );
  } else if (entry.isVideo) {
    final videoController = context.read<VideoConductor>().getController(entry);
    if (videoController != null) {
      final bytes = await videoController.captureFrame();
      if (bytes != null) {
        needOrientation = rotationDegrees != 0 || isFlipped;
        needCrop = true;
        provider = MemoryImage(bytes);
      }
    }
  } else if (entry.isDecodingSupported) {
    if (entry.useTiles) {
      // provider image is already cropped, but not rotated
      needOrientation = rotationDegrees != 0 || isFlipped;
      if (needOrientation) {
        final transform = Matrix4.identity()
          ..translateByDouble(entry.width / 2.0, entry.height / 2.0, 0, 1)
          ..scaleByDouble(isFlipped ? -1.0 : 1.0, 1.0, 1.0, 1.0)
          ..rotateZ(-degToRadian(rotationDegrees.toDouble()))
          ..translateByDouble(-displaySize.width / 2.0, -displaySize.height / 2.0, 0, 1);

        // apply EXIF orientation
        final regionRectDouble = Rect.fromLTWH(displayRegion.left.toDouble(), displayRegion.top.toDouble(), displayRegion.width.toDouble(), displayRegion.height.toDouble());
        final tl = MatrixUtils.transformPoint(transform, regionRectDouble.topLeft);
        final br = MatrixUtils.transformPoint(transform, regionRectDouble.bottomRight);
        storageRegion = Rectangle<double>.fromPoints(
          Point<double>(tl.dx, tl.dy),
          Point<double>(br.dx, br.dy),
        );
      }

      final devicePixelRatio = MediaQuery.devicePixelRatioOf(context);
      final sampleSize = ExtraAvesEntryImages.sampleSizeForScale(magnifierScale: scale, devicePixelRatio: devicePixelRatio);
      provider = entry.getRegion(sampleSize: sampleSize, region: storageRegion);
      displayRegion = Rect.fromLTWH(
        displayRegion.left / sampleSize,
        displayRegion.top / sampleSize,
        displayRegion.width / sampleSize,
        displayRegion.height / sampleSize,
      );
    } else {
      // provider image is already rotated, but not cropped
      needCrop = true;
      provider = entry.getFullImage();
    }
  }
  if (provider == null) return null;

  final imageInfoCompleter = Completer<ImageInfo?>();
  final imageStream = provider.resolve(ImageConfiguration.empty);
  final imageStreamListener = ImageStreamListener((image, synchronousCall) async {
    imageInfoCompleter.complete(image);
  }, onError: imageInfoCompleter.completeError);
  imageStream.addListener(imageStreamListener);
  ImageInfo? regionImageInfo;
  try {
    regionImageInfo = await imageInfoCompleter.future;
  } catch (error) {
    debugPrint('failed to get image for region=$displayRegion with error=$error');
  }
  imageStream.removeListener(imageStreamListener);
  var image = regionImageInfo?.image;
  if (image == null) return null;

  if (needCrop || needOrientation) {
    final recorder = ui.PictureRecorder();
    final canvas = Canvas(recorder);

    final w = image.width.toDouble();
    final h = image.height.toDouble();
    final imageDisplaySize = entry.isRotated ? Size(h, w) : Size(w, h);
    var cropDx = -displayRegion.left.toDouble();
    var cropDy = -displayRegion.top.toDouble();

    if (needOrientation) {
      // apply EXIF orientation
      if (isFlipped) {
        canvas.scale(-1, 1);
        switch (rotationDegrees) {
          case 90:
            canvas.translate(-imageDisplaySize.width, imageDisplaySize.height);
            canvas.rotate(degToRadian(270));
          case 180:
            canvas.translate(0, imageDisplaySize.height);
            canvas.rotate(degToRadian(180));
          case 270:
            canvas.rotate(degToRadian(90));
        }
      } else {
        switch (rotationDegrees) {
          case 90:
            canvas.translate(imageDisplaySize.width, 0);
            cropDx = -displayRegion.top.toDouble();
            cropDy = displayRegion.left.toDouble();
          case 180:
            canvas.translate(imageDisplaySize.width, imageDisplaySize.height);
          case 270:
            canvas.translate(0, imageDisplaySize.height);
        }
        if (rotationDegrees != 0) {
          canvas.rotate(degToRadian(rotationDegrees.toDouble()));
        }
      }
    }

    if (needCrop) {
      canvas.translate(cropDx, cropDy);
    }
    canvas.drawImage(image, Offset.zero, Paint());
    final picture = recorder.endRecording();
    final renderSize = Size(
      displayRegion.width.toDouble(),
      displayRegion.height.toDouble(),
    );
    image = await picture.toImage(renderSize.width.round(), renderSize.height.round());
    picture.dispose();
  }

  // bytes should be compressed to be decodable on the platform side
  final imageData = await image.toByteData(format: ui.ImageByteFormat.png);
  image.dispose();
  return imageData?.buffer.asUint8List();
}

/// The name of a downloaded lock-screen style, when the phone reports one.
///
/// BBK phones report it as a path such as
/// `/data/bbkcore/unlock/Romantic promise.zip`; a bare id or an empty value is
/// not a style the owner can switch off, so it returns null.
String? _lockStyleName(String theme) {
  if (!theme.contains('/')) return null;
  final name = theme.split('/').last;
  final withoutExtension = name.endsWith('.zip') ? name.substring(0, name.length - 4) : name;
  final trimmed = withoutExtension.trim();
  return trimmed.isEmpty ? null : trimmed;
}
