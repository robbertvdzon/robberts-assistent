import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:robberts_assistent/api_client.dart';
import 'package:robberts_assistent/health_check_screen.dart';

final _fixedUpdatedAt = DateTime(2026, 7, 21, 17, 30);

class _FakeApiClient extends ApiClient {
  List<BriefingSection> sections = [];
  DateTime updatedAt = _fixedUpdatedAt;
  int refreshCalls = 0;
  bool refreshShouldThrow = false;
  // Zonder completer lost refreshHealthCheck meteen op — voor de spinner-test moet de aanroeper
  // zelf kunnen bepalen wanneer de refresh 'klaar' is, zodat de laad-state observeerbaar is.
  Completer<BriefingData>? refreshCompleter;

  OpenShiftUpdate update = const OpenShiftUpdate();
  String? startedVersion;

  @override
  Future<OpenShiftUpdate> getOpenShiftUpdate() async => update;

  @override
  Future<OpenShiftUpdate> startOpenShiftUpdate(String version) async {
    startedVersion = version;
    return OpenShiftUpdate(updating: true, targetVersion: version);
  }

  @override
  Future<BriefingData> getHealthCheck() async =>
      BriefingData(sections: sections, updatedAt: updatedAt);

  @override
  Future<BriefingData> refreshHealthCheck() {
    refreshCalls++;
    if (refreshShouldThrow) return Future.error(Exception('ververs-fout'));
    final completer = refreshCompleter;
    if (completer != null) return completer.future;
    return Future.value(BriefingData(sections: sections, updatedAt: updatedAt));
  }
}

class _FailingApiClient extends ApiClient {
  @override
  Future<BriefingData> getHealthCheck() async => throw Exception('kapot');
}

Widget _wrap(ApiClient api) => MaterialApp(
  home: Scaffold(body: HealthCheckScreen(api: api)),
);

