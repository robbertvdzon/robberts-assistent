import 'dart:math' as math;

import 'package:flutter/material.dart';

import 'api_client.dart';
import 'bank_category_panel.dart';
import 'bank_insights.dart';

String _money(dynamic value) => bankMoneyCents(bankCents(value));

/// Alle categorieën naast elkaar over een periode: gemiddelde, laagste en hoogste maand,
/// het gemiddelde zonder uitschieters, het budget, de referentie en wat er nog te winnen is.
class BankOverviewPanel extends StatefulWidget {
  const BankOverviewPanel({
    super.key,
    required this.api,
    this.onCategory,
    this.now,
  });
  final ApiClient api;
  final ValueChanged<String>? onCategory;
  final DateTime? now;

  @override
  State<BankOverviewPanel> createState() => _BankOverviewPanelState();
}

class _BankOverviewPanelState extends State<BankOverviewPanel> {
  late BankPeriod _period;
  Map<String, dynamic>? _data;
  String? _error;
  bool _loading = true, _typical = false, _highIncome = false;
  String _target = 'BUDGET';
  int _version = 0;

  @override
  void initState() {
    super.initState();
    _period = BankPeriod.preset('12', widget.now);
    _load();
  }

  Future<void> _load() async {
    final version = ++_version;
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final data = await widget.api.getJson(
        '/api/v1/banking/compare?${_period.query}',
      );
      if (mounted && version == _version) setState(() => _data = data);
    } catch (_) {
      if (mounted && version == _version) {
        setState(() => _error = 'Het overzicht laden is niet gelukt.');
      }
    } finally {
      if (mounted && version == _version) setState(() => _loading = false);
    }
  }

  Future<void> _pickPeriod(String preset) async {
    if (preset == 'custom') {
      final now = widget.now ?? DateTime.now();
      final range = await showDateRangePicker(
        context: context,
        firstDate: DateTime(now.year - 4),
        lastDate: now,
        helpText: 'Kies een periode (hele maanden)',
      );
      if (range == null || !mounted) return;
      _period = BankPeriod(
        'custom',
        bankMonthKey(range.start),
        bankMonthKey(range.end),
      );
    } else {
      _period = BankPeriod.preset(preset, widget.now);
    }
    _load();
  }

  Color get _muted => Theme.of(context).colorScheme.onSurfaceVariant;

  Widget _cell(
    String text,
    double width, {
    bool bold = false,
    Color? color,
    bool left = false,
  }) => SizedBox(
    width: width,
    child: Text(
      text,
      textAlign: left ? TextAlign.left : TextAlign.right,
      maxLines: 2,
      overflow: TextOverflow.ellipsis,
      style: TextStyle(
        fontWeight: bold ? FontWeight.w600 : null,
        color: color,
        fontFeatures: const [FontFeature.tabularFigures()],
      ),
    ),
  );

  Widget _spark(List<int> monthly) {
    final peak = monthly.fold<int>(1, (best, v) => math.max(best, v.abs()));
    return SizedBox(
      width: 120,
      height: 28,
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.end,
        children: [
          for (final value in monthly)
            Expanded(
              child: Container(
                margin: const EdgeInsets.symmetric(horizontal: 1),
                height: math.max(1, 28 * value.abs() / peak),
                color: value < 0
                    ? const Color(0xFFC4CAD0)
                    : Theme.of(context).colorScheme.primary,
              ),
            ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final data = _data;
    final rows = [
      for (final row in data?['rows'] as List? ?? const [])
        Map<String, dynamic>.from(row as Map),
    ];
    final reference = _highIncome ? 'referenceHigh' : 'referenceModal';
    final basis = _typical ? 'typical' : 'perMonth';
    int? target(Map<String, dynamic> row) {
      final value = _target == 'BUDGET' ? row['budget'] : row[reference];
      return value == null ? null : bankCents(value);
    }

    int gain(Map<String, dynamic> row) {
      final goal = target(row);
      return goal == null ? 0 : math.max(0, bankCents(row[basis]) - goal);
    }

    final spending = rows.where((r) => r['category'] != 'PENSION').toList();
    int sum(String key) =>
        spending.fold(0, (total, r) => total + bankCents(r[key]));
    final totalGain = spending.fold(0, (total, r) => total + gain(r));
    const widths = (name: 190.0, money: 104.0);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Wrap(
          spacing: 6,
          runSpacing: 6,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            Padding(
              padding: const EdgeInsets.only(right: 10),
              child: Text(
                'Alle categorieën',
                style: Theme.of(context).textTheme.titleLarge,
              ),
            ),
            for (final preset in const [
              ('3', '3 mnd'),
              ('5', '5 mnd'),
              ('12', '12 mnd'),
              ('year', 'Dit jaar'),
              ('custom', 'Eigen periode…'),
            ])
              ChoiceChip(
                label: Text(preset.$2),
                selected: _period.preset == preset.$1,
                onSelected: (_) => _pickPeriod(preset.$1),
              ),
          ],
        ),
        Text(
          '${_period.label} · bedragen per maand · interne overboekingen en inkomsten uitgesloten',
          style: TextStyle(color: _muted),
        ),
        const SizedBox(height: 10),
        Wrap(
          spacing: 16,
          runSpacing: 8,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            SegmentedButton<bool>(
              showSelectedIcon: false,
              segments: const [
                ButtonSegment(value: false, label: Text('Gemiddelde')),
                ButtonSegment(value: true, label: Text('Zonder uitschieters')),
              ],
              selected: {_typical},
              onSelectionChanged: (v) => setState(() => _typical = v.first),
            ),
            SegmentedButton<bool>(
              showSelectedIcon: false,
              segments: const [
                ButtonSegment(value: false, label: Text('Modaal')),
                ButtonSegment(value: true, label: Text('Ruim')),
              ],
              selected: {_highIncome},
              onSelectionChanged: (v) => setState(() => _highIncome = v.first),
            ),
            SegmentedButton<String>(
              showSelectedIcon: false,
              segments: const [
                ButtonSegment(
                  value: 'BUDGET',
                  label: Text('Te winnen t.o.v. budget'),
                ),
                ButtonSegment(
                  value: 'REFERENCE',
                  label: Text('t.o.v. referentie'),
                ),
              ],
              selected: {_target},
              onSelectionChanged: (v) => setState(() => _target = v.first),
            ),
          ],
        ),
        const SizedBox(height: 12),
        if (_loading) const LinearProgressIndicator(),
        if (data == null && !_loading) ...[
          Text(_error ?? 'Geen gegevens.'),
          TextButton(onPressed: _load, child: const Text('Opnieuw proberen')),
        ],
        if (data != null)
          Container(
            padding: const EdgeInsets.all(16),
            decoration: BoxDecoration(
              color: Theme.of(context).colorScheme.surface,
              border: Border.all(
                color: Theme.of(context).colorScheme.outlineVariant,
              ),
              borderRadius: BorderRadius.circular(16),
            ),
            child: Material(
              color: Colors.transparent,
              child: SingleChildScrollView(
                scrollDirection: Axis.horizontal,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        _cell(
                          'Categorie',
                          widths.name,
                          left: true,
                          color: _muted,
                        ),
                        SizedBox(
                          width: 136,
                          child: Text(
                            'Per maand',
                            style: TextStyle(color: _muted),
                          ),
                        ),
                        for (final head in [
                          'Gemiddeld',
                          'Laagste',
                          'Hoogste',
                          'Zonder uitschieters',
                          'Budget${data['budgetYear'] == null ? '' : ' ${data['budgetYear']}'}',
                          _highIncome ? 'Ruim' : 'Modaal',
                          'Nog te winnen',
                        ])
                          _cell(head, widths.money, color: _muted),
                      ],
                    ),
                    const Divider(),
                    for (final row in rows)
                      InkWell(
                        onTap: widget.onCategory == null
                            ? null
                            : () => widget.onCategory!('${row['category']}'),
                        child: Padding(
                          padding: const EdgeInsets.symmetric(vertical: 7),
                          child: Row(
                            children: [
                              _cell(
                                '${row['label']}',
                                widths.name,
                                left: true,
                                bold: true,
                              ),
                              Padding(
                                padding: const EdgeInsets.only(right: 16),
                                child: _spark([
                                  for (final value
                                      in row['monthly'] as List? ?? const [])
                                    bankCents(value),
                                ]),
                              ),
                              _cell(
                                _money(row['perMonth']),
                                widths.money,
                                bold: !_typical,
                              ),
                              _cell(
                                _money(row['min']),
                                widths.money,
                                color: _muted,
                              ),
                              _cell(
                                _money(row['max']),
                                widths.money,
                                color: _muted,
                              ),
                              _cell(
                                _money(row['typical']),
                                widths.money,
                                bold: _typical,
                              ),
                              _cell(
                                row['budget'] == null
                                    ? '—'
                                    : _money(row['budget']),
                                widths.money,
                              ),
                              _cell(
                                row[reference] == null
                                    ? '—'
                                    : _money(row[reference]),
                                widths.money,
                              ),
                              _cell(
                                row['category'] == 'PENSION' ||
                                        target(row) == null
                                    ? '—'
                                    : gain(row) == 0
                                    ? 'binnen doel'
                                    : bankMoneyCents(gain(row)),
                                widths.money,
                                bold: gain(row) > 0,
                                color: gain(row) > 0
                                    ? const Color(0xFF8A4B00)
                                    : _muted,
                              ),
                            ],
                          ),
                        ),
                      ),
                    const Divider(),
                    Row(
                      children: [
                        _cell(
                          'Totaal uitgaven',
                          widths.name + 136,
                          left: true,
                          bold: true,
                        ),
                        _cell(
                          bankMoneyCents(sum('perMonth')),
                          widths.money,
                          bold: true,
                        ),
                        SizedBox(width: widths.money * 2),
                        _cell(
                          bankMoneyCents(sum('typical')),
                          widths.money,
                          bold: true,
                        ),
                        _cell(
                          bankMoneyCents(sum('budget')),
                          widths.money,
                          bold: true,
                        ),
                        _cell(
                          bankMoneyCents(sum(reference)),
                          widths.money,
                          bold: true,
                        ),
                        _cell(
                          bankMoneyCents(totalGain),
                          widths.money,
                          bold: true,
                          color: const Color(0xFF8A4B00),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
            ),
          ),
        if (data != null) ...[
          const SizedBox(height: 10),
          Text(
            'Zonder uitschieters: het gemiddelde zonder de hoogste en de laagste maand (bij minder dan vier maanden de middelste maand). '
            'Nog te winnen: wat het gekozen bedrag boven het ${_target == 'BUDGET' ? 'budget' : 'referentiebedrag'} ligt; categorieën zonder ${_target == 'BUDGET' ? 'budget' : 'referentie'} tellen niet mee. '
            'Pensioen en sparen is geld opzij zetten en staat niet in het totaal. Klik een categorie om de boekingen te zien.',
            style: TextStyle(color: _muted, fontSize: 12),
          ),
          Text(
            'Bron referentie: ${data['referenceSource'] ?? ''}',
            style: TextStyle(color: _muted, fontSize: 12),
          ),
        ],
      ],
    );
  }
}
