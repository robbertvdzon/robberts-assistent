import 'package:flutter/material.dart';
import 'api_client.dart';

class McpConnectionsScreen extends StatefulWidget {
  const McpConnectionsScreen({super.key, required this.api});
  final ApiClient api;
  @override
  State<McpConnectionsScreen> createState() => _McpConnectionsScreenState();
}

class _McpConnectionsScreenState extends State<McpConnectionsScreen> {
  List<Map<String, dynamic>>? _connections;
  String? _error;
  bool _busy = false;
  static const _rights = {
    'notes:read': 'Notities lezen',
    'notes:write': 'Notities wijzigen',
    'bank:read': 'Bankrekeningen en transacties lezen',
    'chat:read': 'Assistentgesprekken lezen',
    'chat:write': 'Assistentopdrachten uitvoeren',
  };
  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final result = await widget.api.mcpConnections();
      if (mounted) setState(() => _connections = result);
    } catch (_) {
      if (mounted) {
        setState(
          () => _error =
              'Toegang kon niet worden opgehaald. Controleer of de ChatGPT-koppeling is ingesteld en je bent aangemeld als eigenaar.',
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _revoke(Map<String, dynamic> connection) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('ChatGPT-toegang intrekken?'),
        content: const Text(
          'Deze verbinding kan daarna geen gegevens meer ophalen of opdrachten uitvoeren. Je kunt later opnieuw koppelen.',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Annuleren'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('Intrekken'),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;
    setState(() => _busy = true);
    try {
      await widget.api.revokeMcpConnection(connection['id'] as String);
      await _load();
    } catch (_) {
      if (mounted) {
        setState(() {
          _busy = false;
          _error = 'Intrekken mislukt. Probeer opnieuw.';
        });
      }
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(
      title: const Text('ChatGPT-toegang'),
      actions: [
        IconButton(
          onPressed: _busy ? null : _load,
          icon: const Icon(Icons.refresh),
          tooltip: 'Vernieuwen',
        ),
      ],
    ),
    body: ListView(
      padding: const EdgeInsets.all(16),
      children: [
        const Text(
          'Hier zie je welke rechten je aan ChatGPT hebt gegeven. Resultaten kunnen in je ChatGPT-gesprekken terechtkomen. Intrekken stopt nieuwe toegang; een al gestarte opdracht kan nog doorlopen.',
        ),
        const SizedBox(height: 16),
        if (_busy) const LinearProgressIndicator(),
        if (_error != null)
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 16),
            child: Text(_error!),
          ),
        if (_connections?.isEmpty == true)
          const Text('Geen actieve verbindingen.'),
        for (final connection in _connections ?? <Map<String, dynamic>>[])
          Card(
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    connection['client'] as String? ?? 'ChatGPT',
                    style: Theme.of(context).textTheme.titleMedium,
                  ),
                  for (final scope in connection['scopes'] as List? ?? [])
                    Text(_rights[scope] ?? scope.toString()),
                  Text('Geldig tot: ${connection['expiresAt'] ?? 'onbekend'}'),
                  TextButton(
                    onPressed: _busy ? null : () => _revoke(connection),
                    child: const Text('Toegang intrekken'),
                  ),
                ],
              ),
            ),
          ),
      ],
    ),
  );
}
