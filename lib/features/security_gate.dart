import 'package:material_ui/material_ui.dart';
import '../l10n/app_localizations.dart';
import '../platform/security.dart';
import 'home.dart';

class SecurityGate extends StatefulWidget {
  const SecurityGate({super.key});

  @override
  State<SecurityGate> createState() => _SecurityGateState();
}

class _SecurityGateState extends State<SecurityGate>
    with WidgetsBindingObserver {
  SecurityStatus? status;
  bool settings = false, busy = false, failed = false, authFailed = false;
  bool active = true, dismissedRoot = false, dismissedTime = false;
  int generation = 0;
  AppLocalizations get s => AppLocalizations.of(context);

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    securityChannel.setMethodCallHandler((call) async {
      if (call.method == 'securityChanged' && mounted) {
        protect();
        await refresh();
      }
    });
    refresh();
  }

  @override
  void dispose() {
    securityChannel.setMethodCallHandler(null);
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  void protect() {
    generation++;
    Navigator.of(context).popUntil((route) => route.isFirst);
    ScaffoldMessenger.of(context).clearSnackBars();
    setState(() => status = null);
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    active = state == AppLifecycleState.resumed;
    if (active) {
      refresh();
    } else {
      protect();
    }
  }

  Future<void> refresh() async {
    if (!mounted || !active || busy) return;
    final token = ++generation;
    try {
      final next = await SecurityStatus.read();
      if (!mounted || token != generation) return;
      setState(() {
        status = next;
        failed = false;
        if (next.locked) settings = false;
      });
    } catch (_) {
      if (mounted && token == generation) {
        setState(() {
          status = null;
          failed = true;
        });
      }
    }
  }

  Future<void> perform(String method, [Map<String, Object>? args]) async {
    if (busy || !active) return;
    busy = true;
    authFailed = false;
    protect();
    try {
      final result = await securityChannel.invokeMethod<Object?>(method, args);
      authFailed = method == 'authenticate' && result != true;
    } catch (_) {
      authFailed = true;
    } finally {
      busy = false;
      await refresh();
    }
  }

  Widget message(
    IconData icon,
    String title,
    String label,
    VoidCallback action,
  ) => Scaffold(
    body: SafeArea(
      child: Center(
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(32),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(
                icon,
                size: 64,
                color: Theme.of(context).colorScheme.primary,
              ),
              const SizedBox(height: 20),
              Text(
                title,
                textAlign: TextAlign.center,
                style: Theme.of(context).textTheme.headlineSmall,
              ),
              if (authFailed)
                Padding(
                  padding: const EdgeInsets.only(top: 12),
                  child: Text(s.authFailed, textAlign: TextAlign.center),
                ),
              const SizedBox(height: 24),
              FilledButton(onPressed: action, child: Text(label)),
            ],
          ),
        ),
      ),
    ),
  );

  Widget securitySettings(SecurityStatus info) {
    void close() => setState(() {
      settings = false;
      authFailed = false;
    });
    String delayLabel(int n) => switch (n) {
      0 => s.immediate,
      60 => s.oneMinute,
      300 => s.fiveMinutes,
      _ => s.seconds(n),
    };
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop) close();
      },
      child: Scaffold(
        appBar: AppBar(
          leading: BackButton(onPressed: close),
          title: Text(s.security),
        ),
        body: SafeArea(
          child: ListView(
            padding: const EdgeInsets.all(16),
            children: [
              Card.filled(
                child: SwitchListTile(
                  secondary: const Icon(Icons.lock_outline),
                  title: Text(s.appLock),
                  subtitle: Text(info.secure ? s.lockHelp : s.noCredential),
                  value: info.enabled,
                  onChanged: !info.secure
                      ? null
                      : (value) => perform('authenticate', {
                          'action': value ? 'enable' : 'disable',
                        }),
                ),
              ),
              if (authFailed)
                ListTile(
                  title: Text(
                    s.authFailed,
                    style: TextStyle(
                      color: Theme.of(context).colorScheme.error,
                    ),
                  ),
                ),
              if (!info.enabled)
                ListTile(
                  leading: const Icon(Icons.info_outline),
                  title: Text(s.lockRisk),
                ),
              if (info.enabled) ...[
                ListTile(
                  title: Text(s.lockDelay),
                  subtitle: Text(s.deviceLock),
                ),
                Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 16),
                  child: Wrap(
                    spacing: 8,
                    children: [
                      for (final n in delays)
                        ChoiceChip(
                          label: Text(delayLabel(n)),
                          selected: n == info.delay,
                          onSelected: (_) =>
                              perform('setLockDelay', {'seconds': n}),
                        ),
                    ],
                  ),
                ),
                const SizedBox(height: 16),
                OutlinedButton.icon(
                  onPressed: () => perform('lock'),
                  icon: const Icon(Icons.lock),
                  label: Text(s.lockNow),
                ),
              ],
              const Divider(height: 32),
              ListTile(
                leading: const Icon(Icons.content_paste),
                title: Text(s.clipboardInfo),
              ),
              if (info.rooted)
                ListTile(
                  leading: const Icon(Icons.warning_amber),
                  title: Text(s.rootWarning),
                ),
              if (!info.automatic)
                ListTile(
                  leading: const Icon(Icons.schedule),
                  title: Text(s.timeWarning),
                  subtitle: Text(s.timeSettings),
                  onTap: () => perform('openTimeSettings'),
                ),
            ],
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final info = status;
    if (failed && active && !busy) {
      return message(Icons.error_outline, s.securityError, s.retry, refresh);
    }
    if (info == null || !active || busy) {
      return const Scaffold(body: Center(child: CircularProgressIndicator()));
    }
    if (info.locked) {
      return message(
        Icons.lock_outline,
        s.lockedTitle,
        s.unlock,
        () => perform('authenticate', {'action': 'unlock'}),
      );
    }
    if (settings) return securitySettings(info);
    final root = info.rooted && !dismissedRoot;
    final time = !info.automatic && !dismissedTime;
    return Column(
      children: [
        if (root || time)
          Material(
            color: Theme.of(context).colorScheme.errorContainer,
            child: SafeArea(
              bottom: false,
              child: ListTile(
                leading: const Icon(Icons.warning_amber),
                title: Text(root ? s.rootWarning : s.timeWarning),
                subtitle: root ? null : Text(s.timeSettings),
                onTap: root ? null : () => perform('openTimeSettings'),
                trailing: IconButton(
                  icon: const Icon(Icons.close),
                  tooltip: MaterialLocalizations.of(context).closeButtonTooltip,
                  onPressed: () => setState(() {
                    if (root) {
                      dismissedRoot = true;
                    } else {
                      dismissedTime = true;
                    }
                  }),
                ),
              ),
            ),
          ),
        Expanded(
          child: HomeScreen(
            onSecurity: () => setState(() => settings = true),
            onLock: info.enabled ? () => perform('lock') : null,
          ),
        ),
      ],
    );
  }
}
