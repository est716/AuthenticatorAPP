import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../l10n/app_localizations.dart';
import '../platform/accounts.dart';
import '../platform/status_dialog.dart';

class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key, this.onSecurity, this.onLock});
  final VoidCallback? onSecurity;
  final VoidCallback? onLock;

  @override
  State<HomeScreen> createState() => _HomeState();
}

class _HomeState extends State<HomeScreen> with WidgetsBindingObserver {
  HomeData? data;
  bool active = true, failed = false, busy = false;
  int generation = 0;
  final revealed = <String, int>{};
  List<String>? order;
  Timer? timer;
  AppLocalizations get strings => AppLocalizations.of(context);
  int get now => DateTime.now().millisecondsSinceEpoch ~/ 1000;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    refresh();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    timer?.cancel();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    active = state == AppLifecycleState.resumed;
    if (active) {
      refresh();
    } else {
      timer?.cancel();
      generation++;
      revealed.clear();
      setState(() => data = null);
    }
  }

  Future<void> refresh() async {
    if (!mounted || !active) return;
    timer?.cancel();
    final token = ++generation;
    try {
      final next = await accounts.load();
      if (!mounted || token != generation) return;
      revealed.removeWhere(
        (id, until) =>
            !next.hidden ||
            !next.items.any(
              (item) => item.id == id && item.validUntil == until,
            ),
      );
      setState(() {
        data = next;
        failed = false;
      });
      if (next.items.isNotEmpty) tick();
    } catch (_) {
      if (!mounted || token != generation) return;
      setState(() {
        failed = true;
        data = null;
        order = null;
        revealed.clear();
      });
    }
  }

  void tick() {
    final time = DateTime.now().millisecondsSinceEpoch;
    timer = Timer(Duration(milliseconds: 1000 - time % 1000), () {
      setState(() {});
      if (data!.items.any((item) => !valid(item))) {
        refresh();
      } else {
        tick();
      }
    });
  }

  bool valid(OtpItem item) {
    final left = item.validUntil - now;
    return left > 0 && left <= item.period;
  }

  void notify(String message) {
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  Future<void> run(Future<void> Function() action) async {
    if (busy) return;
    busy = true;
    try {
      await action();
      await refresh();
    } catch (_) {
      if (mounted) notify(strings.failure);
    } finally {
      busy = false;
    }
  }

  Future<void> edit(OtpItem item, {bool remove = false}) async {
    final s = strings;
    var issuer = item.issuer;
    var name = item.accountName;
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => StatefulBuilder(
        builder: (context, update) => AlertDialog(
          scrollable: true,
          title: Text(remove ? s.removeTitle : s.rename),
          content: remove
              ? Text('$issuer\n$name\n\n${s.removeBody}')
              : Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    TextFormField(
                      initialValue: issuer,
                      decoration: InputDecoration(labelText: s.issuer),
                      onChanged: (v) => update(() => issuer = v.trim()),
                    ),
                    TextFormField(
                      initialValue: name,
                      decoration: InputDecoration(labelText: s.accountName),
                      onChanged: (v) => update(() => name = v.trim()),
                    ),
                  ],
                ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(context, false),
              child: Text(s.cancel),
            ),
            FilledButton(
              style: remove
                  ? FilledButton.styleFrom(
                      backgroundColor: Theme.of(context).colorScheme.error,
                    )
                  : null,
              onPressed: issuer.isEmpty || name.isEmpty
                  ? null
                  : () => Navigator.pop(context, true),
              child: Text(remove ? s.remove : s.save),
            ),
          ],
        ),
      ),
    );
    if (mounted && confirmed == true) {
      await run(
        () => remove
            ? accounts.delete(item.id)
            : accounts.rename(item.id, issuer, name),
      );
    }
  }

  Future<void> transfer({required bool exporting}) async {
    final s = strings;
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        scrollable: true,
        title: Text(exporting ? s.exportAccounts : s.transfer),
        content: Text(s.transferSteps),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: Text(s.cancel),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: Text(exporting ? s.sendAccounts : s.receiveAccounts),
          ),
        ],
      ),
    );
    if (mounted && active && confirmed == true) {
      await run(() => accounts.transfer(exporting));
    }
  }

  Widget choices({bool sheet = false}) {
    final s = strings;
    void add(bool manual) {
      if (sheet) Navigator.pop(context);
      run(() => accounts.add(manual));
    }

    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        FilledButton.icon(
          onPressed: () => add(false),
          icon: const Icon(Icons.qr_code_scanner),
          label: Text(s.scan),
        ),
        OutlinedButton.icon(
          onPressed: () => add(true),
          icon: const Icon(Icons.keyboard),
          label: Text(s.manual),
        ),
        TextButton(
          onPressed: () {
            if (sheet) Navigator.pop(context);
            transfer(exporting: false);
          },
          child: Text(s.transfer),
        ),
      ],
    );
  }

  Widget empty() => Center(
    child: SingleChildScrollView(
      padding: const EdgeInsets.all(28),
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 400),
        child: Column(
          children: [
            Icon(
              Icons.shield_rounded,
              size: 80,
              color: Theme.of(context).colorScheme.primary,
            ),
            const SizedBox(height: 20),
            Text(
              strings.emptyTitle,
              style: Theme.of(context).textTheme.headlineSmall,
              textAlign: TextAlign.center,
            ),
            const SizedBox(height: 10),
            Text(strings.emptyBody, textAlign: TextAlign.center),
            const SizedBox(height: 28),
            choices(),
          ],
        ),
      ),
    ),
  );

  List<OtpItem> sorted(HomeData model) {
    final items = model.items.toList();
    final draft = order;
    if (draft != null) {
      items.sort((a, b) => draft.indexOf(a.id).compareTo(draft.indexOf(b.id)));
    } else if (model.sort != 'custom') {
      final byName = model.sort == 'az' || model.sort == 'za';
      final sign = model.sort == 'za' || model.sort == 'newest' ? -1 : 1;
      items.sort(
        (a, b) =>
            sign *
            (byName
                ? a.issuer.toLowerCase().compareTo(b.issuer.toLowerCase())
                : a.createdAt.compareTo(b.createdAt)),
      );
    }
    return items;
  }

  @override
  Widget build(BuildContext context) {
    final s = strings;
    final model = data;
    final editing = order != null;
    final populated = model != null && model.items.isNotEmpty;
    return Scaffold(
      appBar: AppBar(
        title: Text(editing ? s.custom : s.appTitle),
        actions: [
          if (editing && model != null)
            TextButton(
              onPressed: () => run(() async {
                await accounts.reorder(order!);
                if (mounted) setState(() => order = null);
              }),
              child: Text(s.done),
            )
          else if (model != null) ...[
            if (populated)
              PopupMenuButton<String>(
                icon: const Icon(Icons.sort),
                tooltip: s.sort,
                initialValue: model.sort,
                itemBuilder: (_) =>
                    {
                          'az': s.az,
                          'za': s.za,
                          'newest': s.newest,
                          'oldest': s.oldest,
                          'custom': s.custom,
                        }.entries
                        .map(
                          (e) =>
                              PopupMenuItem(value: e.key, child: Text(e.value)),
                        )
                        .toList(),
                onSelected: (sort) {
                  if (sort == 'custom') {
                    setState(
                      () => order = model.items.map((e) => e.id).toList(),
                    );
                  } else {
                    run(() => accounts.preferences(sort, model.hidden));
                  }
                },
              ),
            PopupMenuButton<String>(
              key: const Key('homeMenu'),
              itemBuilder: (_) => [
                if (widget.onLock != null)
                  PopupMenuItem(value: 'lock', child: Text(s.lockNow)),
                if (widget.onSecurity != null)
                  PopupMenuItem(value: 'security', child: Text(s.security)),
                PopupMenuItem(value: 'import', child: Text(s.transfer)),
                if (populated)
                  PopupMenuItem(value: 'export', child: Text(s.exportAccounts)),
                CheckedPopupMenuItem(
                  value: 'hide',
                  checked: model.hidden,
                  child: Text(s.hideCodes),
                ),
                PopupMenuItem(
                  key: const Key('platformStatus'),
                  value: 'status',
                  child: Text(s.platformStatus),
                ),
              ],
              onSelected: (v) {
                if (v == 'import' || v == 'export') {
                  transfer(exporting: v == 'export');
                } else if (v == 'security') {
                  widget.onSecurity?.call();
                } else if (v == 'lock') {
                  widget.onLock?.call();
                } else if (v == 'status') {
                  showDialog<void>(
                    context: context,
                    builder: (_) => const PlatformStatusDialog(),
                  );
                } else {
                  run(() => accounts.preferences(model.sort, !model.hidden));
                }
              },
            ),
          ],
        ],
      ),
      body: SafeArea(
        child: model == null
            ? Center(
                child: failed
                    ? Column(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          Text(s.failure),
                          FilledButton(
                            onPressed: refresh,
                            child: Text(s.retry),
                          ),
                        ],
                      )
                    : const CircularProgressIndicator(),
              )
            : !populated
            ? empty()
            : ReorderableListView(
                padding: const EdgeInsets.fromLTRB(12, 4, 12, 96),
                buildDefaultDragHandles: false,
                // ignore: deprecated_member_use
                onReorder: (from, to) => setState(() {
                  final id = order!.removeAt(from);
                  order!.insert(to > from ? to - 1 : to, id);
                }),
                children: [
                  for (final (index, item) in sorted(model).indexed)
                    card(item, index, model.hidden),
                ],
              ),
      ),
      floatingActionButton: !editing && populated
          ? FloatingActionButton(
              tooltip: s.addAccount,
              onPressed: () => showModalBottomSheet<void>(
                context: context,
                builder: (_) => SafeArea(
                  child: SingleChildScrollView(
                    padding: const EdgeInsets.all(24),
                    child: choices(sheet: true),
                  ),
                ),
              ),
              child: const Icon(Icons.add),
            )
          : null,
    );
  }

  Widget card(OtpItem item, int index, bool hidden) {
    final theme = Theme.of(context);
    final dark = theme.brightness == Brightness.dark;
    final left = item.validUntil - now;
    final color = left <= 5
        ? (dark ? const Color(0xFFFF6B6B) : const Color(0xFFDC2626))
        : (dark ? const Color(0xFF34D399) : const Color(0xFF047857));
    final masked = hidden && revealed[item.id] != item.validUntil;
    final code = masked || !valid(item) ? '•' * item.code.length : item.code;
    final mid = code.length ~/ 2;
    final editing = order != null;
    return Dismissible(
      key: ValueKey(item.id),
      direction: editing ? DismissDirection.none : DismissDirection.endToStart,
      background: Container(
        alignment: Alignment.centerRight,
        padding: const EdgeInsets.all(20),
        color: theme.colorScheme.error,
        child: Icon(
          Icons.delete,
          color: theme.colorScheme.onError,
          semanticLabel: strings.remove,
        ),
      ),
      confirmDismiss: (_) async {
        await edit(item, remove: true);
        return false;
      },
      child: Card.filled(
        color: theme.colorScheme.surface,
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onLongPress: editing ? null : () => edit(item),
          onTap: editing
              ? null
              : () {
                  if (!valid(item)) {
                    refresh();
                    return;
                  }
                  if (masked) {
                    setState(() => revealed[item.id] = item.validUntil);
                  } else {
                    run(() async {
                      final soon = await accounts.copy(item.id);
                      if (mounted) {
                        notify(soon ? strings.expires : strings.copied);
                      }
                    });
                  }
                },
          child: Padding(
            padding: const EdgeInsets.all(16),
            child: Row(
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(item.issuer, style: theme.textTheme.titleMedium),
                      Text(item.accountName, style: theme.textTheme.bodyMedium),
                      const SizedBox(height: 8),
                      Row(
                        children: [
                          Expanded(
                            child: FittedBox(
                              fit: BoxFit.scaleDown,
                              alignment: Alignment.centerLeft,
                              child: Text(
                                '${code.substring(0, mid)} ${code.substring(mid)}',
                                style: theme.textTheme.headlineMedium?.copyWith(
                                  fontFamily: 'monospace',
                                  color: color,
                                  fontWeight: FontWeight.bold,
                                ),
                              ),
                            ),
                          ),
                          Text(
                            strings.seconds(left.clamp(0, item.period)),
                            style: TextStyle(color: color),
                          ),
                        ],
                      ),
                      const SizedBox(height: 8),
                      LinearProgressIndicator(
                        value: valid(item) ? left / item.period : 0,
                        color: color,
                      ),
                    ],
                  ),
                ),
                if (editing)
                  ReorderableDragStartListener(
                    index: index,
                    child: const Padding(
                      padding: EdgeInsets.all(12),
                      child: Icon(Icons.drag_handle),
                    ),
                  ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
