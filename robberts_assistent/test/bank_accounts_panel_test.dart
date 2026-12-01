import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:robberts_assistent/api_client.dart';
import 'package:robberts_assistent/bank_accounts_panel.dart';

class _Api extends ApiClient {
  final writes = <String>[];
  bool balances = true;

  Map<String, dynamic> _tx(
    String id,
    String account,
    String date,
    num amount,
    String name, {
    String category = 'GROCERIES',
    String iban = '',
  }) => {
    'id': id,
    'accountId': account,
    'date': date,
    'amount': amount,
    'counterparty': name,
    'counterpartyIban': iban,
    'description': 'Omschrijving $id',
    'category': category,
  };

  @override
  Future<Map<String, dynamic>> getJson(String path) async => {
    'accounts': [
      {
        'id': 'a',
        'iban': 'NL00TEST0000000001',
        'name': 'Betaalrekening',
        'balance': balances ? 100 : null,
      },
      {
        'id': 'b',
        'iban': 'NL00TEST0000000002',
        'name': 'Spaarrekening',
        'balance': balances ? 500 : null,
      },
    ],
    'transactions': [
      _tx('t1', 'a', '2026-12-01', -10, 'Testwinkel'),
      _tx(
        't2',
        'a',
        '2026-11-30',
        -50,
        'Eigen naam',
        category: 'INTERNAL',
        iban: 'NL00TEST0000000002',
      ),
      _tx(
        't3',
        'b',
        '2026-11-30',
        50,
        'Eigen naam',
        category: 'INTERNAL',
        iban: 'NL00TEST0000000001',
      ),
      _tx('t4', 'a', '2026-11-28', 200, 'Werkgever Test', category: 'INCOME'),
    ],
  };

  @override
  Future<Map<String, dynamic>> putJson(
    String path, [
    Map<String, dynamic> body = const {},
  ]) async {
    writes.add('$path:${body['category']}');
    return {'saved': true};
  }
}

Future<_Api> _pump(WidgetTester tester, {bool balances = true}) async {
  await tester.binding.setSurfaceSize(const Size(1100, 1400));
  addTearDown(() => tester.binding.setSurfaceSize(null));
  final api = _Api()..balances = balances;
  await tester.pumpWidget(
    MaterialApp(
      home: Scaffold(
        body: BankAccountsPanel(
          api: api,
          categories: const {
            'GROCERIES': 'Boodschappen',
            'EXTRA': 'Overig / extra',
            'INTERNAL': 'Interne overboeking',
            'INCOME': 'Inkomsten',
          },
          today: DateTime(2026, 12, 1),
        ),
      ),
    ),
  );
  await tester.pumpAndSettle();
  return api;
}

String _summary(WidgetTester tester) => tester
    .widget<Text>(find.byKey(const ValueKey('rekening-samenvatting')))
    .data!;

void main() {
  testWidgets('alle rekeningen samen tellen eigen overboekingen niet mee', (
    tester,
  ) async {
    await _pump(tester);
    expect(find.text('€ 600,00'), findsOneWidget);
    expect(_summary(tester), '4 transacties · bij € 200,00 · af € 10,00');
    expect(find.text('Vandaag'), findsOneWidget);
    expect(find.text('Saldo € 600,00'), findsOneWidget);
    expect(find.text('Naar Spaarrekening'), findsOneWidget);
    expect(find.text('Van Betaalrekening'), findsOneWidget);
  });

  testWidgets('één rekening toont eigen transacties en saldo per dag', (
    tester,
  ) async {
    await _pump(tester);
    await tester.tap(find.byKey(const ValueKey('rekening-a')));
    await tester.pumpAndSettle();
    expect(_summary(tester), '3 transacties · bij € 200,00 · af € 60,00');
    expect(find.text('Van Betaalrekening'), findsNothing);
    // Saldo nu 100; vóór de betaling van vandaag 110, vóór de overboeking 160.
    expect(find.text('Saldo € 100,00'), findsOneWidget);
    expect(find.text('Saldo € 110,00'), findsOneWidget);
    expect(find.text('Saldo € 160,00'), findsOneWidget);
  });

  testWidgets('zoeken en bij/af filteren de lijst', (tester) async {
    await _pump(tester);
    await tester.enterText(
      find.byKey(const ValueKey('rekening-zoeken')),
      'werkgever',
    );
    await tester.pumpAndSettle();
    expect(_summary(tester), '1 transactie · bij € 200,00 · af € 0,00');
    await tester.tap(find.text('Af'));
    await tester.pumpAndSettle();
    expect(_summary(tester), 'Geen transacties gevonden.');
  });

  testWidgets('zonder saldo blijft het overzicht bruikbaar', (tester) async {
    await _pump(tester, balances: false);
    expect(find.text('Saldo onbekend'), findsNWidgets(3));
    expect(find.textContaining('Saldo €'), findsNothing);
    expect(find.text('Testwinkel'), findsOneWidget);
  });

  testWidgets('categorie wijzigen vanuit de transactie', (tester) async {
    final api = await _pump(tester);
    await tester.tap(find.byKey(const ValueKey('transactie-t1')));
    await tester.pumpAndSettle();
    expect(find.text('Omschrijving t1'), findsWidgets);
    await tester.tap(find.text('Categorie wijzigen'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Overig / extra'));
    await tester.pumpAndSettle();
    expect(api.writes, [
      '/api/v1/banking/month/2026-12/transactions/t1/category:EXTRA',
    ]);
    expect(find.textContaining('Overig / extra · '), findsOneWidget);
  });
}