void main() {
  testWidgets(
    'toont per onderdeel een kop met de ruwe statusregel(s) in selecteerbare tekst',
    (tester) async {
      final api = _FakeApiClient()
        ..sections = const [
          BriefingSection(
            key: 'system-status',
            title: 'Systeemstatus',
            text: 'AI-samenvatting die niet getoond moet worden.',
            items: [
              BriefingItem(
                text: 'huidig vermogen=100 W, gisteren opgewekt=12 kWh.',
                heading: 'Zonnepanelen',
              ),
              BriefingItem(
                text: '(nog geen koppeling, placeholder) geen fouten gemeld.',
                heading: 'Backups',
              ),
              BriefingItem(
                text:
                    'gezond=true, versie=4.16.3, beschikbare update=geen, gedegradeerde operators=geen.',
                heading: 'OpenShift',
              ),
              BriefingItem(
                text:
                    'Robotmaaier Maaier: activiteit=MAAIT, status=OK, errorCode=0, verbonden=true.',
                heading: 'Robotmaaier',
              ),
              BriefingItem(
                text: 'geen lopende of error-stories.',
                heading: 'Software Factory',
              ),
            ],
          ),
        ];

      await tester.pumpWidget(_wrap(api));
      await tester.pump();

      for (final heading in [
        'ZONNEPANELEN',
        'BACKUPS',
        'OPENSHIFT',
        'ROBOTMAAIER',
        'SOFTWARE FACTORY',
      ]) {
        expect(find.text(heading), findsOneWidget);
      }
      expect(find.textContaining('huidig vermogen=100 W'), findsOneWidget);
      expect(find.textContaining('gezond=true'), findsOneWidget);
      expect(
        find.textContaining('AI-samenvatting die niet getoond moet worden'),
        findsNothing,
      );

      expect(find.byType(SelectableText), findsWidgets);
    },
  );

  testWidgets('toont de updatedAt-tijdstip van de (gecachete) systeemstatus', (
    tester,
  ) async {
    final api = _FakeApiClient()..updatedAt = DateTime(2026, 7, 21, 9, 5);

    await tester.pumpWidget(_wrap(api));
    await tester.pump();

    expect(find.text('Bijgewerkt om 09:05'), findsOneWidget);
  });

  testWidgets(
    'reload-knop roept refreshHealthCheck aan en toont tijdens het laden een spinner',
    (tester) async {
      final completer = Completer<BriefingData>();
      final api = _FakeApiClient()..refreshCompleter = completer;

      await tester.pumpWidget(_wrap(api));
      await tester.pump();

      expect(find.byIcon(Icons.refresh), findsOneWidget);

      await tester.tap(find.byIcon(Icons.refresh));
      await tester.pump();

      // Tijdens het laden: geen indrukbare refresh-knop meer, wel een spinner.
      expect(find.byIcon(Icons.refresh), findsNothing);
      expect(find.byType(CircularProgressIndicator), findsWidgets);
      expect(api.refreshCalls, 1);

      completer.complete(
        BriefingData(sections: api.sections, updatedAt: api.updatedAt),
      );
      await tester.pumpAndSettle();

      expect(find.byIcon(Icons.refresh), findsOneWidget);
    },
  );

  testWidgets('reload-knop toont een foutmelding als refreshen mislukt', (
    tester,
  ) async {
    final api = _FakeApiClient()..refreshShouldThrow = true;

    await tester.pumpWidget(_wrap(api));
    await tester.pump();

    await tester.tap(find.byIcon(Icons.refresh));
    await tester.pumpAndSettle();

    expect(find.textContaining('Verversen mislukt'), findsOneWidget);
    expect(find.byIcon(Icons.refresh), findsOneWidget);
  });

  testWidgets('toont een melding als er geen systeemstatus-sectie is', (
    tester,
  ) async {
    final api = _FakeApiClient()..sections = const [];

    await tester.pumpWidget(_wrap(api));
    await tester.pump();

    expect(find.text('Geen systeemstatus beschikbaar.'), findsOneWidget);
  });

  testWidgets(
    'toont een foutmelding als het ophalen van de systeemstatus faalt',
    (tester) async {
      await tester.pumpWidget(_wrap(_FailingApiClient()));
      await tester.pump();

      expect(find.textContaining('kapot'), findsOneWidget);
    },
  );

  const openShiftSection = [
    BriefingSection(
      key: 'system-status',
      title: 'Systeemstatus',
      text: '',
      items: [BriefingItem(text: 'gezond=true.', heading: 'OpenShift')],
    ),
  ];

  testWidgets('een klaarstaande update is na bevestigen te starten', (
    tester,
  ) async {
    final api = _FakeApiClient()
      ..sections = openShiftSection
      ..update = const OpenShiftUpdate(
        currentVersion: '4.21.0',
        availableVersions: ['4.22.10', '4.22.9'],
      );
    await tester.pumpWidget(_wrap(api));
    await tester.pumpAndSettle();

    expect(find.text('Update beschikbaar: 4.22.10'), findsOneWidget);
    await tester.tap(find.byKey(const ValueKey('openshift-update')));
    await tester.pumpAndSettle();
    expect(api.startedVersion, isNull);

    await tester.tap(find.text('Ja, updaten'));
    await tester.pumpAndSettle();

    expect(api.startedVersion, '4.22.10');
    expect(find.text('Update naar 4.22.10 is bezig'), findsOneWidget);
    expect(find.byKey(const ValueKey('openshift-update')), findsNothing);
  });

  testWidgets('annuleren start geen update', (tester) async {
    final api = _FakeApiClient()
      ..sections = openShiftSection
      ..update = const OpenShiftUpdate(availableVersions: ['4.22.10']);
    await tester.pumpWidget(_wrap(api));
    await tester.pumpAndSettle();

    await tester.tap(find.byKey(const ValueKey('openshift-update')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Annuleren'));
    await tester.pumpAndSettle();
    expect(api.startedVersion, isNull);
  });

  testWidgets('zonder klaarstaande update is er geen knop', (tester) async {
    final none = _FakeApiClient()..sections = openShiftSection;
    await tester.pumpWidget(_wrap(none));
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('openshift-update')), findsNothing);
  });
}
