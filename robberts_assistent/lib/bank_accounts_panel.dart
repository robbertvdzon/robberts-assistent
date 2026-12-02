import 'package:flutter/material.dart';

import 'api_client.dart';
import 'bank_insights.dart';

/// Eén transactie zoals `GET /api/v1/banking/accounts` hem levert.
class _Tx {
  _Tx(Map<String, dynamic> json)
    : id = '${json['id']}',
      accountId = '${json['accountId']}',
      date = '${json['date']}',
      cents = bankCents(json['amount']),
      counterparty = '${json['counterparty'] ?? ''}'.trim(),
      counterpartyIban = '${json['counterpartyIban'] ?? ''}',
      description = '${json['description'] ?? ''}'.trim(),
      category = '${json['category'] ?? 'REVIEW'}';

  final String id, accountId, date, counterparty, counterpartyIban, description;
  final int cents;
  String category;
  String get month => date.substring(0, 7);
  late final String text = '$counterparty $description $counterpartyIban'
      .toLowerCase();
}

class _Account {
  _Account(Map<String, dynamic> json)
    : id = '${json['id']}',
      iban = '${json['iban'] ?? ''}',
      name = '${json['name'] ?? 'Rekening'}',
      balance = json['balance'] == null ? null : bankCents(json['balance']);
  final String id, iban, name;
  final int? balance;
}

/// Regel in de platgeslagen lijst: een maandkop, een dagkop of een transactie.
class _Item {
  _Item.month(this.label, this.received, this.spent)
    : tx = null,
      balance = null,
      isMonth = true;
  _Item.day(this.label, this.balance)
    : tx = null,
      received = 0,
      spent = 0,
      isMonth = false;
  _Item.tx(_Tx this.tx)
    : label = '',
      balance = null,
      received = 0,
      spent = 0,
      isMonth = false;
  final String label;
  final int received, spent;
  final int? balance;
  final _Tx? tx;
  final bool isMonth;
}

