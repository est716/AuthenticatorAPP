import 'package:authenticator/features/home.dart';
import 'package:authenticator/l10n/app_localizations.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

void main() {
  const channel = MethodChannel('io.github.est716.authenticator/platform');
  final calls = <MethodCall>[];
  Future<void> open(
    WidgetTester tester, {
    bool hidden = false,
    bool empty = false,
  }) async {
    calls.clear();
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(channel, (
      call,
    ) async {
      calls.add(call);
      if (call.method == 'getOtpSnapshot') {
        return {
          'sort': 'custom',
          'hidden': hidden,
          'items': [
            if (!empty)
              {
                'id': '1',
                'issuer': 'Example',
                'accountName': 'Demo',
                'createdAt': 10,
                'code': '012345',
                'period': 30,
                'validUntil':
                    DateTime.now().millisecondsSinceEpoch ~/ 1000 + 20,
              },
          ],
        };
      }
      if (call.method == 'copyOtp') return true;
      return null;
    });
    await tester.pumpWidget(
      const MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: HomeScreen(),
      ),
    );
    await tester.pumpAndSettle();
  }

  testWidgets('Empty state opens native entry and scanner', (tester) async {
    await open(tester, empty: true);
    await tester.tap(find.text('Enter manually'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Scan QR code'));
    await tester.pumpAndSettle();
    expect(
      calls.map((c) => c.method),
      containsAllInOrder(['openManualEntry', 'openAccountScanner']),
    );
  });

  testWidgets('Hidden code needs two taps to copy and warns on expiration', (
    tester,
  ) async {
    await open(tester, hidden: true);
    expect(find.text('012 345'), findsNothing);
    await tester.tap(find.text('Demo'));
    await tester.pumpAndSettle();
    expect(find.text('012 345'), findsOneWidget);
    expect(calls.where((c) => c.method == 'copyOtp'), isEmpty);
    await tester.tap(find.text('Demo'));
    await tester.pumpAndSettle();
    expect(calls.singleWhere((c) => c.method == 'copyOtp').arguments, {
      'id': '1',
    });
    expect(find.text('Code copied, expires soon'), findsOneWidget);
  });

  testWidgets('Cancel deletion restores the account', (tester) async {
    await open(tester);
    await tester.drag(find.text('Demo'), const Offset(-600, 0));
    await tester.pumpAndSettle();
    expect(find.text('Delete account?'), findsOneWidget);
    await tester.tap(find.text('Cancel'));
    await tester.pumpAndSettle();
    expect(find.text('012 345'), findsOneWidget);
    expect(calls.where((c) => c.method == 'deleteAccount'), isEmpty);
  });

  testWidgets('Only account labels are editable', (tester) async {
    await open(tester);
    await tester.longPress(find.text('Demo'));
    await tester.pumpAndSettle();
    expect(find.byType(TextFormField), findsNWidgets(2));
    await tester.enterText(find.byType(TextFormField).first, 'Updated');
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(calls.singleWhere((c) => c.method == 'updateAccount').arguments, {
      'id': '1',
      'issuer': 'Updated',
      'accountName': 'Demo',
    });
  });

  testWidgets('Background discards revealed codes', (tester) async {
    await open(tester, hidden: true);
    await tester.tap(find.text('Demo'));
    await tester.pump();
    expect(find.text('012 345'), findsOneWidget);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
    await tester.pump();
    expect(find.text('012 345'), findsNothing);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await tester.pumpAndSettle();
    expect(find.text('Demo'), findsOneWidget);
    expect(find.text('012 345'), findsNothing);
  });

  testWidgets('Custom order submits only IDs on Done', (tester) async {
    await open(tester);
    await tester.tap(find.byIcon(Icons.sort));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Custom order'));
    await tester.pumpAndSettle();
    expect(find.byIcon(Icons.drag_handle), findsOneWidget);
    await tester.tap(find.text('Done'));
    await tester.pumpAndSettle();
    expect(calls.singleWhere((c) => c.method == 'reorderAccounts').arguments, {
      'ids': ['1'],
    });
  });

  testWidgets('Delete requires explicit confirmation', (tester) async {
    await open(tester);
    await tester.drag(find.text('Demo'), const Offset(-600, 0));
    await tester.pumpAndSettle();
    expect(calls.where((c) => c.method == 'deleteAccount'), isEmpty);
    await tester.tap(find.text('Delete'));
    await tester.pumpAndSettle();
    expect(calls.singleWhere((c) => c.method == 'deleteAccount').arguments, {
      'id': '1',
    });
  });

  testWidgets('Empty home receives accounts but cannot export', (tester) async {
    await open(tester, empty: true);
    await tester.tap(find.byKey(const Key('homeMenu')));
    await tester.pumpAndSettle();
    expect(find.text('Export to another phone'), findsNothing);
    expect(find.text('Import from another phone'), findsNWidgets(2));
    await tester.tapAt(const Offset(10, 10));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Import from another phone'));
    await tester.pumpAndSettle();
    expect(
      find.textContaining('Accounts stay on the old phone'),
      findsOneWidget,
    );
    await tester.tap(find.text('Show first QR code'));
    await tester.pumpAndSettle();
    expect(calls.singleWhere((c) => c.method == 'startTransfer').arguments, {
      'export': false,
    });
    expect(calls.last.method, 'getOtpSnapshot');
  });

  testWidgets('Export starts only after confirmation', (tester) async {
    await open(tester);
    for (final confirm in [false, true]) {
      await tester.tap(find.byKey(const Key('homeMenu')));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Export to another phone'));
      await tester.pumpAndSettle();
      expect(calls.where((c) => c.method == 'startTransfer'), isEmpty);
      await tester.tap(find.text(confirm ? 'Scan first QR code' : 'Cancel'));
      await tester.pumpAndSettle();
    }
    expect(calls.singleWhere((c) => c.method == 'startTransfer').arguments, {
      'export': true,
    });
  });
}
