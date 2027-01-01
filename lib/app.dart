import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'core/theme/app_theme.dart';
import 'features/security_gate.dart';
import 'l10n/app_localizations.dart';
import 'platform/platform_info.dart';

class AuthenticatorApp extends ConsumerWidget {
  const AuthenticatorApp({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    return MaterialApp(
      debugShowCheckedModeBanner: false,
      onGenerateTitle: (context) => AppLocalizations.of(context).appTitle,
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: const [
        Locale('en'),
        Locale.fromSubtags(
          languageCode: 'zh',
          scriptCode: 'Hant',
          countryCode: 'TW',
        ),
      ],
      theme: appTheme(Brightness.light),
      darkTheme: appTheme(Brightness.dark),
      home: const _StartupScreen(),
    );
  }
}

class _StartupScreen extends ConsumerWidget {
  const _StartupScreen();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = AppLocalizations.of(context);
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final platform = ref.watch(platformInfoProvider);

    if (platform.hasValue && !platform.hasError) return const SecurityGate();
    return Scaffold(
      body: SafeArea(
        child: Center(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(Icons.shield_rounded, color: colors.primary, size: 64),
              const SizedBox(height: 24),
              if (platform.hasError) ...[
                Text(strings.unavailable),
                FilledButton.icon(
                  onPressed: () => ref.invalidate(platformInfoProvider),
                  icon: const Icon(Icons.refresh),
                  label: Text(strings.retry),
                ),
              ] else
                CircularProgressIndicator(semanticsLabel: strings.connecting),
            ],
          ),
        ),
      ),
    );
  }
}
