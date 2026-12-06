import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:robberts_assistent/api_client.dart';
import 'package:robberts_assistent/bank_category_panel.dart';
import 'package:robberts_assistent/bank_flow_panel.dart';
import 'package:robberts_assistent/bank_forecast_panel.dart';
import 'package:robberts_assistent/bank_outbox_panel.dart';
import 'package:robberts_assistent/bank_overview_panel.dart';

const _categories = {
  'GROCERIES': 'Boodschappen',
  'EXTRA': 'Overig / extra',
  'TRANSPORT': 'Vervoer',
  'REVIEW': 'Nog te beoordelen',
  'INTERNAL': 'Interne overboeking',
  'INCOME': 'Inkomsten',
};

Map<String, dynamic> _row(
  String id,
  String merchant,
  num amount,
  String source, {
  String ruleId = '',
}) => {
  'transaction': {
    'id': id,
    'accountId': 'pay',
    'date': '2026-11-0${id.length}',
    'counterparty': merchant,
    'description': 'Betaling $id',
    'amount': amount,
    'category': 'GROCERIES',
    'ruleId': ruleId,
  },
  'merchant': merchant,
  'vendorKey': 'v-$merchant',
  'canLearn': true,
  'source': source,
  'need': null,
  'needSource': '',
};

Map<String, dynamic> _flow(String summary) => {
  'category': 'CHARITY',
  'from': '2025-12',
  'to': '2026-11',
  'perMonth': 60,
  'forecastPerMonth': 68,
  'monthly': [
    {'name': 'Testfonds Zorg', 'perMonth': 20},
    {'name': 'Testfonds Natuur', 'perMonth': 15},
  ],
  'monthlyTotal': 35,
  'regular': [],
  'regularTotal': 0,
  'periodic': [
    {
      'name': 'Jaarclub Test',
      'everyMonths': 12,
      'nextMonth': '2027-03',
      'perMonth': 11,
      'amount': 132,
    },
  ],
  'periodicPerMonth': 11,
  'loose': [
    {
      'name': 'Eenmalig Testdoel',
      'count': 1,
      'last': '2026-10-20',
      'total': 50,
    },
  ],
  'looseCount': 1,
  'looseTotal': 50,
  'loosePerMonth': 4.17,
  'looseTypical': 0,
  'forecast': [
    {
      'month': '2027-03',
      'fixed': 35,
      'regular': 0,
      'periodic': 132,
      'loose': 0,
      'total': 167,
      'periodicNames': ['Jaarclub Test'],
    },
  ],
  'referenceModal': 30,
  'referenceHigh': 50,
  'referenceNote': '',
  'budget': 40,
  'budgetYear': 2027,
  'story': {
    'summary': summary,
    'generatedAt': summary.isEmpty ? null : '2026-11-30T05:30:00Z',
  },
  'tips': [
    {
      'title': 'Stop één fonds',
      'reasoning': 'Scheelt 15 euro.',
      'monthlySaving': 15,
      'status': 'NEW',
    },
  ],
};

class _Api extends ApiClient {
  final gets = <String>[];
  final posts = <(String, Map<String, dynamic>)>[];
  final puts = <(String, Map<String, dynamic>)>[];
  var rows = [
    _row('a', 'Supermarkt Test', -50, 'RULE', ruleId: 'r1'),
    _row('bb', 'Slijterij Test', -30, 'USER'),
    _row('ccc', 'Bakker Test', -20, 'AI'),
  ];
  String? shortfall = '2027-01-10';
  var mails = <Map<String, dynamic>>[];

