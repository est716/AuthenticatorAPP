import 'package:authenticator/features/security_gate.dart';
import 'package:authenticator/l10n/app_localizations.dart';
import 'package:authenticator/platform/security.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

void main() {
  late Map<String, Object> state;
  late List<MethodCall> calls;
  late bool approve;
  setUp(() {
    state = {
      'enabled': true,
      'locked': true,
      'secure': true,
      'delay': 0,
      'rooted': false,
      'automatic': true,
    };
    calls = [];
    approve = false;
  });

  Future<void> start(WidgetTester tester) async {
    final messenger = tester.binding.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(securityChannel, (call) async {
      calls.add(call);
      switch (call.method) {
        case 'getSecurityStatus':
          return state;
        case 'getOtpSnapshot':
          return {'sort': 'az', 'hidden': false, 'items': []};
        case 'authenticate':
          if (approve) {
            state['locked'] = false;
            state['enabled'] = call.arguments['action'] != 'disable';
          }
          return approve;
        case 'lock':
          state['locked'] = true;
        case 'setLockDelay':
          state['delay'] = call.arguments['seconds'];
        default:
          throw PlatformException(code: 'invalid');
      }
      return null;
    });
    addTearDown(
      () => messenger.setMockMethodCallHandler(securityChannel, null),
    );
    await tester.pumpWidget(
      const MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: SecurityGate(),
      ),
    );
    await tester.pumpAndSettle();
  }

  Future<void> tap(WidgetTester tester, String label) async {
    await tester.tap(find.text(label));
    await tester.pumpAndSettle();
  }

  Future<void> settings(WidgetTester tester) async {
    await tester.tap(find.byKey(const Key('homeMenu')));
    await tester.pumpAndSettle();
    await tap(tester, 'App security');
  }

  testWidgets('Cancellation keeps account reads blocked until approval', (
    tester,
  ) async {
    await start(tester);
    await tap(tester, 'Unlock');
    expect(find.text('Unlock'), findsOneWidget);
    expect(calls.where((c) => c.method == 'getOtpSnapshot'), isEmpty);
    approve = true;
    await tap(tester, 'Unlock');
    expect(find.text('Enter manually'), findsOneWidget);
    await tester.tap(find.byKey(const Key('homeMenu')));
    await tester.pumpAndSettle();
    await tap(tester, 'Lock now');
    expect(find.text('Unlock'), findsOneWidget);
  });

  testWidgets('Both protection changes require native authentication', (
    tester,
  ) async {
    state['locked'] = false;
    state['enabled'] = false;
    approve = true;
    await start(tester);
    await settings(tester);
    await tap(tester, 'App lock');
    await tap(tester, '30s');
    expect(state['delay'], 30);
    await tap(tester, 'App lock');
    expect(
      calls
          .where((c) => c.method == 'authenticate')
          .map((c) => c.arguments['action']),
      ['enable', 'disable'],
    );
    expect(state['enabled'], false);
  });

  testWidgets('Insecure device still supports OTP but not app lock', (
    tester,
  ) async {
    state.addAll({'locked': false, 'enabled': false, 'secure': false});
    await start(tester);
    await settings(tester);
    expect(
      tester.widget<SwitchListTile>(find.byType(SwitchListTile)).onChanged,
      isNull,
    );
  });

  testWidgets('Resuming rechecks lock before showing accounts', (tester) async {
    state['locked'] = false;
    await start(tester);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
    await tester.pump();
    expect(find.text('Enter manually'), findsNothing);
    state['locked'] = true;
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await tester.pumpAndSettle();
    expect(find.text('Unlock'), findsOneWidget);
    expect(calls.where((c) => c.method == 'getOtpSnapshot'), hasLength(1));
  });

  testWidgets('Warnings dismiss independently without blocking access', (
    tester,
  ) async {
    state.addAll({'locked': false, 'rooted': true, 'automatic': false});
    await start(tester);
    expect(find.textContaining('rooted'), findsOneWidget);
    await tester.tap(find.byIcon(Icons.close));
    await tester.pumpAndSettle();
    expect(find.textContaining('Automatic time'), findsOneWidget);
    await tester.tap(find.byIcon(Icons.close));
    await tester.pumpAndSettle();
    expect(find.text('Enter manually'), findsOneWidget);
  });

  testWidgets('Invalid native response fails closed', (tester) async {
    state.remove('locked');
    await start(tester);
    expect(find.text('Retry'), findsOneWidget);
    expect(calls.where((c) => c.method == 'getOtpSnapshot'), isEmpty);
  });
}
