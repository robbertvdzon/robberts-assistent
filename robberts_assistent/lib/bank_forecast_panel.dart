import 'dart:math' as math;

import 'package:flutter/material.dart';

import 'api_client.dart';
import 'bank_category_panel.dart' show bankTint;
import 'bank_insights.dart';
import 'bank_review_panel.dart' show bankShortDate;

List<Map<String, dynamic>> _list(dynamic value) => (value as List? ?? const [])
    .map((row) => Map<String, dynamic>.from(row as Map))
    .toList();
String _money(dynamic value) => bankMoneyCents(bankCents(value));

const _sources = {
  'source:recurring': 'Vaste boekingen',
  'source:variable': 'Losse uitgaven',
  'source:plan': 'Jaarplanning en vakanties',
  'source:invoices': 'Openstaande facturen',
  'source:estimate': 'Geschat maandinkomen',
  'source:sweeps': 'Afroomregels van de bank',
};
const _eventLabels = {
  'RECURRING': 'vast',
  'PLAN': 'planning',
  'HOLIDAY': 'vakantie',
  'INVOICE': 'factuur',
  'ESTIMATE': 'schatting',
  'SWEEP': 'afromen',
};

/// Saldo per rekening: wat er stond, en wat er de komende tijd verwacht wordt.
class BankForecastPanel extends StatefulWidget {
  const BankForecastPanel({super.key, required this.api});
  final ApiClient api;

  @override
  State<BankForecastPanel> createState() => _BankForecastPanelState();
}

class _BankForecastPanelState extends State<BankForecastPanel> {
  Map<String, dynamic>? _data;
  String? _error;
  bool _loading = true, _busy = false;
  int _days = 90, _version = 0;
  String? _account;

