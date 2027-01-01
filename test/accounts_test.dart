import 'package:authenticator/platform/accounts.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('io.github.est716.authenticator/platform');
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  final item = {
    'id': 'test',
    'issuer': 'Example',
    'accountName': 'sample',
    'code': '01234567',
    'period': 60,
    'validUntil': 120,
    'createdAt': 0,
  };

  tearDown(() => messenger.setMockMethodCallHandler(channel, null));

  test('Preserves eight digits and display preferences', () async {
    messenger.setMockMethodCallHandler(channel, (call) async {
      expect(call.method, 'getOtpSnapshot');
      expect(call.arguments, isNull);
      return {
        'items': [item],
        'sort': 'za',
        'hidden': true,
      };
    });
    final data = await accounts.load();
    expect(data.items.single.code, '01234567');
    expect(data.items.single.period, 60);
    expect(data.hidden, isTrue);
    expect(data.sort, 'za');
  });

  test('Rejects ambiguous IDs and invalid snapshots', () async {
    for (final rows in [
      [item, item],
      [
        {...item, 'period': 15},
      ],
      [
        {...item, 'code': 'invalid'},
      ],
      List.generate(11, (i) => {...item, 'id': 'test$i'}),
    ]) {
      messenger.setMockMethodCallHandler(
        channel,
        (_) async => {'items': rows, 'sort': 'az', 'hidden': false},
      );
      await expectLater(accounts.load(), throwsFormatException);
    }
  });

  test('Only display preferences cross the settings channel', () async {
    messenger.setMockMethodCallHandler(channel, (call) async {
      expect(call.method, 'setPreferences');
      expect(call.arguments, {'sort': 'oldest', 'hidden': true});
      return null;
    });
    await accounts.preferences('oldest', true);
  });
}
