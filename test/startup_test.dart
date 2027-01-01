import 'dart:async';

import 'package:authenticator/app.dart';
import 'package:authenticator/platform/platform_info.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

const _platform = MethodChannel('io.github.est716.authenticator/platform');
const _supported = {'apiLevel': 35, 'protocolVersion': 1};

Future<void> _start(
  WidgetTester tester, {
  Locale locale = const Locale('en'),
  Brightness brightness = Brightness.light,
  required Object? Function() reply,
}) async {
  final dispatcher = tester.platformDispatcher;
  dispatcher.localesTestValue = [locale];
  dispatcher.platformBrightnessTestValue = brightness;
  addTearDown(dispatcher.clearLocalesTestValue);
  addTearDown(dispatcher.clearPlatformBrightnessTestValue);

  final messenger = tester.binding.defaultBinaryMessenger;
  messenger.setMockMethodCallHandler(_platform, (call) async {
    if (call.method == 'getSecurityStatus') {
      return {
        'enabled': false,
        'locked': false,
        'secure': false,
        'delay': 0,
        'rooted': false,
        'automatic': true,
      };
    }
    if (call.method == 'getOtpSnapshot') {
      return {'items': [], 'sort': 'custom', 'hidden': false};
    }
    expect(call.method, 'getPlatformInfo');
    expect(call.arguments, isNull);
    return reply();
  });
  addTearDown(() => messenger.setMockMethodCallHandler(_platform, null));

  // Widget 測試沒有實際光柵化，由測試驅動首幀完成訊號。
  final frame = Completer<void>();
  await tester.pumpWidget(
    ProviderScope(
      overrides: [firstFrameProvider.overrideWithValue(frame.future)],
      child: const AuthenticatorApp(),
    ),
  );
  await tester.pump(const Duration(seconds: 6));
  expect(find.byType(CircularProgressIndicator), findsOneWidget);
  frame.complete();
  await tester.pumpAndSettle();
  await _openStatus(tester);
}

Future<void> _openStatus(WidgetTester tester) async {
  final menu = find.byKey(const Key('homeMenu'));
  if (menu.evaluate().isEmpty) return;
  await tester.tap(menu);
  await tester.pumpAndSettle();
  await tester.tap(find.byKey(const Key('platformStatus')));
  await tester.pumpAndSettle();
}

void main() {
  testWidgets('Handshake starts after the startup layout', (tester) async {
    await _start(
      tester,
      reply: () {
        expect(tester.getSize(find.byType(Scaffold)).width, greaterThan(0));
        return _supported;
      },
    );
    expect(find.text('Android ready'), findsOneWidget);
  });

  testWidgets('English light theme accepts the minimum Android API', (
    tester,
  ) async {
    await _start(tester, reply: () => {'apiLevel': 30, 'protocolVersion': 1});

    expect(find.text('Authenticator'), findsOneWidget);
    expect(find.text('Android ready'), findsOneWidget);
    expect(find.text('Android API 30 · Protocol 1'), findsOneWidget);
    final theme = Theme.of(tester.element(find.byType(Scaffold)));
    expect(theme.useMaterial3, isTrue);
    expect(theme.brightness, Brightness.light);
  });

  testWidgets('Traditional Chinese and dark theme follow the device', (
    tester,
  ) async {
    await _start(
      tester,
      locale: const Locale('zh', 'TW'),
      brightness: Brightness.dark,
      reply: () => _supported,
    );

    expect(find.text('Android 已就緒'), findsOneWidget);
    expect(find.text('Android API 35 · 協定 1'), findsOneWidget);
    final theme = Theme.of(tester.element(find.byType(Scaffold)));
    expect(theme.brightness, Brightness.dark);
  });

  testWidgets('Unsupported locales fall back to English', (tester) async {
    await _start(tester, locale: const Locale('fr'), reply: () => _supported);
    expect(find.text('Android ready'), findsOneWidget);
  });

  testWidgets('Localized error hides native details and supports retry', (
    tester,
  ) async {
    var attempts = 0;
    await _start(
      tester,
      locale: const Locale('zh', 'TW'),
      reply: () {
        if (++attempts == 1) {
          throw PlatformException(
            code: 'unavailable',
            message: 'native detail',
          );
        }
        return _supported;
      },
    );

    expect(find.text('無法連接 Android'), findsOneWidget);
    expect(find.textContaining('native detail'), findsNothing);
    await tester.tap(find.text('重試'));
    await tester.pumpAndSettle();
    await _openStatus(tester);
    expect(attempts, 2);
    expect(find.text('Android 已就緒'), findsOneWidget);
    expect(find.text('重試'), findsNothing);
  });

  for (final invalid in <String, Object?>{
    'missing response': null,
    'unsupported API': {'apiLevel': 29, 'protocolVersion': 1},
    'unsupported protocol': {'apiLevel': 35, 'protocolVersion': 2},
    'wrong API type': {'apiLevel': '35', 'protocolVersion': 1},
  }.entries) {
    testWidgets('Rejects ${invalid.key}', (tester) async {
      await _start(tester, reply: () => invalid.value);
      expect(find.text('Could not connect to Android'), findsOneWidget);
      expect(find.text('Android ready'), findsNothing);
    });
  }
}
