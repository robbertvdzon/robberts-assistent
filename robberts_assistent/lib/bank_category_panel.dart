import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'api_client.dart';
import 'bank_insights.dart';
import 'bank_review_panel.dart' show bankShortDate;

/// Lichte tint voor selectie en regelbadges; de themakleur primaryContainer is hier te donker.
const bankTint = Color(0xFFE0EFEE);
const bankTintText = Color(0xFF1D4F4E);

const bankNeedLabels = {
  'NECESSARY': 'Noodzakelijk',
  'MIDDLE': 'Tussenin',
  'LUXURY': 'Luxe',
};
const bankNeedHints = {
  'NECESSARY': 'kan niet zonder',
  'MIDDLE': 'kan minder of goedkoper',
  'LUXURY': 'kan in principe weg',
  'NONE': 'nog geen label',
};

Color bankNeedColor(BuildContext context, String need) => switch (need) {
  'NECESSARY' => Theme.of(context).colorScheme.primary,
  'MIDDLE' => Color.lerp(
    Theme.of(context).colorScheme.primary,
    Colors.white,
    0.55,
  )!,
  'LUXURY' => const Color(0xFFD97A00),
  _ => const Color(0xFFC4CAD0),
};

const _monthShort = [
  'jan',
  'feb',
  'mrt',
  'apr',
  'mei',
  'jun',
  'jul',
  'aug',
  'sep',
  'okt',
  'nov',
  'dec',
];
String bankMonthKey(DateTime d) =>
    '${d.year}-${d.month.toString().padLeft(2, '0')}';
String bankMonthShort(String month) =>
    _monthShort[int.parse(month.substring(5, 7)) - 1];

/// Een periode in hele maanden; [preset] is 3, 5, 12, year of custom.
class BankPeriod {
  const BankPeriod(this.preset, this.from, this.to);
  final String preset, from, to;

  factory BankPeriod.preset(String preset, [DateTime? now]) {
    final today = now ?? DateTime.now();
    final last = DateTime(today.year, today.month - 1);
    if (preset == 'year') {
      return BankPeriod(preset, '${today.year}-01', bankMonthKey(today));
    }
    final count = int.parse(preset);
    return BankPeriod(
      preset,
      bankMonthKey(DateTime(last.year, last.month - count + 1)),
      bankMonthKey(last),
    );
  }

  String get query => 'from=$from&to=$to';
  String get label {
    final sameYear = from.substring(0, 4) == to.substring(0, 4);
    return '${bankMonthShort(from)}${sameYear ? '' : ' ${from.substring(0, 4)}'} t/m ${bankMonthShort(to)} ${to.substring(0, 4)}';
  }
}

List<Map<String, dynamic>> _list(dynamic value) => (value as List? ?? const [])
    .map((row) => Map<String, dynamic>.from(row as Map))
    .toList();
String _money(dynamic value) => bankMoneyCents(bankCents(value));

/// Verdeling noodzakelijk / tussenin / luxe / zonder label als één balk.
class BankNeedBar extends StatelessWidget {
  const BankNeedBar(this.totals, {super.key, this.height = 12});
  final Map<String, dynamic> totals;
  final double height;

