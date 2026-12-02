import 'package:flutter/material.dart';
import 'package:url_launcher/url_launcher.dart';

import 'api_client.dart';

/// Verkoopfacturen van alle gebruikers uit de facturatie-app (alleen-lezen). Bewerken, mailen en
/// als betaald markeren gebeurt in de facturatie-app zelf.
class InvoicesScreen extends StatefulWidget {
  const InvoicesScreen({super.key, required this.api});
  final ApiClient api;

  @override
  State<InvoicesScreen> createState() => _InvoicesScreenState();
}

class _InvoicesScreenState extends State<InvoicesScreen> {
  Map<String, dynamic>? _data;
  String? _error;
  var _onlyOpen = false;

  static const _labels = {
    'OPEN': 'Nog niet betaald',
    'OVERDUE': 'Verlopen',
    'LIKELY': 'Waarschijnlijk betaald',
    'PAID': 'Betaald',
    'CREDITED': 'Gecrediteerd',
    'CREDIT': 'Creditfactuur',
  };

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() => _error = null);
    try {
      final data = await widget.api.getJson('/api/v1/facturatie/invoices');
      if (mounted) setState(() => _data = data);
    } catch (e) {
      if (mounted) setState(() => _error = '$e');
    }
  }

  static String _money(dynamic value) {
    final amount = value is num ? value : num.tryParse('$value') ?? 0;
    final parts = amount.abs().toStringAsFixed(2).split('.');
    final whole = parts[0].replaceAllMapped(
      RegExp(r'\B(?=(\d{3})+(?!\d))'),
      (_) => '.',
    );
    return '€ ${amount < 0 ? '-' : ''}$whole,${parts[1]}';
  }

  static String _date(dynamic iso) {
    final text = '${iso ?? ''}';
    return text.length < 10
        ? text
        : '${text.substring(8, 10)}-${text.substring(5, 7)}-${text.substring(0, 4)}';
  }

  static bool _unsettled(Map<String, dynamic> i) =>
      i['status'] == 'OPEN' ||
      i['status'] == 'OVERDUE' ||
      i['status'] == 'LIKELY';

  Color _color(String status) => switch (status) {
    'PAID' => const Color(0xFF1E9E6A),
    'OVERDUE' => const Color(0xFFD03B3B),
    'OPEN' => const Color(0xFFC77700),
    'LIKELY' => const Color(0xFF2F7DD1),
    _ => const Color(0xFF6B7480),
  };

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(
      title: const Text('Facturen'),
      actions: [
        if (_data != null)
          IconButton(
            tooltip: 'Open de facturatie-app',
            icon: const Icon(Icons.open_in_new),
            onPressed: () => launchUrl(
              Uri.parse('${_data!['url']}'),
              mode: LaunchMode.externalApplication,
            ),
          ),
        IconButton(
          tooltip: 'Vernieuwen',
          icon: const Icon(Icons.refresh),
          onPressed: _load,
        ),
      ],
    ),
    body: _error != null
        ? Center(
            child: Padding(
              padding: const EdgeInsets.all(24),
              child: Text(_error!),
            ),
          )
        : _data == null
        ? const Center(child: CircularProgressIndicator())
        : _content(context),
  );

  Widget _content(BuildContext context) {
    final all = (_data!['invoices'] as List).cast<Map<String, dynamic>>();
    final message = _data!['error'] as String?;
    final owners = <String, List<Map<String, dynamic>>>{};
    for (final invoice in all) {
      owners.putIfAbsent('${invoice['company']}', () => []).add(invoice);
    }
    final muted = Theme.of(context).colorScheme.onSurfaceVariant;
    return ListView(
      padding: const EdgeInsets.all(16),
      children: [
        if (message != null)
          Padding(
            padding: const EdgeInsets.only(bottom: 12),
            child: Text(message),
          ),
        if (message == null && all.isEmpty)
          const Text('Er staan nog geen facturen in de facturatie-app.'),
        if (all.isNotEmpty)
          Align(
            alignment: Alignment.centerLeft,
            child: FilterChip(
              label: const Text('Alleen nog niet betaald'),
              selected: _onlyOpen,
              onSelected: (v) => setState(() => _onlyOpen = v),
            ),
          ),
        for (final entry in owners.entries) ...[
          const SizedBox(height: 16),
          Builder(
            builder: (context) {
              final open = entry.value.where(_unsettled).toList();
              final total = open.fold<num>(
                0,
                (s, i) => s + (num.tryParse('${i['totalIncl']}') ?? 0),
              );
              return Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    entry.key,
                    style: const TextStyle(
                      fontSize: 18,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                  Text(
                    open.isEmpty
                        ? '${entry.value.length} facturen, alles betaald'
                        : '${entry.value.length} facturen · ${open.length} nog niet betaald (${_money(total)})',
                    style: TextStyle(color: muted),
                  ),
                ],
              );
            },
          ),
          const SizedBox(height: 8),
          Card(
            child: Column(
              children: [
                for (final invoice in entry.value.where(
                  (i) => !_onlyOpen || _unsettled(i),
                ))
                  ListTile(
                    title: Text(
                      '${invoice['number'] ?? ''} · ${invoice['customer']}',
                    ),
                    subtitle: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          '${_date(invoice['date'])} · ${invoice['description']}',
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                        ),
                        const SizedBox(height: 4),
                        Text(
                          invoice['status'] == 'PAID' &&
                                  invoice['paidOn'] != null
                              ? 'Betaald op ${_date(invoice['paidOn'])}'
                              : '${_labels[invoice['status']] ?? invoice['status']}'
                                    '${invoice['late'] == true ? ' · al twee maanden of langer open' : ''}',
                          style: TextStyle(
                            color: _color('${invoice['status']}'),
                            fontWeight: FontWeight.w600,
                          ),
                        ),
                      ],
                    ),
                    trailing: Text(
                      _money(invoice['totalIncl']),
                      style: const TextStyle(fontWeight: FontWeight.w600),
                    ),
                  ),
              ],
            ),
          ),
        ],
      ],
    );
  }
}
