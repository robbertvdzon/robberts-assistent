import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:robberts_assistent/api_client.dart';
import 'package:robberts_assistent/mcp_connections_screen.dart';

class _Api extends ApiClient {
  bool revoked = false;
  @override
  Future<List<Map<String, dynamic>>> mcpConnections() async => revoked
      ? []
      : [
          {
            'id': 'test-grant',
            'client': 'ChatGPT',
            'scopes': ['bank:read'],
            'expiresAt': '2026-12-09',
          },
        ];
  @override
  Future<void> revokeMcpConnection(String id) async {
    revoked = true;
  }
}

void main() {
  testWidgets('rechten zijn zichtbaar en intrekken vereist een bewuste keuze', (
    tester,
  ) async {
    final api = _Api();
    await tester.pumpWidget(MaterialApp(home: McpConnectionsScreen(api: api)));
    await tester.pumpAndSettle();
    expect(find.text('Bankrekeningen en transacties lezen'), findsOneWidget);
    await tester.tap(find.text('Toegang intrekken'));
    await tester.pumpAndSettle();
    expect(api.revoked, isFalse);
    await tester.tap(find.text('Annuleren'));
    await tester.pumpAndSettle();
    expect(api.revoked, isFalse);
    await tester.tap(find.text('Toegang intrekken'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Intrekken'));
    await tester.pumpAndSettle();
    expect(api.revoked, isTrue);
    expect(find.text('Geen actieve verbindingen.'), findsOneWidget);
  });
}