  @override
  Future<Map<String, dynamic>> getJson(String path) async {
    gets.add(path);
    final uri = Uri.parse(path);
    if (uri.path.contains('/flow/')) return _flow('');
    if (uri.path.endsWith('/explore')) {
      return {
        'category': 'GROCERIES',
        'months': [
          {'month': '2026-10', 'net': 40},
          {'month': '2026-11', 'net': 60},
        ],
        'net': 100,
        'perMonth': 50,
        'count': rows.length,
        'sources': {'RULE': 1, 'USER': 1, 'AI': 1, 'AUTO': 0},
        'needTotals': {'NECESSARY': 50, 'MIDDLE': 0, 'LUXURY': 0, 'NONE': 50},
        'categoryNeed': null,
        'rows': rows,
        'rules': [
          {
            'id': 'r1',
            'text': 'Winkel supermarkt test',
            'count': 1,
            'net': 50,
            'builtin': false,
          },
        ],
        'vendors': [
          {
            'key': 'v-Slijterij Test',
            'name': 'Slijterij Test',
            'count': 1,
            'net': 30,
            'need': null,
            'effectiveNeed': null,
            'overrides': 0,
          },
        ],
        'suggestions': [],
      };
    }
    if (uri.path.endsWith('/compare')) {
      return {
        'rows': [
          {
            'category': 'GROCERIES',
            'label': 'Boodschappen',
            'perMonth': 50,
            'needs': {'NECESSARY': 25, 'MIDDLE': 0, 'LUXURY': 0, 'NONE': 25},
            'referenceModal': 390,
            'referenceHigh': 520,
            'referenceNote': 'voeding',
            'monthly': [20, 40, 60, 80, 300],
            'min': 20,
            'max': 300,
            'typical': 60,
            'budget': 45,
            'justification': {'note': '', 'verdict': ''},
            'tips': [
              {
                'id': 't1',
                'title': 'Minder bezorgen',
                'reasoning': 'Scheelt bezorgkosten.',
                'monthlySaving': 15,
                'status': 'NEW',
              },
            ],
          },
        ],
        'total': 50,
        'referenceSource': 'Nibud',
        'adoptedSaving': 0,
        'budgetYear': 2027,
      };
    }
    if (uri.path.endsWith('/forecast')) {
      final points = [
        {'date': '2026-12-05', 'balance': 6000},
        {'date': '2026-12-06', 'balance': 5800},
      ];
      return {
        'days': 90,
        'buffer': 2000,
        'accounts': [
          {
            'id': 'pay',
            'name': 'Betaalrekening',
            'balance': 5800,
            'history': points,
            'forecast': points,
            'lowest': {'date': '2027-01-20', 'balance': 1200},
          },
        ],
        'totalHistory': points,
        'totalForecast': [
          {'date': '2026-12-07', 'balance': 5600},
          {'date': '2027-01-20', 'balance': 1200},
        ],
        'events': [
          {
            'date': '2026-12-20',
            'accountId': 'pay',
            'title': 'Wintersport',
            'source': 'HOLIDAY',
            'amount': -3000,
          },
        ],
        'recurring': [
          {
            'key': 'rec-1',
            'accountId': 'pay',
            'title': 'Dagelijkse overboeking',
            'kind': 'DAILY',
            'amount': -150,
            'day': null,
            'enabled': true,
            'internal': true,
          },
        ],
        'sweeps': [
          {
            'key': 'sweep:pay',
            'accountId': 'pay',
            'threshold': 1000,
            'targetAccountId': null,
            'seen': 12,
            'enabled': true,
          },
        ],
        'invoiceOwners': [],
        'shortfallDate': shortfall,
        'lowest': {'date': '2027-01-20', 'balance': 1200},
        'needed': 800,
        'warnings': [],
        'settings': {
          'buffer': 2000,
          'disabled': ['source:estimate'],
          'invoiceAccounts': {},
          'planAccountId': '',
        },
      };
    }
    if (uri.path.endsWith('/outbox')) {
      return {
        'mails': mails,
        'recipients': ['Robbert', 'Karen'],
      };
    }
    if (uri.path.endsWith('/rules')) return {'rules': []};
    return {};
  }

  @override
  Future<Map<String, dynamic>> postJson(
    String path, [
    Map<String, dynamic> body = const {},
  ]) async {
    posts.add((path, body));
    if (path.contains('/flow/')) return _flow('Vooral vaste donaties.');
    if (path.endsWith('/move')) {
      final ids = [for (final t in body['transactions'] as List) t['id']];
      rows = rows
          .where((r) => !ids.contains((r['transaction'] as Map)['id']))
          .toList();
      return {'count': ids.length};
    }
    if (path.contains('/outbox')) {
      final mail = {
        'id': 'm1',
        'month': '2026-11',
        'subject': 'Uitgaven november 2026: € 75, € 25 boven budget',
        'recipients': ['Robbert', 'Karen'],
        'spent': 75,
        'budget': 50,
        'needs': {'NECESSARY': 50, 'MIDDLE': 0, 'LUXURY': 25, 'NONE': 0},
        'categories': [
          {'label': 'Boodschappen', 'spent': 75, 'budget': 50},
        ],
        'highlights': ['Grootste uitgave: Supermarkt Test.'],
        'outlook': 'Het totaal blijft boven € 2.000.',
        'reviewCount': 2,
        'text': 'Uitgaven november 2026',
      };
      mails = [mail];
      return mail;
    }
    return {};
  }