  @override
  Widget build(BuildContext context) {
    final parts = [
      for (final need in ['NECESSARY', 'MIDDLE', 'LUXURY', 'NONE'])
        (need, math.max(0, bankCents(totals[need]))),
    ].where((part) => part.$2 > 0).toList();
    if (parts.isEmpty) {
      return Container(
        height: height,
        decoration: BoxDecoration(
          color: Theme.of(context).colorScheme.surfaceContainerHighest,
          borderRadius: BorderRadius.circular(height / 2),
        ),
      );
    }
    return Semantics(
      label: parts
          .map(
            (p) =>
                '${bankNeedLabels[p.$1] ?? 'zonder label'} ${bankMoneyCents(p.$2)}',
          )
          .join(', '),
      child: ClipRRect(
        borderRadius: BorderRadius.circular(height / 2),
        child: Row(
          children: [
            for (var i = 0; i < parts.length; i++) ...[
              if (i > 0) const SizedBox(width: 2),
              Expanded(
                flex: math.max(1, parts[i].$2 ~/ 100),
                child: Container(
                  height: height,
                  color: bankNeedColor(context, parts[i].$1),
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }
}

/// Eén categorie uitpluizen over een periode: boekingen met herkomst en regels,
/// labels noodzakelijk/luxe, en de vergelijking met een referentiehuishouden.
class BankCategoryPanel extends StatefulWidget {
  const BankCategoryPanel({
    super.key,
    required this.api,
    required this.categories,
    required this.accounts,
    this.initialCategory,
    this.onCategoryChanged,
    this.onChanged,
    this.now,
  });

  final ApiClient api;
  final Map<String, String> categories;
  final List<Map<String, dynamic>> accounts;
  final String? initialCategory;
  final ValueChanged<String>? onCategoryChanged;
  final Future<void> Function()? onChanged;
  final DateTime? now;

  @override
  State<BankCategoryPanel> createState() => _BankCategoryPanelState();
}

class _BankCategoryPanelState extends State<BankCategoryPanel> {
  static const _rowHeight = 60.0;
  late String _category;
  late BankPeriod _period;
  String _tab = 'rows';
  Map<String, dynamic>? _explore, _compare;
  String? _error;
  bool _loading = true, _busy = false, _highIncome = true;
  int _version = 0, _cursor = 0;
  final _selected = <String>{};
  String _filter = 'ALL', _query = '', _scope = 'ONLY';
  String? _ruleFilter;
  bool _byVendor = false;
  List<Map<String, dynamic>>? _undo;
  final _ruleText = TextEditingController();
  final _note = TextEditingController();
  String _verdict = '';
  final _scroll = ScrollController();
  final _listFocus = FocusNode(debugLabel: 'bankboekingen');
  final _headerKey = GlobalKey();

  @override
  void initState() {
    super.initState();
    final initial = widget.initialCategory;
    _category =
        initial != null &&
            widget.categories.containsKey(initial) &&
            initial != 'REVIEW'
        ? initial
        : 'GROCERIES';
    _period = BankPeriod.preset('5', widget.now);
    _load();
  }

  @override
  void dispose() {
    _ruleText.dispose();
    _note.dispose();
    _scroll.dispose();
    _listFocus.dispose();
    super.dispose();
  }

  String _label(String? category) =>
      widget.categories[category] ?? category ?? '';
  int get _months => (_explore?['months'] as List? ?? const []).length;

  Future<void> _load({bool quiet = false}) async {
    final version = ++_version;
    setState(() {
      if (!quiet) _loading = true;
      _error = null;
    });
    try {
      final result = await Future.wait([
        widget.api.getJson(
          '/api/v1/banking/explore?category=$_category&${_period.query}',
        ),
        widget.api.getJson('/api/v1/banking/compare?${_period.query}'),
      ]);
      if (!mounted || version != _version) return;
      setState(() {
        _explore = result[0];
        _compare = result[1];
        final ids = _list(
          result[0]['rows'],
        ).map((r) => '${(r['transaction'] as Map)['id']}').toSet();
        _selected.retainAll(ids);
        _cursor = _cursor.clamp(0, math.max(0, ids.length - 1));
        final own = _compareRow(_category);
        _note.text = '${(own?['justification'] as Map?)?['note'] ?? ''}';
        _verdict = '${(own?['justification'] as Map?)?['verdict'] ?? ''}';
      });
    } catch (_) {
      if (mounted && version == _version) {
        setState(
          () =>
              _error = 'Deze categorie laden is niet gelukt. Probeer opnieuw.',
        );
      }
    } finally {
      if (mounted && version == _version) setState(() => _loading = false);
    }
  }

  Map<String, dynamic>? _compareRow(String category) => _list(
    _compare?['rows'],
  ).where((r) => r['category'] == category).firstOrNull;

  void _pickCategory(String category) {
    setState(() {
      _category = category;
      _selected.clear();
      _ruleFilter = null;
      _filter = 'ALL';
      _undo = null;
    });
    widget.onCategoryChanged?.call(category);
    _load();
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
      setState(
        () => _period = BankPeriod(
          'custom',
          bankMonthKey(range.start),
          bankMonthKey(range.end),
        ),
      );
    } else {
      setState(() => _period = BankPeriod.preset(preset, widget.now));
    }
    _load();
  }

  void _say(String text, {SnackBarAction? action}) {
    final messenger = ScaffoldMessenger.maybeOf(context);
    messenger?.hideCurrentSnackBar();
    messenger?.showSnackBar(SnackBar(content: Text(text), action: action));
  }

  Future<bool> _run(Future<void> Function() action, String failure) async {
    if (_busy) return false;
    setState(() => _busy = true);
    try {
      await action();
      await _load(quiet: true);
      await widget.onChanged?.call();
      return true;
    } catch (_) {
      if (mounted) _say(failure);
      return false;
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  // ---- boekingen ----------------------------------------------------------

  List<Map<String, dynamic>> get _rows => _list(_explore?['rows']);
  Map<String, dynamic> _tx(Map<String, dynamic> row) =>
      Map<String, dynamic>.from(row['transaction'] as Map);

  List<Map<String, dynamic>> get _visible {
    final query = _query.trim().toLowerCase();
    final rows = _rows.where((row) {
      final t = _tx(row);
      if (_filter != 'ALL' && row['source'] != _filter) return false;
      if (_ruleFilter != null && t['ruleId'] != _ruleFilter) return false;
      return query.isEmpty ||
          '${t['counterparty']} ${t['description']}'.toLowerCase().contains(
            query,
          );
    }).toList();
    if (_byVendor) {
      rows.sort((a, b) {
        final byName = '${a['merchant']}'.toLowerCase().compareTo(
          '${b['merchant']}'.toLowerCase(),
        );
        return byName != 0
            ? byName
            : '${_tx(b)['date']}'.compareTo('${_tx(a)['date']}');
      });
    }
    return rows;
  }

  List<String> get _targets => widget.categories.keys
      .where(
        (c) => c != _category && !{'REVIEW', 'INTERNAL', 'INCOME'}.contains(c),
      )
      .toList();

  Future<void> _move(
    String target,
    List<Map<String, dynamic>> rows, {
    String scope = 'ONLY',
  }) async {
    if (rows.isEmpty) return;
    final text = _ruleText.text.trim();
    if (scope == 'TEXT' && text.length < 3) {
      _say('Vul voor een tekstregel minstens drie tekens in.');
      return;
    }
    final before = [
      for (final row in rows)
        {
          'month': '${_tx(row)['date']}'.substring(0, 7),
          'id': '${_tx(row)['id']}',
          'category': '${_tx(row)['category']}',
        },
    ];
    var count = rows.length;
    final done = await _run(() async {
      final result = await widget.api.postJson('/api/v1/banking/move', {
        'category': target,
        'scope': scope,
        'transactions': [
          for (final ref in before) {'month': ref['month'], 'id': ref['id']},
        ],
        if (scope == 'TEXT') 'text': text,
      });
      count = (result['count'] as num?)?.toInt() ?? count;
    }, 'Verplaatsen is niet gelukt. Probeer opnieuw.');
    if (!done || !mounted) return;
    setState(() {
      _selected.clear();
      _undo = scope == 'ONLY' ? before : null;
      if (scope != 'ONLY') _ruleText.clear();
    });
    _say(
      scope == 'ONLY'
          ? '$count ${count == 1 ? 'boeking' : 'boekingen'} verplaatst naar ${_label(target)}.'
          : 'Regel gemaakt: $count ${count == 1 ? 'boeking valt' : 'boekingen vallen'} nu onder ${_label(target)}.',
      action: scope == 'ONLY'
          ? SnackBarAction(label: 'Ongedaan maken', onPressed: _undoMove)
          : null,
    );
  }

  Future<void> _undoMove() async {
    final undo = _undo;
    if (undo == null) return;
    final done = await _run(() async {
      final byCategory = <String, List<Map<String, dynamic>>>{};
      for (final ref in undo) {
        byCategory.putIfAbsent('${ref['category']}', () => []).add(ref);
      }
      for (final entry in byCategory.entries) {
        await widget.api.postJson('/api/v1/banking/move', {
          'category': entry.key,
          'scope': 'ONLY',
          'transactions': [
            for (final ref in entry.value)
              {'month': ref['month'], 'id': ref['id']},
          ],
        });
      }
    }, 'Ongedaan maken is niet gelukt.');
    if (done && mounted) {
      setState(() => _undo = null);
      _say('Teruggezet.');
    }
  }

  void _reveal() {
    if (!_scroll.hasClients) return;
    final header = _headerKey.currentContext?.size?.height ?? 0;
    final top = header + _cursor * _rowHeight;
    final position = _scroll.position;
    if (top < position.pixels) {
      _scroll.jumpTo(top);
    } else if (top + _rowHeight >
        position.pixels + position.viewportDimension) {
      _scroll.jumpTo(top + _rowHeight - position.viewportDimension);
    }
  }

  KeyEventResult _onKey(FocusNode node, KeyEvent event) {
    if (event is KeyUpEvent || !_listFocus.hasPrimaryFocus || _busy) {
      return KeyEventResult.ignored;
    }
    final rows = _visible;
    if (rows.isEmpty) return KeyEventResult.ignored;
    final key = event.logicalKey;
    if (key == LogicalKeyboardKey.arrowDown ||
        key == LogicalKeyboardKey.arrowUp) {
      setState(
        () =>
            _cursor = (_cursor + (key == LogicalKeyboardKey.arrowDown ? 1 : -1))
                .clamp(0, rows.length - 1),
      );
      _reveal();
      return KeyEventResult.handled;
    }
    if (event is! KeyDownEvent) return KeyEventResult.ignored;
    final current = rows[_cursor.clamp(0, rows.length - 1)];
    if (key == LogicalKeyboardKey.space) {
      _toggle('${_tx(current)['id']}');
      return KeyEventResult.handled;
    }
    if (key == LogicalKeyboardKey.keyZ && _undo != null) {
      _undoMove();
      return KeyEventResult.handled;
    }
    final digit = int.tryParse(key.keyLabel);
    if (digit != null && digit >= 1 && digit <= math.min(9, _targets.length)) {
      final chosen = rows
          .where((r) => _selected.contains('${_tx(r)['id']}'))
          .toList();
      _move(_targets[digit - 1], chosen.isEmpty ? [current] : chosen);
      return KeyEventResult.handled;
    }
    return KeyEventResult.ignored;
  }

  void _toggle(String id) => setState(() {
    if (!_selected.remove(id)) _selected.add(id);
  });

  Future<void> _addRule() async {
    final controller = TextEditingController();
    final text = await showDialog<String>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text('Regel voor ${_label(_category)}'),
        content: TextField(
          controller: controller,
          autofocus: true,
          maxLength: 200,
          decoration: const InputDecoration(
            labelText: 'Naam of omschrijving bevat',
            helperText:
                'Geldt voor alle boekingen met deze tekst, ook toekomstige.',
            helperMaxLines: 2,
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Annuleren'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, controller.text.trim()),
            child: const Text('Regel maken'),
          ),
        ],
      ),
    );
    if (text == null || !mounted) return;
    if (text.length < 3) {
      _say('Een regel heeft minstens drie tekens nodig.');
      return;
    }
    final done = await _run(() async {
      final current = await widget.api.getJson('/api/v1/banking/rules');
      await widget.api.putJson('/api/v1/banking/rules', {
        'rules': [
          {
            'id': 'regel-${DateTime.now().microsecondsSinceEpoch}',
            'contains': text,
            'iban': '',
            'category': _category,
            'label': 'Door jou gemaakt',
            'learned': true,
          },
          ..._list(current['rules']),
        ],
      });
    }, 'De regel is niet opgeslagen.');
    if (done && mounted) _say('Regel toegevoegd.');
  }

  Future<void> _deleteRule(Map<String, dynamic> rule) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Regel verwijderen?'),
        content: Text(
          '${rule['text']}\n\nDe ${rule['count']} boekingen in deze periode worden daarna opnieuw ingedeeld door andere regels of komen bij Indelen te staan.',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Annuleren'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('Verwijderen'),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;
    final done = await _run(() async {
      final current = await widget.api.getJson('/api/v1/banking/rules');
      await widget.api.putJson('/api/v1/banking/rules', {
        'rules': _list(
          current['rules'],
        ).where((r) => r['id'] != rule['id']).toList(),
      });
    }, 'De regel is niet verwijderd.');
    if (done && mounted) {
      setState(() => _ruleFilter = null);
      _say('Regel verwijderd.');
    }
  }

  Future<String?> _chooseCategory(String title) => showDialog<String>(
    context: context,
    builder: (context) => SimpleDialog(
      title: Text(title),
      children: [
        for (final target in _targets)
          SimpleDialogOption(
            onPressed: () => Navigator.pop(context, target),
            child: Text(_label(target)),
          ),
      ],
    ),
  );

  Future<void> _setNeed(
    String? need, {
    String? category,
    String? vendorKey,
    String? transactionId,
  }) => _run(
    () => widget.api.putJson('/api/v1/banking/needs', {
      'need': need,
      if (category != null) 'category': category,
      if (vendorKey != null) 'vendorKey': vendorKey,
      if (transactionId != null) 'transactionId': transactionId,
    }),
    'Het label is niet opgeslagen.',
  );

  // ---- bouwstenen ---------------------------------------------------------

  Color get _muted => Theme.of(context).colorScheme.onSurfaceVariant;

  Widget _card(Widget child, {EdgeInsets padding = const EdgeInsets.all(16)}) =>
      Container(
        padding: padding,
        decoration: BoxDecoration(
          color: Theme.of(context).colorScheme.surface,
          border: Border.all(
            color: Theme.of(context).colorScheme.outlineVariant,
          ),
          borderRadius: BorderRadius.circular(16),
        ),
        child: Material(color: Colors.transparent, child: child),
      );

  Widget _metric(String label, String value, String note) => SizedBox(
    width: 240,
    child: _card(
      Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(label, style: TextStyle(color: _muted)),
          const SizedBox(height: 6),
          Text(value, style: Theme.of(context).textTheme.headlineSmall),
          Text(note, style: TextStyle(color: _muted, fontSize: 12)),
        ],
      ),
    ),
  );

  Widget _top() => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      Wrap(
        spacing: 16,
        runSpacing: 8,
        crossAxisAlignment: WrapCrossAlignment.center,
        children: [
          DropdownButton<String>(
            value: _category,
            onChanged: _busy ? null : (value) => _pickCategory(value!),
            items: [
              for (final entry in widget.categories.entries)
                if (entry.key != 'REVIEW')
                  DropdownMenuItem(
                    value: entry.key,
                    child: Text(
                      entry.value,
                      style: Theme.of(context).textTheme.titleLarge,
                    ),
                  ),
            ],
          ),
          Wrap(
            spacing: 6,
            runSpacing: 6,
            children: [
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
        ],
      ),
      Text(
        '${_period.label} · interne overboekingen uitgesloten',
        style: TextStyle(color: _muted),
      ),
      const SizedBox(height: 8),
      SegmentedButton<String>(
        showSelectedIcon: false,
        segments: const [
          ButtonSegment(value: 'rows', label: Text('Transacties en regels')),
          ButtonSegment(value: 'needs', label: Text('Noodzaak of luxe')),
          ButtonSegment(value: 'compare', label: Text('Vergelijken en tips')),
        ],
        selected: {_tab},
        onSelectionChanged: (value) => setState(() => _tab = value.first),
      ),
      const SizedBox(height: 12),
    ],
  );

  @override
  Widget build(BuildContext context) {
    final Widget body;
    if (_loading && _explore == null) {
      body = const Center(child: CircularProgressIndicator());
    } else if (_explore == null) {
      body = Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(_error ?? 'Geen gegevens.'),
          TextButton(onPressed: _load, child: const Text('Opnieuw proberen')),
        ],
      );
    } else if (_tab == 'rows') {
      body = _rowsTab();
    } else {
      body = SingleChildScrollView(
        child: _tab == 'needs' ? _needsTab() : _compareTab(),
      );
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _top(),
        if (_loading && _explore != null) const LinearProgressIndicator(),
        Expanded(child: body),
      ],
    );
  }

  // ---- tab 1: transacties en regels ---------------------------------------

  Widget _sourceBadge(Map<String, dynamic> row, {required bool wide}) {
    final rule = _list(
      _explore?['rules'],
    ).where((r) => r['id'] == _tx(row)['ruleId']).firstOrNull;
    final (
      String text,
      IconData icon,
      Color background,
      Color foreground,
    ) = switch (row['source']) {
      'RULE' => (
        rule == null
            ? 'Regel'
            : rule['builtin'] == true
            ? 'Regel: ingebouwd'
            : 'Regel: ${rule['text']}',
        Icons.rule,
        bankTint,
        bankTintText,
      ),
      'USER' => (
        'Handmatig',
        Icons.person_outline,
        const Color(0xFFECEEF0),
        const Color(0xFF3A4044),
      ),
      'AI' => (
        'AI',
        Icons.auto_awesome_outlined,
        const Color(0xFFFFF1D6),
        const Color(0xFF6B4A00),
      ),
      _ => (
        'Automatisch',
        Icons.sync_alt,
        const Color(0xFFECEEF0),
        const Color(0xFF3A4044),
      ),
    };
    return Tooltip(
      message: text,
      child: Container(
        constraints: BoxConstraints(maxWidth: wide ? 190 : 32),
        padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
        decoration: BoxDecoration(
          color: background,
          borderRadius: BorderRadius.circular(6),
        ),
        child: wide
            ? Text(
                text,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: TextStyle(
                  color: foreground,
                  fontSize: 12,
                  fontWeight: FontWeight.w500,
                ),
              )
            : Icon(icon, size: 16, color: foreground),
      ),
    );
  }

  Widget _row(Map<String, dynamic> row, int index, bool wide) {
    final t = _tx(row);
    final id = '${t['id']}';
    final cents = bankCents(t['amount']);
    final account = widget.accounts
        .where((a) => a['id'] == t['accountId'])
        .firstOrNull?['name'];
    final selected = _selected.contains(id);
    final scheme = Theme.of(context).colorScheme;
    return InkWell(
      onTap: () {
        _listFocus.requestFocus();
        setState(() => _cursor = index);
        _toggle(id);
      },
      child: Container(
        height: _rowHeight,
        decoration: BoxDecoration(
          color: selected ? bankTint : null,
          border: Border(
            top: BorderSide(
              color: scheme.outlineVariant.withValues(alpha: 0.5),
            ),
            left: BorderSide(
              width: 3,
              color: index == _cursor && _listFocus.hasPrimaryFocus
                  ? scheme.primary
                  : Colors.transparent,
            ),
          ),
        ),
        child: Row(
          children: [
            Checkbox(value: selected, onChanged: (_) => _toggle(id)),
            Expanded(
              child: Column(
                mainAxisAlignment: MainAxisAlignment.center,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    '${row['merchant']}',
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(fontWeight: FontWeight.w600),
                  ),
                  Text(
                    [
                      bankShortDate('${t['date']}'),
                      if (account != null) '$account',
                      '${t['description'] ?? ''}',
                    ].where((part) => part.trim().isNotEmpty).join(' · '),
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(color: _muted, fontSize: 12),
                  ),
                ],
              ),
            ),
            const SizedBox(width: 8),
            _sourceBadge(row, wide: wide),
            SizedBox(
              width: 104,
              child: Text(
                cents > 0
                    ? '+ ${bankMoneyCents(cents)}'
                    : bankMoneyCents(-cents),
                textAlign: TextAlign.right,
                style: TextStyle(
                  color: cents > 0 ? const Color(0xFF1D6B3A) : null,
                  fontFeatures: const [FontFeature.tabularFigures()],
                ),
              ),
            ),
            const SizedBox(width: 12),
          ],
        ),
      ),
    );
  }

  Widget _rowsHeader(bool wide) {
    final explore = _explore!;
    final sources = Map<String, dynamic>.from(explore['sources'] as Map? ?? {});
    final months = _list(explore['months']);
    final peak = months.fold<int>(
      1,
      (best, m) => math.max(best, bankCents(m['net']).abs()),
    );
    final scheme = Theme.of(context).colorScheme;
    final ruleFilter = _list(
      explore['rules'],
    ).where((r) => r['id'] == _ruleFilter).firstOrNull;
    return Column(
      key: _headerKey,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Wrap(
          spacing: 12,
          runSpacing: 12,
          children: [
            _metric(
              'Netto in deze periode',
              _money(explore['net']),
              'uitgaven min ontvangen bedragen',
            ),
            _metric(
              'Gemiddeld per maand',
              _money(explore['perMonth']),
              'over $_months ${_months == 1 ? 'maand' : 'maanden'}',
            ),
            SizedBox(
              width: 240,
              child: _card(
                Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text('Hoe ingedeeld', style: TextStyle(color: _muted)),
                    const SizedBox(height: 10),
                    ClipRRect(
                      borderRadius: BorderRadius.circular(5),
                      child: Row(
                        children: [
                          for (final part in [
                            ('RULE', scheme.primary),
                            ('USER', scheme.outline),
                            ('AI', const Color(0xFFC98A00)),
                            ('AUTO', scheme.outlineVariant),
                          ])
                            if ((sources[part.$1] as num? ?? 0) > 0)
                              Expanded(
                                flex: (sources[part.$1] as num).toInt(),
                                child: Container(height: 10, color: part.$2),
                              ),
                        ],
                      ),
                    ),
                    const SizedBox(height: 8),
                    Text(
                      '${sources['RULE'] ?? 0} via regel · ${sources['USER'] ?? 0} handmatig · ${sources['AI'] ?? 0} AI',
                      style: TextStyle(color: _muted, fontSize: 12),
                    ),
                  ],
                ),
              ),
            ),
            if (months.length > 1)
              SizedBox(
                width: 240,
                child: _card(
                  Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text('Per maand', style: TextStyle(color: _muted)),
                      const SizedBox(height: 8),
                      SizedBox(
                        height: 48,
                        child: Row(
                          crossAxisAlignment: CrossAxisAlignment.end,
                          children: [
                            for (final month in months)
                              Expanded(
                                child: Tooltip(
                                  message:
                                      '${bankMonthShort('${month['month']}')}: ${_money(month['net'])}',
                                  child: Container(
                                    margin: const EdgeInsets.symmetric(
                                      horizontal: 2,
                                    ),
                                    height: math.max(
                                      2,
                                      48 * bankCents(month['net']).abs() / peak,
                                    ),
                                    decoration: BoxDecoration(
                                      color: bankCents(month['net']) < 0
                                          ? scheme.outline
                                          : scheme.primary,
                                      borderRadius: BorderRadius.circular(3),
                                    ),
                                  ),
                                ),
                              ),
                          ],
                        ),
                      ),
                      if (months.length <= 12)
                        Row(
                          children: [
                            for (final month in months)
                              Expanded(
                                child: Text(
                                  bankMonthShort('${month['month']}'),
                                  textAlign: TextAlign.center,
                                  style: TextStyle(color: _muted, fontSize: 10),
                                ),
                              ),
                          ],
                        ),
                    ],
                  ),
                ),
              ),
          ],
        ),
        if (!wide) ...[const SizedBox(height: 12), _side()],
        const SizedBox(height: 16),
        Wrap(
          spacing: 8,
          runSpacing: 8,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            SizedBox(
              width: 260,
              child: TextField(
                decoration: const InputDecoration(
                  isDense: true,
                  prefixIcon: Icon(Icons.search),
                  hintText: 'Zoek op naam of omschrijving',
                ),
                onChanged: (value) => setState(() {
                  _query = value;
                  _cursor = 0;
                }),
              ),
            ),
            for (final filter in [
              ('ALL', 'Alles', explore['count']),
              ('RULE', 'Via regel', sources['RULE']),
              ('USER', 'Handmatig', sources['USER']),
              ('AI', 'AI', sources['AI']),
              if ((sources['AUTO'] as num? ?? 0) > 0)
                ('AUTO', 'Automatisch', sources['AUTO']),
            ])
              FilterChip(
                label: Text('${filter.$2} · ${filter.$3 ?? 0}'),
                selected: _filter == filter.$1,
                onSelected: (_) => setState(() {
                  _filter = filter.$1;
                  _cursor = 0;
                }),
              ),
            FilterChip(
              label: const Text('Per aanbieder'),
              selected: _byVendor,
              onSelected: (value) => setState(() => _byVendor = value),
            ),
            if (ruleFilter != null)
              InputChip(
                label: Text('Regel: ${ruleFilter['text']}'),
                onDeleted: () => setState(() => _ruleFilter = null),
              ),
          ],
        ),
        Padding(
          padding: const EdgeInsets.symmetric(vertical: 8),
          child: Text(
            'Klik om te selecteren. Met het toetsenbord: ↑ ↓ door de lijst, spatie selecteren, 1 t/m ${math.min(9, _targets.length)} verplaatsen, Z ongedaan maken.',
            style: TextStyle(color: _muted, fontSize: 12),
          ),
        ),
      ],
    );
  }

  Widget _side() {
    final explore = _explore!;
    final rules = _list(explore['rules']);
    final suggestions = _list(explore['suggestions']);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _card(
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                'Regels voor ${_label(_category)}',
                style: Theme.of(context).textTheme.titleMedium,
              ),
              Text(
                rules.isEmpty
                    ? 'Er zijn nog geen regels voor deze categorie.'
                    : 'Klik een regel om alleen die boekingen te zien.',
                style: TextStyle(color: _muted, fontSize: 12),
              ),
              for (final rule in rules)
                ListTile(
                  dense: true,
                  contentPadding: EdgeInsets.zero,
                  selected: _ruleFilter == rule['id'],
                  title: Text('${rule['text']}'),
                  subtitle: Text(
                    '${rule['count']} boekingen · ${_money(rule['net'])}',
                  ),
                  onTap: () => setState(() {
                    _ruleFilter = _ruleFilter == rule['id']
                        ? null
                        : '${rule['id']}';
                    _filter = 'ALL';
                    _cursor = 0;
                  }),
                  trailing: rule['builtin'] == true
                      ? null
                      : IconButton(
                          tooltip: 'Regel verwijderen',
                          icon: const Icon(Icons.delete_outline),
                          onPressed: _busy ? null : () => _deleteRule(rule),
                        ),
                ),
              const SizedBox(height: 8),
              OutlinedButton.icon(
                onPressed: _busy ? null : _addRule,
                icon: const Icon(Icons.add),
                label: const Text('Regel toevoegen'),
              ),
            ],
          ),
        ),
        if (suggestions.isNotEmpty) ...[
          const SizedBox(height: 12),
          _card(
            Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  'Voorstellen',
                  style: Theme.of(context).textTheme.titleMedium,
                ),
                Text(
                  'Aanbieders die vaak terugkomen maar nog geen regel hebben.',
                  style: TextStyle(color: _muted, fontSize: 12),
                ),
                for (final suggestion in suggestions)
                  Padding(
                    padding: const EdgeInsets.only(top: 12),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          '${suggestion['merchant']} · ${suggestion['count']} boekingen · ${_money(suggestion['net'])}',
                        ),
                        const SizedBox(height: 6),
                        Wrap(
                          spacing: 6,
                          runSpacing: 6,
                          children: [
                            OutlinedButton(
                              onPressed: _busy
                                  ? null
                                  : () => _suggest(suggestion, _category),
                              child: Text('Regel: ${_label(_category)}'),
                            ),
                            OutlinedButton(
                              onPressed: _busy
                                  ? null
                                  : () async {
                                      final target = await _chooseCategory(
                                        '${suggestion['merchant']} hoort bij',
                                      );
                                      if (target != null) {
                                        await _suggest(suggestion, target);
                                      }
                                    },
                              child: const Text('Andere categorie…'),
                            ),
                          ],
                        ),
                      ],
                    ),
                  ),
              ],
            ),
          ),
        ],
      ],
    );
  }

  Future<void> _suggest(Map<String, dynamic> suggestion, String target) async {
    final ref = _list(suggestion['refs']).first;
    final row = _rows.where((r) => _tx(r)['id'] == ref['id']).firstOrNull;
    if (row != null) await _move(target, [row], scope: 'MERCHANT');
  }

  Widget _selectionBar(List<Map<String, dynamic>> chosen) {
    final total = chosen.fold<int>(
      0,
      (sum, row) => sum + bankCents(_tx(row)['amount']),
    );
    final vendors = chosen.map((r) => r['vendorKey']).toSet();
    final canLearn =
        vendors.length == 1 && chosen.every((r) => r['canLearn'] == true);
    final scope = _scope == 'MERCHANT' && !canLearn ? 'ONLY' : _scope;
    return Container(
      margin: const EdgeInsets.only(top: 8),
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: bankTint,
        borderRadius: BorderRadius.circular(12),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Wrap(
            spacing: 12,
            runSpacing: 8,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: [
              Text(
                '${chosen.length} geselecteerd · ${bankMoneyCents(-total)}',
                style: const TextStyle(fontWeight: FontWeight.w600),
              ),
              SegmentedButton<String>(
                showSelectedIcon: false,
                segments: [
                  const ButtonSegment(
                    value: 'ONLY',
                    label: Text('Alleen deze'),
                  ),
                  ButtonSegment(
                    value: 'MERCHANT',
                    enabled: canLearn,
                    label: const Text('Winkel onthouden'),
                  ),
                  const ButtonSegment(value: 'TEXT', label: Text('Tekstregel')),
                ],
                selected: {scope},
                onSelectionChanged: (value) =>
                    setState(() => _scope = value.first),
              ),
              if (scope == 'TEXT')
                SizedBox(
                  width: 220,
                  child: TextField(
                    controller: _ruleText,
                    decoration: const InputDecoration(
                      isDense: true,
                      labelText: 'Naam of omschrijving bevat',
                    ),
                  ),
                ),
              TextButton(
                onPressed: () => setState(_selected.clear),
                child: const Text('Selectie wissen'),
              ),
            ],
          ),
          const SizedBox(height: 8),
          SingleChildScrollView(
            scrollDirection: Axis.horizontal,
            child: Row(
              children: [
                const Text('Verplaats naar:'),
                for (var i = 0; i < _targets.length; i++)
                  Padding(
                    padding: const EdgeInsets.only(left: 6),
                    child: ActionChip(
                      label: Text(
                        '${i < 9 ? '${i + 1}  ' : ''}${_label(_targets[i])}',
                      ),
                      onPressed: _busy
                          ? null
                          : () => _move(_targets[i], chosen, scope: scope),
                    ),
                  ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _rowsTab() => LayoutBuilder(
    builder: (context, constraints) {
      final wide = constraints.maxWidth >= 980;
      final rows = _visible;
      final chosen = rows
          .where((r) => _selected.contains('${_tx(r)['id']}'))
          .toList();
      final list = Focus(
        focusNode: _listFocus,
        onKeyEvent: _onKey,
        onFocusChange: (_) => setState(() {}),
        child: CustomScrollView(
          controller: _scroll,
          slivers: [
            SliverToBoxAdapter(child: _rowsHeader(wide)),
            if (rows.isEmpty)
              const SliverToBoxAdapter(
                child: Padding(
                  padding: EdgeInsets.all(24),
                  child: Text('Geen boekingen in deze periode met dit filter.'),
                ),
              )
            else
              SliverFixedExtentList(
                itemExtent: _rowHeight,
                delegate: SliverChildBuilderDelegate(
                  (context, index) => _row(rows[index], index, wide),
                  childCount: rows.length,
                ),
              ),
          ],
        ),
      );
      final main = Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Expanded(child: list),
          if (chosen.isNotEmpty) _selectionBar(chosen),
        ],
      );
      if (!wide) return main;
      return Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Expanded(child: main),
          const SizedBox(width: 16),
          SizedBox(width: 330, child: SingleChildScrollView(child: _side())),
        ],
      );
    },
  );

  // ---- tab 2: noodzaak of luxe --------------------------------------------

  Widget _needPicker(String? value, ValueChanged<String?> onChanged) =>
      SegmentedButton<String>(
        showSelectedIcon: false,
        emptySelectionAllowed: true,
        style: const ButtonStyle(visualDensity: VisualDensity.compact),
        segments: [
          for (final entry in bankNeedLabels.entries)
            ButtonSegment(value: entry.key, label: Text(entry.value)),
        ],
        selected: {if (value != null) value},
        onSelectionChanged: _busy
            ? null
            : (selection) => onChanged(selection.firstOrNull),
      );

  Widget _needsTab() {
    final explore = _explore!;
    final months = math.max(1, _months);
    final totals = Map<String, dynamic>.from(
      explore['needTotals'] as Map? ?? {},
    );
    final vendors = _list(explore['vendors']);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _card(
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                'Verdeling van ${_money(explore['perMonth'])} per maand',
                style: Theme.of(context).textTheme.titleMedium,
              ),
              const SizedBox(height: 12),
              BankNeedBar(totals, height: 24),
              const SizedBox(height: 12),
              Wrap(
                spacing: 24,
                runSpacing: 12,
                children: [
                  for (final need in ['NECESSARY', 'MIDDLE', 'LUXURY', 'NONE'])
                    SizedBox(
                      width: 170,
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Row(
                            children: [
                              Container(
                                width: 10,
                                height: 10,
                                color: bankNeedColor(context, need),
                              ),
                              const SizedBox(width: 6),
                              Flexible(
                                child: Text(
                                  bankNeedLabels[need] ?? 'Zonder label',
                                  overflow: TextOverflow.ellipsis,
                                ),
                              ),
                            ],
                          ),
                          Text(
                            bankMoneyCents(
                              (bankCents(totals[need]) / months).round(),
                            ),
                            style: Theme.of(context).textTheme.titleLarge,
                          ),
                          Text(
                            bankNeedHints[need]!,
                            style: TextStyle(color: _muted, fontSize: 12),
                          ),
                        ],
                      ),
                    ),
                ],
              ),
            ],
          ),
        ),
        const SizedBox(height: 12),
        _card(
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Wrap(
                spacing: 12,
                runSpacing: 8,
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [
                  Text(
                    'Standaard voor ${_label(_category)}',
                    style: Theme.of(context).textTheme.titleMedium,
                  ),
                  _needPicker(
                    explore['categoryNeed'] as String?,
                    (need) => _setNeed(need, category: _category),
                  ),
                ],
              ),
              Text(
                'Een aanbieder volgt het label van de categorie, tenzij je hem hieronder een eigen label geeft. Open een aanbieder om één boeking af te laten wijken.',
                style: TextStyle(color: _muted, fontSize: 12),
              ),
              const SizedBox(height: 8),
              for (final vendor in vendors) _vendorTile(vendor, months),
            ],
          ),
        ),
      ],
    );
  }

  Widget _vendorTile(Map<String, dynamic> vendor, int months) {
    final own = vendor['need'] as String?;
    final rows = _rows.where((r) => r['vendorKey'] == vendor['key']).toList();
    return ExpansionTile(
      tilePadding: EdgeInsets.zero,
      childrenPadding: const EdgeInsets.only(bottom: 8),
      title: Wrap(
        spacing: 12,
        runSpacing: 6,
        crossAxisAlignment: WrapCrossAlignment.center,
        children: [
          SizedBox(
            width: 230,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  '${vendor['name']}',
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(fontWeight: FontWeight.w600),
                ),
                Text(
                  '${vendor['count']} boekingen · ${bankMoneyCents((bankCents(vendor['net']) / months).round())} per maand'
                  '${(vendor['overrides'] as num? ?? 0) > 0 ? ' · ${vendor['overrides']} afwijkend' : ''}',
                  style: TextStyle(color: _muted, fontSize: 12),
                ),
              ],
            ),
          ),
          _needPicker(
            own ?? vendor['effectiveNeed'] as String?,
            (need) => _setNeed(need, vendorKey: '${vendor['key']}'),
          ),
          if (own == null && vendor['effectiveNeed'] != null)
            Text(
              'volgt categorie',
              style: TextStyle(color: _muted, fontSize: 12),
            ),
        ],
      ),
      children: [
        for (final row in rows.take(40))
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 2),
            child: Row(
              children: [
                Expanded(
                  child: Text(
                    '${bankShortDate('${_tx(row)['date']}')} · ${_tx(row)['description'] ?? ''}',
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(fontSize: 13),
                  ),
                ),
                Text(bankMoneyCents(-bankCents(_tx(row)['amount']))),
                const SizedBox(width: 8),
                DropdownButton<String>(
                  isDense: true,
                  value: row['needSource'] == 'TRANSACTION'
                      ? row['need'] as String?
                      : '',
                  items: [
                    const DropdownMenuItem(
                      value: '',
                      child: Text('zoals aanbieder'),
                    ),
                    for (final entry in bankNeedLabels.entries)
                      DropdownMenuItem(
                        value: entry.key,
                        child: Text(entry.value),
                      ),
                  ],
                  onChanged: _busy
                      ? null
                      : (need) => _setNeed(
                          need == '' ? null : need,
                          transactionId: '${_tx(row)['id']}',
                        ),
                ),
              ],
            ),
          ),
        if (rows.length > 40)
          Text(
            'De overige ${rows.length - 40} boekingen staan bij Transacties en regels.',
            style: TextStyle(color: _muted, fontSize: 12),
          ),
      ],
    );
  }

  // ---- tab 3: vergelijken en tips -----------------------------------------

  Widget _compareTab() {
    final compare = _compare ?? const {};
    final rows = _list(compare['rows']);
    final reference = _highIncome ? 'referenceHigh' : 'referenceModal';
    final peak = rows.fold<int>(
      1,
      (best, row) => math.max(
        best,
        math.max(bankCents(row['perMonth']), bankCents(row[reference])),
      ),
    );
    final scheme = Theme.of(context).colorScheme;
    final own = _compareRow(_category);
    final tips = _list(own?['tips']);
    final ownReference = own?[reference];
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _card(
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Wrap(
                spacing: 16,
                runSpacing: 8,
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [
                  Text(
                    'Wij tegenover een vergelijkbaar huishouden',
                    style: Theme.of(context).textTheme.titleMedium,
                  ),
                  SegmentedButton<bool>(
                    showSelectedIcon: false,
                    segments: const [
                      ButtonSegment(value: false, label: Text('Modaal')),
                      ButtonSegment(value: true, label: Text('Ruim')),
                    ],
                    selected: {_highIncome},
                    onSelectionChanged: (value) =>
                        setState(() => _highIncome = value.first),
                  ),
                ],
              ),
              Text(
                'Gemiddeld per maand over ${_period.label}. De streep is het referentiebedrag. Klik een categorie voor uitleg en tips.',
                style: TextStyle(color: _muted, fontSize: 12),
              ),
              const SizedBox(height: 8),
              for (final row in rows)
                InkWell(
                  onTap: row['category'] == 'REVIEW'
                      ? null
                      : () => _pickCategory('${row['category']}'),
                  child: Container(
                    color: row['category'] == _category ? bankTint : null,
                    padding: const EdgeInsets.symmetric(
                      vertical: 8,
                      horizontal: 4,
                    ),
                    child: Row(
                      children: [
                        SizedBox(
                          width: 150,
                          child: Text(
                            '${row['label']}',
                            maxLines: 2,
                            overflow: TextOverflow.ellipsis,
                          ),
                        ),
                        Expanded(
                          child: LayoutBuilder(
                            builder: (context, box) => SizedBox(
                              height: 22,
                              child: Stack(
                                clipBehavior: Clip.none,
                                children: [
                                  Positioned.fill(
                                    top: 4,
                                    bottom: 4,
                                    child: Container(
                                      color: const Color(0xFFECEEF0),
                                    ),
                                  ),
                                  Positioned(
                                    left: 0,
                                    top: 4,
                                    bottom: 4,
                                    width:
                                        box.maxWidth *
                                        math.max(
                                          0,
                                          bankCents(row['perMonth']),
                                        ) /
                                        peak,
                                    child: Container(color: scheme.primary),
                                  ),
                                  if (row[reference] != null)
                                    Positioned(
                                      left:
                                          box.maxWidth *
                                              bankCents(row[reference]) /
                                              peak -
                                          1.5,
                                      top: 0,
                                      bottom: 0,
                                      width: 3,
                                      child: Container(color: scheme.onSurface),
                                    ),
                                ],
                              ),
                            ),
                          ),
                        ),
                        SizedBox(
                          width: 92,
                          child: Text(
                            _money(row['perMonth']),
                            textAlign: TextAlign.right,
                          ),
                        ),
                        SizedBox(
                          width: 84,
                          child: Text(
                            row[reference] == null
                                ? '—'
                                : _money(row[reference]),
                            textAlign: TextAlign.right,
                            style: TextStyle(color: _muted),
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              const Divider(),
              Row(
                children: [
                  const Expanded(
                    child: Text(
                      'Totaal uitgaven',
                      style: TextStyle(fontWeight: FontWeight.w600),
                    ),
                  ),
                  Text(
                    _money(compare['total']),
                    style: const TextStyle(fontWeight: FontWeight.w600),
                  ),
                  const SizedBox(width: 84),
                ],
              ),
              const SizedBox(height: 8),
              Text(
                'Bron referentie: ${compare['referenceSource'] ?? ''}',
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
              Text(
                '${_label(_category)}: ${_money(own?['perMonth'] ?? 0)} per maand'
                '${ownReference == null ? '' : ' tegenover ${_money(ownReference)}'}',
                style: Theme.of(context).textTheme.titleMedium,
              ),
              if ('${own?['referenceNote'] ?? ''}'.isNotEmpty)
                Text(
                  'Referentie: ${own!['referenceNote']}',
                  style: TextStyle(color: _muted, fontSize: 12),
                ),
              if (ownReference == null)
                Text(
                  'Voor deze categorie is geen bruikbaar referentiebedrag gevonden.',
                  style: TextStyle(color: _muted, fontSize: 12),
                ),
              const SizedBox(height: 12),
              if (own != null)
                BankNeedBar(Map<String, dynamic>.from(own['needs'] as Map)),
              const SizedBox(height: 16),
              TextField(
                controller: _note,
                minLines: 2,
                maxLines: 5,
                maxLength: 2000,
                decoration: const InputDecoration(
                  labelText: 'Onze eigen verantwoording',
                  hintText: 'Waarom vinden wij dit bedrag goed, of juist niet?',
                  border: OutlineInputBorder(),
                ),
              ),
              Wrap(
                spacing: 8,
                runSpacing: 8,
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [
                  for (final verdict in const [
                    ('CHOICE', 'Bewuste keuze'),
                    ('LESS', 'Kan minder'),
                    ('MUST', 'Moet omlaag'),
                  ])
                    ChoiceChip(
                      label: Text(verdict.$2),
                      selected: _verdict == verdict.$1,
                      onSelected: (on) =>
                          setState(() => _verdict = on ? verdict.$1 : ''),
                    ),
                  FilledButton.tonal(
                    onPressed: _busy
                        ? null
                        : () async {
                            final done = await _run(
                              () => widget.api.putJson(
                                '/api/v1/banking/compare/$_category',
                                {'note': _note.text, 'verdict': _verdict},
                              ),
                              'De verantwoording is niet opgeslagen.',
                            );
                            if (done && mounted) _say('Opgeslagen.');
                          },
                    child: const Text('Opslaan'),
                  ),
                ],
              ),
            ],
          ),
        ),
        const SizedBox(height: 12),
        _card(
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Wrap(
                spacing: 12,
                runSpacing: 8,
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [
                  Text(
                    'AI-tips voor ${_label(_category)}',
                    style: Theme.of(context).textTheme.titleMedium,
                  ),
                  OutlinedButton.icon(
                    onPressed: _busy
                        ? null
                        : () => _run(
                            () => widget.api.postJson(
                              '/api/v1/banking/tips/$_category?${_period.query}',
                            ),
                            'Tips ophalen is niet gelukt. Probeer het later opnieuw.',
                          ),
                    icon: _busy
                        ? const SizedBox(
                            width: 16,
                            height: 16,
                            child: CircularProgressIndicator(strokeWidth: 2),
                          )
                        : const Icon(Icons.auto_awesome_outlined),
                    label: Text(tips.isEmpty ? 'Tips ophalen' : 'Nieuwe tips'),
                  ),
                ],
              ),
              Text(
                'De AI krijgt alleen aanbieders, bedragen per maand en je labels. Geen rekeningnummers. Ophalen kan een minuut duren.',
                style: TextStyle(color: _muted, fontSize: 12),
              ),
              for (final tip in tips)
                Padding(
                  padding: const EdgeInsets.only(top: 14),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Row(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Expanded(
                            child: Text(
                              '${tip['title']}',
                              style: TextStyle(
                                fontWeight: FontWeight.w600,
                                decoration: tip['status'] == 'REJECTED'
                                    ? TextDecoration.lineThrough
                                    : null,
                              ),
                            ),
                          ),
                          Text('${_money(tip['monthlySaving'])} p/m'),
                        ],
                      ),
                      Text(
                        '${tip['reasoning']}',
                        style: TextStyle(color: _muted, fontSize: 13),
                      ),
                      const SizedBox(height: 6),
                      Wrap(
                        spacing: 6,
                        children: [
                          for (final choice in const [
                            ('ADOPTED', 'Meenemen in budget'),
                            ('REJECTED', 'Niet voor ons'),
                          ])
                            ChoiceChip(
                              label: Text(choice.$2),
                              selected: tip['status'] == choice.$1,
                              onSelected: _busy
                                  ? null
                                  : (on) => _run(
                                      () => widget.api.putJson(
                                        '/api/v1/banking/tips/$_category/${tip['id']}',
                                        {'status': on ? choice.$1 : 'NEW'},
                                      ),
                                      'De keuze is niet opgeslagen.',
                                    ),
                            ),
                        ],
                      ),
                    ],
                  ),
                ),
              const Divider(height: 28),
              Row(
                children: [
                  const Expanded(
                    child: Text('Meegenomen in budget, alle categorieën'),
                  ),
                  Text(
                    '${_money(compare['adoptedSaving'] ?? 0)} p/m',
                    style: const TextStyle(fontWeight: FontWeight.w600),
                  ),
                ],
              ),
            ],
          ),
        ),
      ],
    );
  }
}
