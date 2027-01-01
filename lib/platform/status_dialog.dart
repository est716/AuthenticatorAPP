import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../l10n/app_localizations.dart';
import 'platform_info.dart';

class PlatformStatusDialog extends ConsumerWidget {
  const PlatformStatusDialog({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final info = ref.watch(platformInfoProvider).requireValue;
    final strings = AppLocalizations.of(context);
    return AlertDialog(
      title: Text(strings.ready),
      content: Text(
        strings.platformDetails(info.apiLevel, info.protocolVersion),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(context),
          child: Text(MaterialLocalizations.of(context).closeButtonLabel),
        ),
      ],
    );
  }
}