  @override
  void initState() {
    super.initState();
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
        '/api/v1/banking/forecast?days=$_days',
      );
      if (!mounted || version != _version) return;
      setState(() => _data = data);
    } catch (_) {
      if (mounted && version == _version) {
        setState(
          () => _error =
              'De saldoprognose laden is niet gelukt. Probeer opnieuw.',
        );
      }
    } finally {
      if (mounted && version == _version) setState(() => _loading = false);
    }
  }

  Map<String, dynamic> get _settings =>
      Map<String, dynamic>.from(_data?['settings'] as Map? ?? {});

  Future<void> _saveSettings(Map<String, dynamic> change) async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      await widget.api.putJson('/api/v1/banking/forecast/settings', {
        'buffer': _settings['buffer'] ?? 2000,
        'disabled': _settings['disabled'] ?? const [],
        'invoiceAccounts': _settings['invoiceAccounts'] ?? const {},
        'planAccountId': _settings['planAccountId'] ?? '',
        ...change,
      });
      await _load();
    } catch (_) {
      if (mounted) {
        ScaffoldMessenger.maybeOf(context)?.showSnackBar(
          const SnackBar(content: Text('De instelling is niet opgeslagen.')),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _toggle(String key, bool on) {
    final disabled = {
      for (final value in _settings['disabled'] as List? ?? const []) '$value',
    };
    on ? disabled.remove(key) : disabled.add(key);
    return _saveSettings({'disabled': disabled.toList()});
  }

  Future<void> _editBuffer() async {
    final controller = TextEditingController(
      text: '${(bankCents(_data?['buffer']) / 100).round()}',
    );
    final value = await showDialog<int>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Ondergrens voor alle rekeningen samen'),
        content: TextField(
          controller: controller,
          autofocus: true,
          keyboardType: TextInputType.number,
          decoration: const InputDecoration(
            prefixText: '€ ',
            helperText: 'Onder dit totaal geeft de prognose een waarschuwing.',
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Annuleren'),
          ),
          FilledButton(
            onPressed: () =>
                Navigator.pop(context, int.tryParse(controller.text.trim())),
            child: const Text('Opslaan'),
          ),
        ],
      ),
    );
    if (value != null && value >= 0) await _saveSettings({'buffer': value});
  }

  Color get _muted => Theme.of(context).colorScheme.onSurfaceVariant;

  Widget _card(Widget child, {Color? color}) => Container(
    padding: const EdgeInsets.all(16),
    decoration: BoxDecoration(
      color: color ?? Theme.of(context).colorScheme.surface,
      border: Border.all(color: Theme.of(context).colorScheme.outlineVariant),
      borderRadius: BorderRadius.circular(16),
    ),
    child: Material(color: Colors.transparent, child: child),
  );

  Widget _title(String text) => Padding(
    padding: const EdgeInsets.only(bottom: 4),
    child: Text(text, style: Theme.of(context).textTheme.titleMedium),
  );

  String _accountName(dynamic id) =>
      '${_list(_data?['accounts']).where((a) => a['id'] == id).firstOrNull?['name'] ?? 'Onbekende rekening'}';

  @override
  Widget build(BuildContext context) {
    final data = _data;
    if (data == null) {
      return _loading
          ? const Padding(
              padding: EdgeInsets.all(32),
              child: Center(child: CircularProgressIndicator()),
            )
          : Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(_error ?? 'Geen prognose beschikbaar.'),
                TextButton(
                  onPressed: _load,
                  child: const Text('Opnieuw proberen'),
                ),
              ],
            );
    }
    final scheme = Theme.of(context).colorScheme;
    final accounts = _list(data['accounts']);
    final chosen = accounts.where((a) => a['id'] == _account).firstOrNull;
    final history = _list(
      chosen == null ? data['totalHistory'] : chosen['history'],
    );
    final forecast = _list(
      chosen == null ? data['totalForecast'] : chosen['forecast'],
    );
    final shortfall = data['shortfallDate'] as String?;
    final lowest = data['lowest'] as Map?;
    final disabled = {
      for (final value in _settings['disabled'] as List? ?? const []) '$value',
    };
    final events = _list(
      data['events'],
    ).where((e) => chosen == null || e['accountId'] == chosen['id']).toList();
    final recurring = _list(data['recurring']);
    final sweeps = _list(data['sweeps']);
    final owners = _list(data['invoiceOwners']);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (_loading || _busy) const LinearProgressIndicator(),
        _card(
          color: shortfall == null ? null : const Color(0xFFFFE9CC),
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Icon(
                shortfall == null
                    ? Icons.check_circle_outline
                    : Icons.warning_amber_outlined,
                color: shortfall == null
                    ? scheme.primary
                    : const Color(0xFF5C3300),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Text(
                  forecast.isEmpty
                      ? 'Er is nog geen saldo bekend. Haal de bankgegevens opnieuw op bij Instellingen.'
                      : shortfall == null
                      ? 'De komende ${data['days']} dagen blijft het totaal op alle rekeningen boven ${_money(data['buffer'])}.'
                            '${lowest == null ? '' : ' Het laagste punt is ${_money(lowest['balance'])} op ${bankShortDate('${lowest['date']}')}.'}'
                      : 'Tekort verwacht: rond ${bankShortDate(shortfall)} zakt het totaal op alle rekeningen onder ${_money(data['buffer'])}. '
                            'Het laagste punt is ${_money(lowest?['balance'])} op ${bankShortDate('${lowest?['date']}')}; er is ${_money(data['needed'])} extra nodig.',
                  style: TextStyle(
                    color: shortfall == null ? null : const Color(0xFF3D2200),
                  ),
                ),
              ),
              TextButton(
                onPressed: _busy ? null : _editBuffer,
                child: const Text('Ondergrens'),
              ),
            ],
          ),
        ),
        for (final warning in data['warnings'] as List? ?? const [])
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: Text('$warning', style: TextStyle(color: _muted)),
          ),
        const SizedBox(height: 12),
        Wrap(
          spacing: 8,
          runSpacing: 8,
          children: [
            for (final days in const [30, 90, 180, 365])
              ChoiceChip(
                label: Text(days == 365 ? '1 jaar' : '$days dagen'),
                selected: _days == days,
                onSelected: (_) {
                  setState(() => _days = days);
                  _load();
                },
              ),
          ],
        ),
        const SizedBox(height: 12),
        Wrap(
          spacing: 12,
          runSpacing: 12,
          children: [
            for (final account in <Map<String, dynamic>?>[null, ...accounts])
              SizedBox(
                width: 230,
                child: InkWell(
                  borderRadius: BorderRadius.circular(16),
                  onTap: () =>
                      setState(() => _account = account?['id'] as String?),
                  child: _card(
                    color: _account == account?['id'] ? bankTint : null,
                    Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          '${account?['name'] ?? 'Alle rekeningen'}',
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: TextStyle(color: _muted),
                        ),
                        Text(
                          account == null
                              ? (history.isEmpty && chosen == null
                                    ? '—'
                                    : _money(
                                        _list(
                                          data['totalHistory'],
                                        ).lastOrNull?['balance'],
                                      ))
                              : account['balance'] == null
                              ? 'geen saldo'
                              : _money(account['balance']),
                          style: Theme.of(context).textTheme.titleLarge,
                        ),
                        Builder(
                          builder: (context) {
                            final low =
                                (account == null
                                        ? data['lowest']
                                        : account['lowest'])
                                    as Map?;
                            return Text(
                              low == null
                                  ? 'geen prognose'
                                  : 'laagst ${_money(low['balance'])} op ${bankShortDate('${low['date']}')}',
                              style: TextStyle(color: _muted, fontSize: 12),
                            );
                          },
                        ),
                      ],
                    ),
                  ),
                ),
              ),
          ],
        ),
        const SizedBox(height: 12),
        _card(
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              _title(
                'Saldo ${chosen == null ? 'alle rekeningen samen' : chosen['name']}',
              ),
              Text(
                'Doorgetrokken lijn: wat er stond. Gestippeld: verwachting.${chosen == null ? ' De rode lijn is de ondergrens.' : ''}',
                style: TextStyle(color: _muted, fontSize: 12),
              ),
              const SizedBox(height: 12),
              SizedBox(
                height: 260,
                child: history.isEmpty && forecast.isEmpty
                    ? const Center(child: Text('Geen saldo bekend.'))
                    : CustomPaint(
                        size: Size.infinite,
                        painter: _BalancePainter(
                          history: history,
                          forecast: forecast,
                          buffer: chosen == null
                              ? bankCents(data['buffer'])
                              : null,
                          line: scheme.primary,
                          grid: const Color(0xFFD5DADE),
                          text: _muted,
                        ),
                      ),
              ),
            ],
          ),
        ),
        const SizedBox(height: 12),
        _card(
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              _title('Waar rekent de prognose mee?'),
              Wrap(
                spacing: 8,
                runSpacing: 8,
                children: [
                  for (final source in _sources.entries)
                    FilterChip(
                      label: Text(source.value),
                      selected: !disabled.contains(source.key),
                      onSelected: _busy
                          ? null
                          : (on) => _toggle(source.key, on),
                    ),
                ],
              ),
              const SizedBox(height: 8),
              Text(
                'Losse uitgaven zijn het daggemiddelde van de laatste drie maanden, zonder vaste boekingen en vakanties.',
                style: TextStyle(color: _muted, fontSize: 12),
              ),
            ],
          ),
        ),
        const SizedBox(height: 12),
        _card(
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              _title('Afroomregels van de bank'),
              Text(
                sweeps.isEmpty
                    ? 'Er is geen rekening gevonden waar het saldo steeds tot hetzelfde bedrag wordt afgeroomd.'
                    : 'Afgeleid uit de boekingen: wat boven het bedrag staat gaat aan het eind van de dag naar een andere eigen rekening.',
                style: TextStyle(color: _muted, fontSize: 12),
              ),
              for (final sweep in sweeps)
                SwitchListTile(
                  contentPadding: EdgeInsets.zero,
                  title: Text(
                    '${_accountName(sweep['accountId'])}: boven ${_money(sweep['threshold'])} naar ${sweep['targetAccountId'] == null ? 'een niet-gekoppelde rekening' : _accountName(sweep['targetAccountId'])}',
                  ),
                  subtitle: Text('${sweep['seen']} keer gezien'),
                  value: sweep['enabled'] == true,
                  onChanged: _busy
                      ? null
                      : (on) => _toggle('${sweep['key']}', on),
                ),
            ],
          ),
        ),
        const SizedBox(height: 12),
        _card(
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              _title('Vaste boekingen (${recurring.length})'),
              Text(
                recurring.isEmpty
                    ? 'Nog geen vaste boekingen herkend.'
                    : 'Herkend uit de laatste maanden. Zet uit wat niet meer klopt.',
                style: TextStyle(color: _muted, fontSize: 12),
              ),
              for (final item in recurring)
                SwitchListTile(
                  dense: true,
                  contentPadding: EdgeInsets.zero,
                  title: Text(
                    '${item['title']} · ${bankCents(item['amount']) > 0 ? '+ ' : ''}${_money(item['amount'])}',
                  ),
                  subtitle: Text(
                    [
                      switch (item['kind']) {
                        'DAILY' => 'elke dag',
                        'WEEKDAYS' => 'elke werkdag',
                        _ => 'maandelijks rond de ${item['day']}e',
                      },
                      _accountName(item['accountId']),
                      if (item['internal'] == true) 'eigen rekening',
                    ].join(' · '),
                  ),
                  value: item['enabled'] == true,
                  onChanged: _busy
                      ? null
                      : (on) => _toggle('${item['key']}', on),
                ),
            ],
          ),
        ),
        if (owners.isNotEmpty) ...[
          const SizedBox(height: 12),
          _card(
            Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                _title('Facturen: op welke rekening komt het binnen?'),
                for (final owner in owners)
                  Padding(
                    padding: const EdgeInsets.only(top: 8),
                    child: Wrap(
                      spacing: 12,
                      runSpacing: 4,
                      crossAxisAlignment: WrapCrossAlignment.center,
                      children: [
                        Text(
                          '${owner['company']} · ${owner['open']} openstaand',
                        ),
                        DropdownButton<String>(
                          value: owner['accountId'] as String?,
                          hint: const Text('Kies een rekening'),
                          items: [
                            for (final account in accounts)
                              DropdownMenuItem(
                                value: '${account['id']}',
                                child: Text('${account['name']}'),
                              ),
                          ],
                          onChanged: _busy
                              ? null
                              : (id) => _saveSettings({
                                  'invoiceAccounts': {
                                    ...Map<String, dynamic>.from(
                                      _settings['invoiceAccounts'] as Map? ??
                                          {},
                                    ),
                                    '${owner['owner']}': id,
                                  },
                                }),
                        ),
                        if (owner['detected'] == true)
                          Text(
                            'afgeleid uit betaalde facturen',
                            style: TextStyle(color: _muted, fontSize: 12),
                          ),
                      ],
                    ),
                  ),
              ],
            ),
          ),
        ],
        const SizedBox(height: 12),
        _card(
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Wrap(
                spacing: 12,
                runSpacing: 4,
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [
                  _title('Verwachte boekingen'),
                  const Text('Planning en vakanties gaan van'),
                  DropdownButton<String>(
                    value:
                        accounts.any(
                          (a) => a['id'] == _settings['planAccountId'],
                        )
                        ? '${_settings['planAccountId']}'
                        : '',
                    items: [
                      const DropdownMenuItem(
                        value: '',
                        child: Text('de betaalrekening (automatisch)'),
                      ),
                      for (final account in accounts)
                        DropdownMenuItem(
                          value: '${account['id']}',
                          child: Text('${account['name']}'),
                        ),
                    ],
                    onChanged: _busy
                        ? null
                        : (id) => _saveSettings({'planAccountId': id ?? ''}),
                  ),
                ],
              ),
              if (events.isEmpty)
                const Text('Geen losse boekingen verwacht in deze periode.'),
              for (final event in events.take(80))
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 5),
                  child: Row(
                    children: [
                      SizedBox(
                        width: 96,
                        child: Text(bankShortDate('${event['date']}')),
                      ),
                      Expanded(
                        child: Text(
                          '${event['title']} · ${_eventLabels[event['source']] ?? '${event['source']}'.toLowerCase()}'
                          '${chosen == null ? ' · ${_accountName(event['accountId'])}' : ''}',
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                        ),
                      ),
                      Text(
                        '${bankCents(event['amount']) > 0 ? '+ ' : ''}${_money(event['amount'])}',
                        style: const TextStyle(
                          fontFeatures: [FontFeature.tabularFigures()],
                        ),
                      ),
                    ],
                  ),
                ),
              if (events.length > 80)
                Text(
                  'En nog ${events.length - 80} boekingen later in de periode.',
                  style: TextStyle(color: _muted, fontSize: 12),
                ),
            ],
          ),
        ),
        const SizedBox(height: 12),
        Text(
          'Dit is een verwachting op basis van eerdere boekingen en je planning, geen zekerheid.',
          style: TextStyle(color: _muted, fontSize: 12),
        ),
      ],
    );
  }
}

