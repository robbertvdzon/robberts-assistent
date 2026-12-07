import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:robberts_assistent/api_client.dart';
import 'package:robberts_assistent/weight_screen.dart';

class _FakeApiClient extends ApiClient {
  final asked = <int>[];
  List<WeightEntry> points = [
    WeightEntry(date: DateTime(2026, 11, 28), weightKg: 82.4, trendKg: 82.3),
    WeightEntry(
      date: DateTime(2026, 12, 1),
      weightKg: 84.1,
      trendKg: 82.1,
      outlier: true,
    ),
    WeightEntry(date: DateTime(2026, 12, 5), weightKg: 81.8, trendKg: 81.9),
  ];

  @override
  Future<List<WeightEntry>> getWeights({int days = 365}) async {
    asked.add(days);
    return points;
  }
}

void main() {
  testWidgets('gewicht toont samenvatting, grafiek en tabel met de piek', (
    tester,
  ) async {
    final api = _FakeApiClient();
    await tester.pumpWidget(MaterialApp(home: WeightScreen(api: api)));
    await tester.pumpAndSettle();

    expect(api.asked, [183]);
    expect(find.text('81,8 kg'), findsOneWidget); // laatste weging
    expect(find.text('81,9 kg'), findsOneWidget); // trend nu
    expect(find.text('−0,4 kg'), findsOneWidget); // trend sinds 28 nov
    expect(find.byKey(const Key('weight-chart')), findsOneWidget);
    expect(find.text('Piek, telt niet mee'), findsOneWidget);
    // Tabel: nieuwste eerst, met het verschil tegenover de vorige weging.
    expect(find.text('5 dec 2026'), findsOneWidget);
    expect(find.text('1 dec 2026 · piek'), findsOneWidget);
    expect(find.text('84,1'), findsOneWidget);
    expect(find.text('−2,3'), findsOneWidget);
    expect(find.text('+1,7'), findsOneWidget);

    await tester.tapAt(tester.getCenter(find.byKey(const Key('weight-chart'))));
    await tester.pump();
    expect(
      find.text(
        '1 dec 2026: 84,1 kg · trend 82,1 kg · piek, telt niet mee in de trend',
      ),
      findsOneWidget,
    );
  });

  testWidgets('een andere periode haalt de wegingen opnieuw op', (
    tester,
  ) async {
    final api = _FakeApiClient()..points = [];
    await tester.pumpWidget(MaterialApp(home: WeightScreen(api: api)));
    await tester.pumpAndSettle();
    expect(find.textContaining('nog geen gewicht ingevuld'), findsOneWidget);

    await tester.tap(find.text('Alles'));
    await tester.pumpAndSettle();
    expect(api.asked, [183, 3660]);
  });
}
