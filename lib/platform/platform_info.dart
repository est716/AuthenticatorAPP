import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

class PlatformInfo {
  const PlatformInfo(this.apiLevel, this.protocolVersion);

  final int apiLevel;
  final int protocolVersion;
}

const _channel = MethodChannel('io.github.est716.authenticator/platform');

final platformInfoProvider = FutureProvider<PlatformInfo>((ref) async {
  final info = await _channel
      .invokeMapMethod<String, Object?>('getPlatformInfo')
      .timeout(const Duration(seconds: 5));
  final api = info?['apiLevel'];
  final protocol = info?['protocolVersion'];
  if (api is! int || api < 30 || protocol is! int || protocol != 1) {
    throw const FormatException('Incompatible Android platform');
  }
  return PlatformInfo(api, protocol);
});
