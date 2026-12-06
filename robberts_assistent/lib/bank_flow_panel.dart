import 'package:flutter/material.dart';

import 'api_client.dart';
import 'bank_category_panel.dart';
import 'bank_insights.dart';

const _monthNames = [
  'januari',
  'februari',
  'maart',
  'april',
  'mei',
  'juni',
  'juli',
  'augustus',
  'september',
  'oktober',
  'november',
  'december',
];

String _monthName(String month) =>
    '${_monthNames[int.parse(month.substring(5, 7)) - 1]} ${month.substring(0, 4)}';
String _money(dynamic value) => bankMoneyCents(bankCents(value));
String _every(int months) => switch (months) {
  12 => 'elk jaar',
  6 => 'elk half jaar',
  3 => 'elk kwartaal',
  _ => 'om de $months maanden',
};

/// Waar het geld van één categorie heen gaat: vast, wisselend, periodiek en los,
/// met een prognose en de wekelijkse samenvatting van de AI.
class BankFlowPanel extends StatefulWidget {
  const BankFlowPanel({super.key, required this.api, required this.category});

  final ApiClient api;
  final String category;

  @override
  State<BankFlowPanel> createState() => _BankFlowPanelState();
}

class _BankFlowPanelState extends State<BankFlowPanel> {
  Map<String, dynamic>? _flow;
  var _loading = true, _busy = false;
  String? _error;

