import 'package:flutter/services.dart';

const accounts = AccountsApi();
const _channel = MethodChannel('io.github.est716.authenticator/platform');

class OtpItem {
  OtpItem._(Map<Object?, Object?> row)
    : id = row['id'] as String,
      issuer = row['issuer'] as String,
      accountName = row['accountName'] as String,
      code = row['code'] as String,
      validUntil = row['validUntil'] as int,
      period = row['period'] as int,
      createdAt = row['createdAt'] as int {
    if (id.isEmpty ||
        issuer.isEmpty ||
        accountName.isEmpty ||
        !RegExp(r'^(?:[0-9]{6}|[0-9]{8})$').hasMatch(code) ||
        !const {30, 60}.contains(period) ||
        validUntil <= 0) {
      throw const FormatException();
    }
  }
  final String id, issuer, accountName, code;
  final int validUntil, period, createdAt;
}

class HomeData {
  const HomeData(this.items, this.sort, this.hidden);
  final List<OtpItem> items;
  final String sort;
  final bool hidden;
}

class AccountsApi {
  const AccountsApi();
  Future<void> transfer(bool export) =>
      _channel.invokeMethod<void>("startTransfer", {"export": export});

  Future<HomeData> load() async {
    final result = await _channel
        .invokeMapMethod<String, Object?>('getOtpSnapshot')
        .timeout(const Duration(seconds: 10));
    if (result == null) throw const FormatException();
    final sort = result['sort'] as String;
    final rows = result['items'] as List;
    if (!const {'custom', 'az', 'za', 'newest', 'oldest'}.contains(sort) ||
        rows.length > 10) {
      throw const FormatException();
    }
    final items = rows
        .map((row) => OtpItem._(row as Map<Object?, Object?>))
        .toList();
    if (items.map((e) => e.id).toSet().length != items.length) {
      throw const FormatException();
    }
    return HomeData(items, sort, result['hidden'] as bool);
  }

  Future<void> add(bool manual) => _channel.invokeMethod<void>(
    manual ? 'openManualEntry' : 'openAccountScanner',
  );
  Future<void> rename(String id, String issuer, String accountName) =>
      _channel.invokeMethod<void>('updateAccount', {
        'id': id,
        'issuer': issuer,
        'accountName': accountName,
      });
  Future<void> delete(String id) =>
      _channel.invokeMethod<void>('deleteAccount', {'id': id});
  Future<void> reorder(List<String> ids) =>
      _channel.invokeMethod<void>('reorderAccounts', {'ids': ids});
  Future<void> preferences(String sort, bool hidden) => _channel
      .invokeMethod<void>('setPreferences', {'sort': sort, 'hidden': hidden});
  Future<bool> copy(String id) async =>
      (await _channel.invokeMethod<bool>('copyOtp', {'id': id}))!;
}