  @override
  Future<Map<String, dynamic>> putJson(
    String path, [
    Map<String, dynamic> body = const {},
  ]) async {
    puts.add((path, body));
    return {};
  }
}

Future<void> _pump(
  WidgetTester tester,
  Widget child, {
  bool scroll = false,
}) async {
  await tester.binding.setSurfaceSize(const Size(1300, 1400));
  addTearDown(() => tester.binding.setSurfaceSize(null));
  await tester.pumpWidget(
    MaterialApp(
      home: Scaffold(
        body: Padding(
          padding: const EdgeInsets.all(16),
          child: scroll ? SingleChildScrollView(child: child) : child,
        ),
      ),
    ),
  );
  await tester.pumpAndSettle();
}

void main() {
  final now = DateTime(2026, 12, 6);

  test('periode van vijf maanden loopt tot en met de vorige maand', () {
    final period = BankPeriod.preset('5', now);
    expect(period.from, '2026-07');
    expect(period.to, '2026-11');
    expect(BankPeriod.preset('year', now).query, 'from=2026-01&to=2026-12');
  });

  testWidgets('toont herkomst per boeking en verplaatst de selectie', (
    tester,
  ) async {
    final api = _Api();
    await _pump(
      tester,
      BankCategoryPanel(
        api: api,
        categories: _categories,
        accounts: const [
          {'id': 'pay', 'name': 'Betaalrekening'},
        ],
        now: now,
      ),
    );
    expect(
      api.gets,
      contains(
        '/api/v1/banking/explore?category=GROCERIES&from=2026-07&to=2026-11',
      ),
    );
    expect(find.text('Regel: Winkel supermarkt test'), findsOneWidget);
    expect(find.text('Handmatig'), findsOneWidget);
    expect(find.text('1 via regel · 1 handmatig · 1 AI'), findsOneWidget);

    await tester.tap(find.text('Slijterij Test'));
    await tester.pumpAndSettle();
    expect(find.text('1 geselecteerd · € 30,00'), findsOneWidget);
    await tester.tap(find.text('Verplaats naar…'));
    await tester.pumpAndSettle();
    expect(find.textContaining('Interne overboeking'), findsOneWidget);
    await tester.tap(find.text('1  Overig / extra'));
    await tester.pumpAndSettle();
    expect(api.posts.single.$1, '/api/v1/banking/move');
    expect(api.posts.single.$2, {
      'category': 'EXTRA',
      'scope': 'ONLY',
      'transactions': [
        {'month': '2026-11', 'id': 'bb'},
      ],
    });
    expect(find.text('Slijterij Test'), findsNothing);
    expect(
      find.text('1 boeking verplaatst naar Overig / extra.'),
      findsOneWidget,
    );

    // Ongedaan maken zet de boeking terug in de oude categorie.
    await tester.tap(find.text('Ongedaan maken'));
    await tester.pumpAndSettle();
    expect(api.posts.last.$2['category'], 'GROCERIES');
    expect(tester.takeException(), isNull);
  });

  testWidgets('label per aanbieder en tip meenemen worden opgeslagen', (
    tester,
  ) async {
    final api = _Api();
    await _pump(
      tester,
      BankCategoryPanel(
        api: api,
        categories: _categories,
        accounts: const [],
        now: now,
      ),
    );
    await tester.tap(find.text('Noodzaak of luxe'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Luxe').last);
    await tester.pumpAndSettle();
    expect(api.puts.single.$1, '/api/v1/banking/needs');
    expect(api.puts.single.$2, {
      'need': 'LUXURY',
      'vendorKey': 'v-Slijterij Test',
    });

    await tester.tap(find.text('Vergelijken en tips'));
    await tester.pumpAndSettle();
    expect(find.textContaining('tegenover € 520,00'), findsOneWidget);
    await tester.ensureVisible(find.text('Meenemen in budget'));
    await tester.tap(find.text('Meenemen in budget'));
    await tester.pumpAndSettle();
    expect(api.puts.last.$1, '/api/v1/banking/tips/GROCERIES/t1');
    expect(api.puts.last.$2, {'status': 'ADOPTED'});
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'prognose waarschuwt bij een tekort en bewaart een uitgezette bron',
    (tester) async {
      final api = _Api();
      await _pump(tester, BankForecastPanel(api: api), scroll: true);
      expect(
        find.textContaining('Tekort verwacht: rond 10 jan'),
        findsOneWidget,
      );
      expect(find.textContaining('er is € 800,00 extra nodig'), findsOneWidget);
      expect(
        find.textContaining('Betaalrekening: boven € 1.000,00 naar'),
        findsOneWidget,
      );
      expect(find.textContaining('Wintersport · vakantie'), findsOneWidget);
      await tester.tap(find.widgetWithText(FilterChip, 'Losse uitgaven'));
      await tester.pumpAndSettle();
      expect(api.puts.single.$1, '/api/v1/banking/forecast/settings');
      expect(
        api.puts.single.$2['disabled'],
        unorderedEquals(['source:estimate', 'source:variable']),
      );
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets('periode-overzicht toont min, max, budget en wat er te winnen is', (
    tester,
  ) async {
    final api = _Api();
    String? opened;
    await _pump(
      tester,
      BankOverviewPanel(api: api, now: now, onCategory: (c) => opened = c),
      scroll: true,
    );
    expect(
      api.gets,
      contains('/api/v1/banking/compare?from=2025-12&to=2026-11'),
    );
    expect(find.text('Budget 2027'), findsOneWidget);
    expect(find.text('€ 20,00'), findsOneWidget);
    expect(find.text('€ 300,00'), findsOneWidget);
    // Gemiddelde 50 tegenover budget 45: vijf euro te winnen, ook in het totaal.
    expect(find.text('€ 5,00'), findsNWidgets(2));
    await tester.tap(find.text('Zonder uitschieters').first);
    await tester.pumpAndSettle();
    expect(find.text('€ 15,00'), findsNWidgets(2));
    await tester.tap(find.text('t.o.v. referentie'));
    await tester.pumpAndSettle();
    expect(find.text('binnen doel'), findsOneWidget);
    await tester.tap(find.text('Boodschappen'));
    expect(opened, 'GROCERIES');
    expect(tester.takeException(), isNull);
  });

  testWidgets('outbox maakt de mail over de vorige maand en toont hem', (
    tester,
  ) async {
    final api = _Api();
    await _pump(tester, BankOutboxPanel(api: api, now: now), scroll: true);
    expect(find.text('Er staan nog geen mails in de outbox.'), findsOneWidget);
    await tester.tap(find.text('Maak mail voor deze maand'));
    await tester.pumpAndSettle();
    expect(api.posts.single.$1, '/api/v1/banking/outbox?month=2026-11');
    expect(
      find.text('Onderwerp: Uitgaven november 2026: € 75, € 25 boven budget'),
      findsOneWidget,
    );
    expect(find.textContaining('staat klaar, niet verstuurd'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('waar gaat het heen toont vast, periodiek, los en de AI-knop', (
    tester,
  ) async {
    final api = _Api();
    await _pump(
      tester,
      BankFlowPanel(api: api, category: 'CHARITY'),
      scroll: true,
    );
    expect(api.gets.single, '/api/v1/banking/flow/CHARITY');
    expect(find.text('€ 35,00 per maand'), findsOneWidget);
    expect(find.text('Testfonds Natuur'), findsOneWidget);
    expect(
      find.textContaining('elk jaar, volgende in maart 2027'),
      findsOneWidget,
    );
    expect(find.text('Eenmalig Testdoel'), findsOneWidget);
    expect(find.text('met Jaarclub Test'), findsOneWidget);
    expect(find.text('verwachting € 28,00 hoger'), findsOneWidget);
    expect(find.textContaining('nog geen samenvatting'), findsOneWidget);

    await tester.tap(find.text('Nu bijwerken met AI'));
    await tester.pumpAndSettle();
    expect(api.posts.single.$1, '/api/v1/banking/flow/CHARITY');
    expect(find.text('Vooral vaste donaties.'), findsOneWidget);
    expect(find.textContaining('Bijgewerkt op 30-11-2026'), findsOneWidget);
  });
}