class _BalancePainter extends CustomPainter {
  _BalancePainter({
    required this.history,
    required this.forecast,
    required this.buffer,
    required this.line,
    required this.grid,
    required this.text,
  });
  final List<Map<String, dynamic>> history, forecast;
  final int? buffer;
  final Color line, grid, text;

  @override
  void paint(Canvas canvas, Size size) {
    const left = 64.0, bottom = 22.0;
    final width = size.width - left, height = size.height - bottom;
    final all = [...history, ...forecast];
    if (all.isEmpty || width <= 0 || height <= 0) return;
    final values = [for (final p in all) bankCents(p['balance']), ?buffer, 0];
    var low = values.reduce(math.min), high = values.reduce(math.max);
    if (high == low) high = low + 100;
    final pad = (high - low) * 0.08;
    final bottomValue = low - pad, span = high - low + 2 * pad;
    double x(int index) =>
        left + (all.length == 1 ? 0 : width * index / (all.length - 1));
    double y(num cents) => height * (1 - (cents - bottomValue) / span);
    void label(String value, Offset at, {bool right = false}) {
      final painter = TextPainter(
        text: TextSpan(
          text: value,
          style: TextStyle(color: text, fontSize: 11),
        ),
        textDirection: TextDirection.ltr,
      )..layout();
      painter.paint(
        canvas,
        Offset(right ? at.dx - painter.width : at.dx, at.dy),
      );
    }

    final gridPaint = Paint()
      ..color = grid
      ..strokeWidth = 1;
    for (var i = 0; i <= 4; i++) {
      final value = bottomValue + span * i / 4;
      canvas.drawLine(
        Offset(left, y(value)),
        Offset(size.width, y(value)),
        gridPaint,
      );
      label(
        '€ ${(value / 100).round()}',
        Offset(left - 6, y(value) - 7),
        right: true,
      );
    }
    for (final index in {0, history.length - 1, all.length - 1}) {
      if (index < 0) continue;
      final date = '${all[index]['date']}';
      label(
        bankShortDate(date),
        Offset(index == all.length - 1 ? x(index) - 64 : x(index), height + 6),
      );
    }
    if (buffer != null) {
      canvas.drawLine(
        Offset(left, y(buffer!)),
        Offset(size.width, y(buffer!)),
        Paint()
          ..color = const Color(0xFFB3261E)
          ..strokeWidth = 1.5,
      );
    }
    final stroke = Paint()
      ..color = line
      ..strokeWidth = 2.5
      ..style = PaintingStyle.stroke
      ..strokeJoin = StrokeJoin.round;
    if (history.isNotEmpty) {
      final path = Path()..moveTo(x(0), y(bankCents(history[0]['balance'])));
      for (var i = 1; i < history.length; i++) {
        path.lineTo(x(i), y(bankCents(history[i]['balance'])));
      }
      canvas.drawPath(path, stroke);
      // Vandaag: de grens tussen wat er stond en wat verwacht wordt.
      canvas.drawLine(
        Offset(x(history.length - 1), 0),
        Offset(x(history.length - 1), height),
        gridPaint,
      );
    }
    // Gestippeld: twee dagen lijn, één dag open.
    final start = math.max(0, history.length - 1);
    for (var i = start; i < all.length - 1; i++) {
      if ((i - start) % 3 == 2) continue;
      canvas.drawLine(
        Offset(x(i), y(bankCents(all[i]['balance']))),
        Offset(x(i + 1), y(bankCents(all[i + 1]['balance']))),
        stroke,
      );
    }
  }

  @override
  bool shouldRepaint(_BalancePainter old) =>
      old.history != history ||
      old.forecast != forecast ||
      old.buffer != buffer;
}
