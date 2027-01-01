import 'package:flutter/services.dart';

const securityChannel = MethodChannel(
  'io.github.est716.authenticator/platform',
);
const delays = [0, 15, 30, 60, 300];

class SecurityStatus {
  SecurityStatus(Map<String, Object?> values)
    : enabled = values['enabled'] as bool,
      locked = values['locked'] as bool,
      secure = values['secure'] as bool,
      rooted = values['rooted'] as bool,
      automatic = values['automatic'] as bool,
      delay = values['delay'] as int {
    if (!delays.contains(delay) || locked && !enabled) {
      throw const FormatException();
    }
  }

  final bool enabled, locked, secure, rooted, automatic;
  final int delay;

  static Future<SecurityStatus> read() async {
    final data = await securityChannel
        .invokeMapMethod<String, Object?>('getSecurityStatus')
        .timeout(const Duration(seconds: 10));
    return SecurityStatus(data!);
  }
}