const _weekdays = [
  'maandag',
  'dinsdag',
  'woensdag',
  'donderdag',
  'vrijdag',
  'zaterdag',
  'zondag',
];
const _months = [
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

const _icons = <String, IconData>{
  'REVIEW': Icons.help_outline,
  'GROCERIES': Icons.shopping_cart_outlined,
  'HOUSING': Icons.home_outlined,
  'DIY': Icons.handyman_outlined,
  'INSURANCE': Icons.shield_outlined,
  'TRANSPORT': Icons.directions_car_outlined,
  'HEALTH': Icons.medical_services_outlined,
  'CLOTHING': Icons.checkroom_outlined,
  'TAX': Icons.account_balance_outlined,
  'BUSINESS': Icons.work_outline,
  'PENSION': Icons.savings_outlined,
  'CHARITY': Icons.volunteer_activism_outlined,
  'EXTRA': Icons.local_activity_outlined,
  'HOLIDAY': Icons.beach_access_outlined,
  'BANK_FEES': Icons.receipt_long_outlined,
  'CREDIT_CARD': Icons.credit_card_outlined,
  'INTERNAL': Icons.swap_horiz,
  'INCOME': Icons.south_west,
};

const _colors = <String, Color>{
  'REVIEW': Color(0xFF8A6D00),
  'GROCERIES': Color(0xFF2E7D32),
  'HOUSING': Color(0xFF5D4037),
  'DIY': Color(0xFFEF6C00),
  'INSURANCE': Color(0xFF1565C0),
  'TRANSPORT': Color(0xFF455A64),
  'HEALTH': Color(0xFFC62828),
  'CLOTHING': Color(0xFF6A1B9A),
  'TAX': Color(0xFF37474F),
  'BUSINESS': Color(0xFF283593),
  'PENSION': Color(0xFF00838F),
  'CHARITY': Color(0xFFAD1457),
  'EXTRA': Color(0xFFD84315),
  'HOLIDAY': Color(0xFF0277BD),
  'BANK_FEES': Color(0xFF616161),
  'CREDIT_CARD': Color(0xFF4527A0),
  'INTERNAL': Color(0xFF757575),
  'INCOME': Color(0xFF0A6D0A),
};

const _green = Color(0xFF0A6D0A);
const _figures = [FontFeature.tabularFigures()];

String bankIbanGroups(String iban) =>
    iban.replaceAllMapped(RegExp(r'.{4}(?=.)'), (m) => '${m.group(0)} ');

String _signed(int cents) =>
    cents > 0 ? '+${bankMoneyCents(cents)}' : bankMoneyCents(cents);

/// Het overzicht zoals in een bank-app: rekeningen met saldo en per rekening
/// alle transacties per dag, doorzoekbaar.
class BankAccountsPanel extends StatefulWidget {
  const BankAccountsPanel({
    super.key,
    required this.api,
    required this.categories,
    this.onChanged,
    this.today,
  });

  final ApiClient api;
  final Map<String, String> categories;

  /// Na een gewijzigde categorie, zodat de andere tabbladen meelopen.
  final Future<void> Function()? onChanged;
  final DateTime? today;

  @override
  State<BankAccountsPanel> createState() => _BankAccountsPanelState();
}

class _BankAccountsPanelState extends State<BankAccountsPanel> {
  List<_Account> _accounts = [];
  List<_Tx> _all = [];
  List<_Item> _items = [];
  int _count = 0, _received = 0, _spent = 0;
  String? _selected;
  String _query = '';
  String _direction = 'all';
  // Bedragbereik in centen (op de grootte van het bedrag, dus bij en af) en datumbereik (jjjj-mm-dd).
  int? _minCents, _maxCents;
  String? _from, _to;
  String? _error;
  bool _loading = true;

  DateTime get _today {
    final now = widget.today ?? DateTime.now();
    return DateTime(now.year, now.month, now.day);
  }

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final result = await widget.api.getJson('/api/v1/banking/accounts');
      if (!mounted) return;
      List<Map<String, dynamic>> maps(dynamic value) => (value as List? ?? [])
          .map((e) => Map<String, dynamic>.from(e as Map))
          .toList();
      _accounts = maps(result['accounts']).map(_Account.new).toList();
      _all = maps(result['transactions']).map(_Tx.new).toList();
      if (_accounts.every((a) => a.id != _selected)) {
        _selected = _accounts.length == 1 ? _accounts.first.id : null;
      }
      _rebuild();
    } catch (_) {
      if (mounted) _error = 'De rekeningen konden niet worden geladen.';
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Iterable<_Tx> _scope(String? accountId) =>
      accountId == null ? _all : _all.where((t) => t.accountId == accountId);

  /// Saldo van de keuze; bij alle rekeningen alleen als elk saldo bekend is.
  int? _balance(String? accountId) {
    final chosen = accountId == null
        ? _accounts
        : _accounts.where((a) => a.id == accountId).toList();
    if (chosen.isEmpty || chosen.any((a) => a.balance == null)) return null;
    return chosen.fold<int>(0, (sum, a) => sum + a.balance!);
  }

  /// Bij alle rekeningen samen is schuiven tussen eigen rekeningen geen in of uit.
  bool _counts(_Tx t) => _selected != null || t.category != 'INTERNAL';

  String _dayLabel(String iso) {
    final date = DateTime.tryParse(iso);
    if (date == null) return iso;
    final days = _today.difference(date).inDays;
    if (days == 0) return 'Vandaag';
    if (days == 1) return 'Gisteren';
    final year = date.year == _today.year ? '' : ' ${date.year}';
    return '${_weekdays[date.weekday - 1]} ${date.day} ${_months[date.month - 1]}$year';
  }

  void _rebuild() {
    // Saldo aan het eind van elke dag: terugrekenen vanaf het huidige saldo.
    final endOfDay = <String, int>{};
    var running = _balance(_selected);
    if (running != null) {
      for (final t in _scope(_selected)) {
        endOfDay.putIfAbsent(t.date, () => running!);
        running = running! - t.cents;
      }
    }
    final query = _query.trim().toLowerCase();
    final visible = _scope(_selected)
        .where(
          (t) =>
              (_direction == 'all' ||
                  (_direction == 'in' ? t.cents > 0 : t.cents < 0)) &&
              (_minCents == null || t.cents.abs() >= _minCents!) &&
              (_maxCents == null || t.cents.abs() <= _maxCents!) &&
              (_from == null || t.date.compareTo(_from!) >= 0) &&
              (_to == null || t.date.compareTo(_to!) <= 0) &&
              (query.isEmpty ||
                  t.text.contains(query) ||
                  (widget.categories[t.category] ?? '').toLowerCase().contains(
                    query,
                  )),
        )
        .toList();
    final items = <_Item>[];
    var received = 0, spent = 0;
    String? month, day;
    for (final t in visible) {
      if (t.month != month) {
        month = t.month;
        final rows = visible.where((o) => o.month == month && _counts(o));
        final date = DateTime.tryParse('$month-01');
        items.add(
          _Item.month(
            date == null ? month : '${_months[date.month - 1]} ${date.year}',
            rows.fold(0, (s, o) => s + (o.cents > 0 ? o.cents : 0)),
            rows.fold(0, (s, o) => s + (o.cents < 0 ? -o.cents : 0)),
          ),
        );
      }
      if (t.date != day) {
        day = t.date;
        items.add(_Item.day(_dayLabel(t.date), endOfDay[t.date]));
      }
      items.add(_Item.tx(t));
      if (_counts(t)) {
        if (t.cents > 0) received += t.cents;
        if (t.cents < 0) spent -= t.cents;
      }
    }
    _items = items;
    _count = visible.length;
    _received = received;
    _spent = spent;
  }

  void _update(VoidCallback change) => setState(() {
    change();
    _rebuild();
  });

  String _accountName(String id) => _accounts
      .firstWhere(
        (a) => a.id == id,
        orElse: () => _Account({'id': id, 'name': 'Rekening'}),
      )
      .name;

  /// Bij schuiven tussen eigen rekeningen de naam van die rekening tonen.
  String _title(_Tx t) {
    final own = _accounts.where(
      (a) => a.iban.isNotEmpty && a.iban == t.counterpartyIban,
    );
    if (own.isNotEmpty) {
      return '${t.cents < 0 ? 'Naar' : 'Van'} ${own.first.name}';
    }
    if (t.counterparty.isNotEmpty) return t.counterparty;
    return t.cents < 0 ? 'Betaling' : 'Bijschrijving';
  }

  Future<void> _changeCategory(_Tx t) async {
    final chosen = await showDialog<String>(
      context: context,
      builder: (context) => SimpleDialog(
        title: const Text('Categorie kiezen'),
        children: [
          for (final e in widget.categories.entries)
            SimpleDialogOption(
              onPressed: () => Navigator.pop(context, e.key),
              child: Row(
                children: [
                  Icon(_icons[e.key], color: _colors[e.key], size: 20),
                  const SizedBox(width: 12),
                  Expanded(child: Text(e.value)),
                  if (e.key == t.category) const Icon(Icons.check, size: 18),
                ],
              ),
            ),
        ],
      ),
    );
    if (chosen == null || chosen == t.category || !mounted) return;
    final messenger = ScaffoldMessenger.maybeOf(context);
    try {
      await widget.api.putJson(
        '/api/v1/banking/month/${t.month}/transactions/${t.id}/category',
        {'category': chosen, 'remember': false, 'matchText': ''},
      );
      if (!mounted) return;
      _update(() => t.category = chosen);
      await widget.onChanged?.call();
    } catch (_) {
      messenger?.showSnackBar(
        const SnackBar(content: Text('Categorie opslaan is niet gelukt.')),
      );
    }
  }

  void _open(_Tx t) {
    showModalBottomSheet<void>(
      context: context,
      showDragHandle: true,
      isScrollControlled: true,
      constraints: const BoxConstraints(maxWidth: 560),
      builder: (sheet) {
        final theme = Theme.of(sheet);
        Widget line(String label, String value) => Padding(
          padding: const EdgeInsets.symmetric(vertical: 6),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              SizedBox(
                width: 120,
                child: Text(label, style: theme.textTheme.bodySmall),
              ),
              Expanded(child: SelectableText(value)),
            ],
          ),
        );
        return SafeArea(
          child: SingleChildScrollView(
            padding: const EdgeInsets.fromLTRB(24, 0, 24, 24),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Center(child: _avatar(t, 56)),
                const SizedBox(height: 12),
                Text(
                  _title(t),
                  textAlign: TextAlign.center,
                  style: theme.textTheme.titleMedium,
                ),
                const SizedBox(height: 4),
                Text(
                  _signed(t.cents),
                  textAlign: TextAlign.center,
                  style: theme.textTheme.headlineMedium?.copyWith(
                    fontWeight: FontWeight.w700,
                    color: t.cents > 0 ? _green : null,
                    fontFeatures: _figures,
                  ),
                ),
                const SizedBox(height: 16),
                const Divider(),
                line('Datum', _dayLabel(t.date)),
                line('Rekening', _accountName(t.accountId)),
                if (t.counterparty.isNotEmpty) line('Naam', t.counterparty),
                if (t.counterpartyIban.isNotEmpty)
                  line('Tegenrekening', bankIbanGroups(t.counterpartyIban)),
                if (t.description.isNotEmpty)
                  line('Omschrijving', t.description),
                line('Categorie', widget.categories[t.category] ?? t.category),
                const SizedBox(height: 12),
                OutlinedButton.icon(
                  onPressed: () {
                    Navigator.pop(sheet);
                    _changeCategory(t);
                  },
                  icon: const Icon(Icons.label_outline),
                  label: const Text('Categorie wijzigen'),
                ),
              ],
            ),
          ),
        );
      },
    );
  }

  Widget _avatar(_Tx t, double size) {
    final color = _colors[t.category] ?? _colors['REVIEW']!;
    return Container(
      width: size,
      height: size,
      decoration: BoxDecoration(
        color: color.withValues(alpha: 0.12),
        shape: BoxShape.circle,
      ),
      child: Icon(_icons[t.category], color: color, size: size * 0.5),
    );
  }

  Widget _card({
    required Key key,
    required String title,
    required String subtitle,
    required int? balance,
    required String? id,
    required bool hasAccount,
  }) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final selected = _selected == id;
    final onColor = selected ? scheme.onPrimary : scheme.onSurface;
    final month = '${_today.year}-${_today.month.toString().padLeft(2, '0')}';
    final rows = _scope(id).where(
      (t) => t.month == month && (id != null || t.category != 'INTERNAL'),
    );
    final received = rows.fold<int>(
      0,
      (s, t) => s + (t.cents > 0 ? t.cents : 0),
    );
    final spent = rows.fold<int>(0, (s, t) => s + (t.cents < 0 ? -t.cents : 0));
    return Material(
      key: key,
      color: selected ? scheme.primary : scheme.surface,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(16),
        side: BorderSide(
          color: selected ? scheme.primary : scheme.outlineVariant,
        ),
      ),
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: () => _update(() => _selected = id),
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            mainAxisSize: MainAxisSize.min,
            children: [
              Row(
                children: [
                  Icon(
                    hasAccount
                        ? Icons.account_balance_wallet_outlined
                        : Icons.account_balance_outlined,
                    size: 18,
                    color: onColor,
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: Text(
                      title,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: theme.textTheme.titleSmall?.copyWith(
                        color: onColor,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 2),
              Text(
                subtitle,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: theme.textTheme.bodySmall?.copyWith(
                  color: onColor.withValues(alpha: 0.75),
                  fontFeatures: _figures,
                ),
              ),
              const SizedBox(height: 10),
              Text(
                balance == null ? 'Saldo onbekend' : bankMoneyCents(balance),
                style:
                    (balance == null
                            ? theme.textTheme.titleMedium
                            : theme.textTheme.headlineSmall)
                        ?.copyWith(
                          color: onColor.withValues(
                            alpha: balance == null ? 0.75 : 1,
                          ),
                          fontWeight: FontWeight.w700,
                          fontFeatures: _figures,
                        ),
              ),
              const SizedBox(height: 6),
              Text(
                'Deze maand: bij ${bankMoneyCents(received)} · af ${bankMoneyCents(spent)}',
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: theme.textTheme.bodySmall?.copyWith(
                  color: onColor.withValues(alpha: 0.85),
                  fontFeatures: _figures,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  List<Widget> _cards() => [
    if (_accounts.length > 1)
      _card(
        key: const ValueKey('rekening-alle'),
        title: 'Alle rekeningen',
        subtitle: '${_accounts.length} rekeningen samen',
        balance: _balance(null),
        id: null,
        hasAccount: false,
      ),
    for (final a in _accounts)
      _card(
        key: ValueKey('rekening-${a.id}'),
        title: a.name,
        subtitle: bankIbanGroups(a.iban),
        balance: a.balance,
        id: a.id,
        hasAccount: true,
      ),
  ];

  static String _dutchDate(String iso) =>
      '${iso.substring(8, 10)}-${iso.substring(5, 7)}-${iso.substring(0, 4)}';

  static String _iso(DateTime d) =>
      '${d.year.toString().padLeft(4, '0')}-${d.month.toString().padLeft(2, '0')}-${d.day.toString().padLeft(2, '0')}';

  /// Leest een bedrag in euro's met punt of komma; leeg of onleesbaar is geen grens.
  static int? _parseCents(String text) {
    var t = text.trim().replaceAll('€', '').replaceAll(' ', '');
    if (t.isEmpty) return null;
    if (t.contains(',')) t = t.replaceAll('.', '').replaceAll(',', '.');
    final value = double.tryParse(t);
    return value == null ? null : (value.abs() * 100).round();
  }

  Widget _amountField(String key, String label, void Function(int?) set) =>
      SizedBox(
        width: 130,
        child: TextField(
          key: ValueKey(key),
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          decoration: InputDecoration(
            labelText: label,
            prefixText: '€ ',
            isDense: true,
            border: const OutlineInputBorder(),
          ),
          onChanged: (value) => _update(() => set(_parseCents(value))),
        ),
      );

  Future<void> _pickPeriod() async {
    final dates = _all.map((t) => t.date).toList()..sort();
    final first = dates.isEmpty ? _today : DateTime.parse(dates.first);
    final picked = await showDateRangePicker(
      context: context,
      firstDate: first.isAfter(_today) ? _today : first,
      lastDate: _today,
      initialDateRange: _from == null
          ? null
          : DateTimeRange(
              start: DateTime.parse(_from!),
              end: DateTime.parse(_to!),
            ),
      helpText: 'Kies een periode',
      saveText: 'Toepassen',
    );
    if (picked == null) return;
    _update(() {
      _from = _iso(picked.start);
      _to = _iso(picked.end);
    });
  }

  Widget _filters() {
    final theme = Theme.of(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (_accounts.any((a) => a.balance == null))
          Padding(
            padding: const EdgeInsets.only(bottom: 12),
            child: Text(
              'Nog niet van elke rekening is het saldo bekend. Werk bij Instellingen de bankgegevens bij; '
              'blijft het saldo weg, vernieuw daar dan de banktoestemming.',
              style: theme.textTheme.bodySmall,
            ),
          ),
        Wrap(
          spacing: 12,
          runSpacing: 12,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 420),
              child: TextField(
                key: const ValueKey('rekening-zoeken'),
                decoration: const InputDecoration(
                  prefixIcon: Icon(Icons.search),
                  hintText: 'Zoek op naam, omschrijving of categorie',
                  isDense: true,
                  border: OutlineInputBorder(),
                ),
                onChanged: (value) => _update(() => _query = value),
              ),
            ),
            SegmentedButton<String>(
              showSelectedIcon: false,
              segments: const [
                ButtonSegment(value: 'all', label: Text('Alles')),
                ButtonSegment(value: 'in', label: Text('Bij')),
                ButtonSegment(value: 'out', label: Text('Af')),
              ],
              selected: {_direction},
              onSelectionChanged: (value) =>
                  _update(() => _direction = value.first),
            ),
            _amountField(
              'rekening-bedrag-van',
              'Bedrag van',
              (cents) => _minCents = cents,
            ),
            _amountField(
              'rekening-bedrag-tot',
              'Bedrag t/m',
              (cents) => _maxCents = cents,
            ),
            OutlinedButton.icon(
              key: const ValueKey('rekening-periode'),
              onPressed: _pickPeriod,
              icon: const Icon(Icons.date_range, size: 18),
              label: Text(
                _from == null
                    ? 'Periode'
                    : '${_dutchDate(_from!)} t/m ${_dutchDate(_to!)}',
              ),
            ),
            if (_from != null)
              IconButton(
                tooltip: 'Periode wissen',
                onPressed: () => _update(() => _from = _to = null),
                icon: const Icon(Icons.close, size: 18),
              ),
          ],
        ),
        const SizedBox(height: 10),
        Text(
          _count == 0
              ? 'Geen transacties gevonden.'
              : '${_count == 1 ? '1 transactie' : '$_count transacties'} · bij ${bankMoneyCents(_received)} · af ${bankMoneyCents(_spent)}',
          key: const ValueKey('rekening-samenvatting'),
          style: theme.textTheme.bodySmall,
        ),
        const SizedBox(height: 4),
      ],
    );
  }

  Widget _row(_Item item) {
    final theme = Theme.of(context);
    final muted = theme.colorScheme.onSurfaceVariant;
    if (item.isMonth) {
      return Padding(
        padding: const EdgeInsets.only(top: 20, bottom: 4),
        child: Row(
          children: [
            Expanded(
              child: Text(
                item.label[0].toUpperCase() + item.label.substring(1),
                style: theme.textTheme.titleMedium?.copyWith(
                  fontWeight: FontWeight.w700,
                ),
              ),
            ),
            Text(
              'bij ${bankMoneyCents(item.received)} · af ${bankMoneyCents(item.spent)}',
              style: theme.textTheme.bodySmall?.copyWith(
                color: muted,
                fontFeatures: _figures,
              ),
            ),
          ],
        ),
      );
    }
    final t = item.tx;
    if (t == null) {
      return Container(
        margin: const EdgeInsets.only(top: 8),
        padding: const EdgeInsets.symmetric(vertical: 6, horizontal: 12),
        decoration: BoxDecoration(
          color: theme.colorScheme.surfaceContainerHighest.withValues(
            alpha: 0.5,
          ),
          borderRadius: BorderRadius.circular(8),
        ),
        child: Row(
          children: [
            Expanded(
              child: Text(
                item.label[0].toUpperCase() + item.label.substring(1),
                style: theme.textTheme.labelLarge,
              ),
            ),
            if (item.balance != null)
              Text(
                'Saldo ${bankMoneyCents(item.balance!)}',
                style: theme.textTheme.bodySmall?.copyWith(
                  color: muted,
                  fontFeatures: _figures,
                ),
              ),
          ],
        ),
      );
    }
    final details = [
      widget.categories[t.category] ?? t.category,
      if (_selected == null && _accounts.length > 1) _accountName(t.accountId),
      if (t.description.isNotEmpty) t.description,
    ].join(' · ');
    return InkWell(
      key: ValueKey('transactie-${t.id}'),
      onTap: () => _open(t),
      borderRadius: BorderRadius.circular(8),
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: 10, horizontal: 12),
        child: Row(
          children: [
            _avatar(t, 40),
            const SizedBox(width: 14),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    _title(t),
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: theme.textTheme.bodyLarge?.copyWith(
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                  Text(
                    details,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: theme.textTheme.bodySmall?.copyWith(color: muted),
                  ),
                ],
              ),
            ),
            const SizedBox(width: 12),
            Text(
              _signed(t.cents),
              style: theme.textTheme.bodyLarge?.copyWith(
                fontWeight: FontWeight.w600,
                color: t.cents > 0 ? _green : null,
                fontFeatures: _figures,
              ),
            ),
          ],
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    if (_loading) return const Center(child: CircularProgressIndicator());
    if (_error != null) {
      return Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(_error!),
            TextButton(onPressed: _load, child: const Text('Opnieuw proberen')),
          ],
        ),
      );
    }
    if (_accounts.isEmpty) {
      return const Center(
        child: Text(
          'Er is nog geen rekening gekoppeld. Koppel er een bij Instellingen.',
        ),
      );
    }
    return LayoutBuilder(
      builder: (context, constraints) {
        final wide = constraints.maxWidth >= 900;
        final cards = _cards();
        final list = SliverList.builder(
          itemCount: _items.length,
          itemBuilder: (context, index) => _row(_items[index]),
        );
        if (wide) {
          return Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              SizedBox(
                width: 320,
                child: ListView.separated(
                  itemCount: cards.length,
                  separatorBuilder: (_, _) => const SizedBox(height: 12),
                  itemBuilder: (_, index) => cards[index],
                ),
              ),
              const SizedBox(width: 24),
              Expanded(
                child: RefreshIndicator(
                  onRefresh: _load,
                  child: CustomScrollView(
                    slivers: [
                      SliverToBoxAdapter(child: _filters()),
                      list,
                      const SliverToBoxAdapter(child: SizedBox(height: 32)),
                    ],
                  ),
                ),
              ),
            ],
          );
        }
        return RefreshIndicator(
          onRefresh: _load,
          child: CustomScrollView(
            slivers: [
              SliverToBoxAdapter(
                child: SingleChildScrollView(
                  scrollDirection: Axis.horizontal,
                  child: IntrinsicHeight(
                    child: Row(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        for (final card in cards)
                          Padding(
                            padding: const EdgeInsets.only(right: 12),
                            child: SizedBox(width: 270, child: card),
                          ),
                      ],
                    ),
                  ),
                ),
              ),
              const SliverToBoxAdapter(child: SizedBox(height: 16)),
              SliverToBoxAdapter(child: _filters()),
              list,
              const SliverToBoxAdapter(child: SizedBox(height: 32)),
            ],
          ),
        );
      },
    );
  }
}