  String get _path => '/api/v1/banking/flow/${widget.category}';

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void didUpdateWidget(BankFlowPanel old) {
    super.didUpdateWidget(old);
    if (old.category != widget.category) _load();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final flow = await widget.api.getJson(_path);
      if (mounted) setState(() => _flow = flow);
    } catch (_) {
      if (mounted) {
        setState(() {
          _flow = null;
          _error = 'Het overzicht kon niet worden geladen.';
        });
      }
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _refresh() async {
    setState(() => _busy = true);
    try {
      final flow = await widget.api.postJson(_path, const {});
      if (mounted) setState(() => _flow = flow);
    } catch (_) {
      if (mounted) {
        ScaffoldMessenger.maybeOf(context)?.showSnackBar(
          const SnackBar(
            content: Text(
              'De AI kon het overzicht niet bijwerken. Probeer het later opnieuw.',
            ),
          ),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Color get _muted => Theme.of(context).colorScheme.onSurfaceVariant;

  List<Map<String, dynamic>> _list(dynamic value) => [
    for (final item in (value as List? ?? const []))
      Map<String, dynamic>.from(item as Map),
  ];

  Widget _card(String title, List<Widget> children, {String? trailing}) =>
      Container(
        margin: const EdgeInsets.only(bottom: 12),
        padding: const EdgeInsets.all(16),
        decoration: BoxDecoration(
          color: Theme.of(context).colorScheme.surface,
          border: Border.all(color: const Color(0xFFD5DADE)),
          borderRadius: BorderRadius.circular(16),
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(
                    title,
                    style: const TextStyle(
                      fontSize: 16,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                ),
                if (trailing != null)
                  Text(
                    trailing,
                    style: const TextStyle(fontWeight: FontWeight.w600),
                  ),
              ],
            ),
            const SizedBox(height: 8),
            ...children,
          ],
        ),
      );

  Widget _line(String name, String detail, String amount) => Padding(
    padding: const EdgeInsets.symmetric(vertical: 5),
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(name),
              if (detail.isNotEmpty)
                Text(detail, style: TextStyle(color: _muted, fontSize: 12)),
            ],
          ),
        ),
        const SizedBox(width: 12),
        Text(amount),
      ],
    ),
  );

  Widget _storyCard(Map<String, dynamic> flow) {
    final story = Map<String, dynamic>.from(flow['story'] as Map? ?? const {});
    final summary = '${story['summary'] ?? ''}';
    final at = '${story['generatedAt'] ?? ''}';
    return _card('In het kort', [
      Text(
        summary.isEmpty
            ? 'Er is nog geen samenvatting. Die wordt elke maandag gemaakt, of nu met de knop hieronder.'
            : summary,
        style: TextStyle(color: summary.isEmpty ? _muted : null, height: 1.4),
      ),
      const SizedBox(height: 8),
      Wrap(
        spacing: 12,
        crossAxisAlignment: WrapCrossAlignment.center,
        children: [
          OutlinedButton.icon(
            onPressed: _busy ? null : _refresh,
            icon: _busy
                ? const SizedBox(
                    width: 16,
                    height: 16,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : const Icon(Icons.refresh),
            label: Text(_busy ? 'Bezig…' : 'Nu bijwerken met AI'),
          ),
          if (at.length >= 10)
            Text(
              'Bijgewerkt op ${at.substring(8, 10)}-${at.substring(5, 7)}-${at.substring(0, 4)} · elke maandag opnieuw',
              style: TextStyle(color: _muted, fontSize: 12),
            ),
        ],
      ),
    ]);
  }

  Widget _compareCard(Map<String, dynamic> flow) {
    final expected = bankCents(flow['forecastPerMonth']);
    Widget cell(String label, dynamic value, {bool compare = true}) {
      if (value == null) return const SizedBox.shrink();
      final diff = expected - bankCents(value);
      return SizedBox(
        width: 190,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(label, style: TextStyle(color: _muted, fontSize: 12)),
            Text(
              _money(value),
              style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w600),
            ),
            if (compare)
              Text(
                diff > 0
                    ? 'verwachting ${bankMoneyCents(diff)} hoger'
                    : 'verwachting ${bankMoneyCents(-diff)} lager',
                style: TextStyle(
                  fontSize: 12,
                  color: diff > 0 ? const Color(0xFF8A4B00) : _muted,
                ),
              ),
          ],
        ),
      );
    }

    return _card('Per maand', [
      Wrap(
        spacing: 16,
        runSpacing: 12,
        children: [
          cell('Afgelopen 12 maanden', flow['perMonth'], compare: false),
          cell(
            'Verwacht komende maanden',
            flow['forecastPerMonth'],
            compare: false,
          ),
          cell('Budget ${flow['budgetYear'] ?? ''}'.trim(), flow['budget']),
          cell('Nibud modaal', flow['referenceModal']),
          cell('Nibud ruim', flow['referenceHigh']),
        ],
      ),
      if ('${flow['referenceNote'] ?? ''}'.isNotEmpty) ...[
        const SizedBox(height: 8),
        Text(
          '${flow['referenceNote']}',
          style: TextStyle(color: _muted, fontSize: 12),
        ),
      ],
    ]);
  }

  Widget _forecastCard(Map<String, dynamic> flow) {
    final months = _list(flow['forecast']);
    final top = months
        .map((m) => bankCents(m['total']))
        .fold<int>(1, (a, b) => b > a ? b : a);
    return _card('Verwachting komende maanden', [
      for (final month in months)
        Padding(
          padding: const EdgeInsets.symmetric(vertical: 4),
          child: Row(
            children: [
              SizedBox(
                width: 120,
                child: Text(_monthName('${month['month']}')),
              ),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    ClipRRect(
                      borderRadius: BorderRadius.circular(4),
                      child: Row(
                        children: [
                          for (final part in [
                            ('fixed', const Color(0xFF25605F)),
                            ('regular', const Color(0xFF9CC7C4)),
                            ('periodic', const Color(0xFFD97A00)),
                            ('loose', const Color(0xFFC4CAD0)),
                          ])
                            if (bankCents(month[part.$1]) > 0)
                              Expanded(
                                flex: bankCents(month[part.$1]),
                                child: Container(height: 12, color: part.$2),
                              ),
                          if (top - bankCents(month['total']) > 0)
                            Expanded(
                              flex: top - bankCents(month['total']),
                              child: const SizedBox(height: 12),
                            ),
                        ],
                      ),
                    ),
                    if ((month['periodicNames'] as List? ?? const [])
                        .isNotEmpty)
                      Text(
                        'met ${(month['periodicNames'] as List).join(', ')}',
                        style: TextStyle(color: _muted, fontSize: 12),
                      ),
                  ],
                ),
              ),
              SizedBox(
                width: 96,
                child: Text(_money(month['total']), textAlign: TextAlign.right),
              ),
            ],
          ),
        ),
      const SizedBox(height: 8),
      Wrap(
        spacing: 14,
        children: [
          for (final legend in [
            ('vast', const Color(0xFF25605F)),
            ('elke maand, wisselend', const Color(0xFF9CC7C4)),
            ('periodiek', const Color(0xFFD97A00)),
            ('los, geschat', const Color(0xFFC4CAD0)),
          ])
            Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                Container(width: 10, height: 10, color: legend.$2),
                const SizedBox(width: 4),
                Text(legend.$1, style: TextStyle(color: _muted, fontSize: 12)),
              ],
            ),
        ],
      ),
    ]);
  }

  @override
  Widget build(BuildContext context) {
    final flow = _flow;
    if (_loading && flow == null) {
      return const Padding(
        padding: EdgeInsets.all(32),
        child: Center(child: CircularProgressIndicator()),
      );
    }
    if (flow == null) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(_error ?? 'Geen gegevens.'),
          TextButton(onPressed: _load, child: const Text('Opnieuw proberen')),
        ],
      );
    }
    final monthly = _list(flow['monthly']);
    final regular = _list(flow['regular']);
    final periodic = _list(flow['periodic']);
    final loose = _list(flow['loose']);
    final tips = _list(
      flow['tips'],
    ).where((t) => t['status'] != 'REJECTED').toList();
    final period =
        '${bankMonthShort('${flow['from']}')} ${'${flow['from']}'.substring(0, 4)} t/m ${bankMonthShort('${flow['to']}')} ${'${flow['to']}'.substring(0, 4)}';
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _storyCard(flow),
        _compareCard(flow),
        if (monthly.isNotEmpty)
          _card('Vast per maand', [
            for (final item in monthly)
              _line('${item['name']}', '', _money(item['perMonth'])),
          ], trailing: '${_money(flow['monthlyTotal'])} per maand'),
        if (regular.isNotEmpty)
          _card(
            'Elke maand, wisselend bedrag',
            [
              for (final item in regular)
                _line(
                  '${item['name']}',
                  '${item['count']} betalingen in 12 maanden',
                  'gem. ${_money(item['perMonth'])}',
                ),
            ],
            trailing: 'gem. ${_money(flow['regularTotal'])} per maand',
          ),
        if (periodic.isNotEmpty)
          _card(
            'Vast per jaar, halfjaar of kwartaal',
            [
              for (final item in periodic)
                _line(
                  '${item['name']}',
                  '${_every((item['everyMonths'] as num).toInt())}, volgende in ${_monthName('${item['nextMonth']}')} · omgerekend ${_money(item['perMonth'])} per maand',
                  _money(item['amount']),
                ),
            ],
            trailing:
                'omgerekend ${_money(flow['periodicPerMonth'])} per maand',
          ),
        _card(
          'Losse betalingen, $period',
          [
            if (loose.isEmpty)
              Text(
                'Geen losse betalingen in deze periode.',
                style: TextStyle(color: _muted),
              ),
            for (final item in loose)
              _line(
                '${item['name']}',
                '${item['count']}× · laatste op ${'${item['last']}'.substring(8, 10)}-${'${item['last']}'.substring(5, 7)}-${'${item['last']}'.substring(0, 4)}',
                _money(item['total']),
              ),
            if (loose.isNotEmpty) ...[
              const Divider(),
              Text(
                '${flow['looseCount']} betalingen, samen ${_money(flow['looseTotal'])}. Gemiddeld ${_money(flow['loosePerMonth'])} per maand; zonder uitschieters ${_money(flow['looseTypical'])}.',
                style: TextStyle(color: _muted, fontSize: 12),
              ),
            ],
          ],
          trailing: loose.isEmpty
              ? null
              : 'gem. ${_money(flow['loosePerMonth'])} per maand',
        ),
        _forecastCard(flow),
        if (tips.isNotEmpty)
          _card('Tips om te bezuinigen', [
            for (final tip in tips)
              _line(
                '${tip['title']}',
                '${tip['reasoning']}',
                bankCents(tip['monthlySaving']) > 0
                    ? '${_money(tip['monthlySaving'])} p/m'
                    : '',
              ),
            Text(
              'Meenemen of afwijzen doe je onder Vergelijken en tips.',
              style: TextStyle(color: _muted, fontSize: 12),
            ),
          ]),
      ],
    );
  }
}
