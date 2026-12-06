import 'package:flutter/material.dart';

import 'api_client.dart';
import 'bank_category_panel.dart' show BankNeedBar, bankMonthKey;
import 'bank_insights.dart';

List<Map<String, dynamic>> _list(dynamic value) => (value as List? ?? const [])
    .map((row) => Map<String, dynamic>.from(row as Map))
    .toList();
String _euro(dynamic value) =>
    bankMoneyCents(bankCents(value)).replaceFirst(RegExp(r',\d\d$'), '');

/// De maandmails die klaarstaan. Versturen bestaat nog niet: dit is alleen de outbox.
class BankOutboxPanel extends StatefulWidget {
  const BankOutboxPanel({super.key, required this.api, this.now});
  final ApiClient api;
  final DateTime? now;

  @override
  State<BankOutboxPanel> createState() => _BankOutboxPanelState();
}

class _BankOutboxPanelState extends State<BankOutboxPanel> {
  Map<String, dynamic>? _outbox;
  String? _error, _selected;
  bool _loading = true, _busy = false;
  late String _month;

  @override
  void initState() {
    super.initState();
    final now = widget.now ?? DateTime.now();
    _month = bankMonthKey(DateTime(now.year, now.month - 1));
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final data = await widget.api.getJson('/api/v1/banking/outbox');
      if (mounted) setState(() => _outbox = data);
    } catch (_) {
      if (mounted) {
        setState(() => _error = 'De outbox laden is niet gelukt.');
      }
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _generate() async {
    setState(() => _busy = true);
    try {
      final mail = await widget.api.postJson(
        '/api/v1/banking/outbox?month=$_month',
      );
      _selected = mail['id'] as String?;
      await _load();
    } catch (_) {
      if (mounted) {
        ScaffoldMessenger.maybeOf(context)?.showSnackBar(
          const SnackBar(content: Text('De mail maken is niet gelukt.')),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Color get _muted => Theme.of(context).colorScheme.onSurfaceVariant;

  Widget _card(Widget child) => Container(
    padding: const EdgeInsets.all(16),
    decoration: BoxDecoration(
      color: Theme.of(context).colorScheme.surface,
      border: Border.all(color: Theme.of(context).colorScheme.outlineVariant),
      borderRadius: BorderRadius.circular(16),
    ),
    child: Material(color: Colors.transparent, child: child),
  );

  Widget _mail(Map<String, dynamic> mail) {
    final spent = bankCents(mail['spent']);
    final budget = mail['budget'] == null ? null : bankCents(mail['budget']);
    final over = budget != null && spent > budget;
    Widget figure(String label, String value, {Color? color}) => Expanded(
      child: Container(
        padding: const EdgeInsets.all(12),
        decoration: BoxDecoration(
          color: color ?? Theme.of(context).colorScheme.surfaceContainerHighest,
          borderRadius: BorderRadius.circular(8),
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(label, style: TextStyle(color: _muted, fontSize: 12)),
            Text(value, style: Theme.of(context).textTheme.titleLarge),
          ],
        ),
      ),
    );
    final needs = Map<String, dynamic>.from(mail['needs'] as Map? ?? {});
    return _card(
      Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          SelectableText(
            'Onderwerp: ${mail['subject']}',
            style: const TextStyle(fontWeight: FontWeight.w600),
          ),
          Text(
            'Aan: ${(mail['recipients'] as List? ?? const []).join(', ')} · staat klaar, niet verstuurd',
            style: TextStyle(color: _muted, fontSize: 12),
          ),
          const Divider(height: 28),
          Row(
            children: [
              figure('Uitgegeven', _euro(mail['spent'])),
              const SizedBox(width: 8),
              figure('Budget', budget == null ? '—' : _euro(mail['budget'])),
              const SizedBox(width: 8),
              figure(
                'Verschil',
                budget == null
                    ? '—'
                    : '${over ? '+ ' : ''}${_euro((spent - budget) / 100)}',
                color: over ? const Color(0xFFFFE9CC) : null,
              ),
            ],
          ),
          const SizedBox(height: 16),
          BankNeedBar(needs, height: 14),
          const SizedBox(height: 6),
          Text(
            'noodzakelijk ${_euro(needs['NECESSARY'])} · tussenin ${_euro(needs['MIDDLE'])} · luxe ${_euro(needs['LUXURY'])} · zonder label ${_euro(needs['NONE'])}',
            style: TextStyle(color: _muted, fontSize: 12),
          ),
          const SizedBox(height: 16),
          for (final category in _list(mail['categories']))
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 4),
              child: Row(
                children: [
                  Expanded(child: Text('${category['label']}')),
                  SizedBox(
                    width: 90,
                    child: Text(
                      _euro(category['spent']),
                      textAlign: TextAlign.right,
                    ),
                  ),
                  SizedBox(
                    width: 110,
                    child: Text(
                      category['budget'] == null
                          ? ''
                          : 'budget ${_euro(category['budget'])}',
                      textAlign: TextAlign.right,
                      style: TextStyle(color: _muted),
                    ),
                  ),
                ],
              ),
            ),
          if ((mail['highlights'] as List? ?? const []).isNotEmpty) ...[
            const SizedBox(height: 16),
            const Text(
              'Viel op',
              style: TextStyle(fontWeight: FontWeight.w600),
            ),
            for (final line in mail['highlights'] as List) Text('• $line'),
          ],
          if ('${mail['outlook'] ?? ''}'.isNotEmpty) ...[
            const SizedBox(height: 16),
            Container(
              padding: const EdgeInsets.all(12),
              decoration: BoxDecoration(
                color: Theme.of(context).colorScheme.surfaceContainerHighest,
                borderRadius: BorderRadius.circular(8),
              ),
              child: Text('Vooruitblik: ${mail['outlook']}'),
            ),
          ],
          if ((mail['reviewCount'] as num? ?? 0) > 0) ...[
            const SizedBox(height: 12),
            Text('${mail['reviewCount']} boekingen zijn nog niet ingedeeld.'),
          ],
          ExpansionTile(
            tilePadding: EdgeInsets.zero,
            title: const Text('Als platte tekst'),
            children: [
              Align(
                alignment: Alignment.centerLeft,
                child: SelectableText('${mail['text']}'),
              ),
            ],
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    if (_outbox == null) {
      return _loading
          ? const Padding(
              padding: EdgeInsets.all(32),
              child: Center(child: CircularProgressIndicator()),
            )
          : Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(_error ?? 'Geen outbox beschikbaar.'),
                TextButton(
                  onPressed: _load,
                  child: const Text('Opnieuw proberen'),
                ),
              ],
            );
    }
    final mails = _list(_outbox!['mails']);
    final shown =
        mails.where((m) => m['id'] == _selected).firstOrNull ??
        mails.firstOrNull;
    final now = widget.now ?? DateTime.now();
    final months = [
      for (var i = 1; i <= 12; i++)
        bankMonthKey(DateTime(now.year, now.month - i)),
    ];
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text('Maandmail', style: Theme.of(context).textTheme.titleLarge),
        Text(
          'Op de 2e van elke maand komt hier de mail over de vorige maand te staan, voor ${(_outbox!['recipients'] as List? ?? const []).join(' en ')}. Echt versturen is nog niet aangesloten: de mails blijven in deze outbox.',
          style: TextStyle(color: _muted),
        ),
        const SizedBox(height: 12),
        Wrap(
          spacing: 12,
          runSpacing: 8,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            DropdownButton<String>(
              value: _month,
              items: [
                for (final month in months)
                  DropdownMenuItem(value: month, child: Text(month)),
              ],
              onChanged: (value) => setState(() => _month = value!),
            ),
            FilledButton.tonalIcon(
              onPressed: _busy ? null : _generate,
              icon: _busy
                  ? const SizedBox(
                      width: 16,
                      height: 16,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Icon(Icons.outbox_outlined),
              label: const Text('Maak mail voor deze maand'),
            ),
          ],
        ),
        const SizedBox(height: 12),
        if (mails.isEmpty)
          const Text('Er staan nog geen mails in de outbox.')
        else ...[
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              for (final mail in mails)
                ChoiceChip(
                  label: Text('${mail['month']}'),
                  selected: mail['id'] == shown?['id'],
                  onSelected: (_) =>
                      setState(() => _selected = mail['id'] as String?),
                ),
            ],
          ),
          const SizedBox(height: 12),
          Align(
            alignment: Alignment.topLeft,
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 680),
              child: _mail(shown!),
            ),
          ),
        ],
      ],
    );
  }
}
