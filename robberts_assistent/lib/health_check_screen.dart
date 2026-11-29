import 'package:flutter/material.dart';

import 'api_client.dart';
import 'app_logo.dart';
import 'section_heading.dart';
import 'solar_screen.dart';
import 'status_pill.dart';

/// 'Health check'-scherm: toont uitsluitend de systeemstatus-sectie (`key == 'system-status'`)
/// van `GET /api/v1/briefing/health` — per onderdeel (zonnepanelen, backups, OpenShift,
/// robotmaaier, Software Factory) een duidelijke kop met daaronder de ruwe, niet-AI-samengevatte
/// statusregel(s) die de backend al berekent (`SystemStatusSectionProvider`'s
/// `BriefingItem.heading`/`text`), in bullet-vorm. Alle tekst is selecteerbaar (`SelectableText`)
/// zodat Robbert statusregels kan kopiëren. Sinds SF-1275 heeft dit scherm een eigen cache/
/// `updatedAt`, los van `SummaryScreen`'s Upcoming-briefing: verversen hier raakt de Upcoming-tab
/// niet en andersom (zie `ApiClient.getHealthCheck`/`refreshHealthCheck`).
class HealthCheckScreen extends StatefulWidget {
  const HealthCheckScreen({super.key, required this.api});

  final ApiClient api;

  @override
  State<HealthCheckScreen> createState() => _HealthCheckScreenState();
}

class _HealthCheckScreenState extends State<HealthCheckScreen> {
  BriefingData? _data;
  String? _error;
  bool _refreshing = false;

  /// De grafiek van de zonnepanelen komt los binnen; zonder blijft de kaart gewoon tekst.
  SolarOverview? _solar;

  /// Updates van de cluster komen ook los binnen; zonder ontbreekt alleen de updateknop.
  OpenShiftUpdate? _update;
  bool _startingUpdate = false;

  @override
  void initState() {
    super.initState();
    _load();
    _loadSolar();
    _loadUpdate();
  }

  Future<void> _loadUpdate() async {
    try {
      final update = await widget.api.getOpenShiftUpdate();
      if (mounted) setState(() => _update = update);
    } catch (_) {
      // De statusregels staan er al; alleen de updateknop ontbreekt dan.
    }
  }

  Future<void> _startUpdate(String version) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text('OpenShift updaten naar $version?'),
        content: const Text(
          'De cluster voert de update zelf uit en herstart daarbij. Alle apps, '
          'ook deze, zijn dan een tijd niet bereikbaar. Een gestarte update kun '
          'je hier niet afbreken.',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(context).pop(false),
            child: const Text('Annuleren'),
          ),
          FilledButton(
            onPressed: () => Navigator.of(context).pop(true),
            child: const Text('Ja, updaten'),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;
    setState(() => _startingUpdate = true);
    String? failure;
    try {
      final result = await widget.api.startOpenShiftUpdate(version);
      failure = result.error;
      if (mounted) setState(() => _update = result);
    } catch (e) {
      failure = e.toString();
    }
    if (!mounted) return;
    setState(() => _startingUpdate = false);
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(
          failure == null
              ? 'Update naar $version is gestart.'
              : 'Update starten mislukt: $failure',
        ),
      ),
    );
  }

  /// Onder de OpenShift-kaart: een lopende update, of de knop om de nieuwste te starten.
  List<Widget> _updateWidgets(OpenShiftUpdate update) {
    final theme = Theme.of(context);
    if (update.updating) {
      return [
        const SizedBox(height: 12),
        Text(
          'Update naar ${update.targetVersion ?? 'nieuwe versie'} is bezig',
          style: theme.textTheme.titleSmall,
        ),
        if (update.progressMessage != null)
          Padding(
            padding: const EdgeInsets.only(top: 4),
            child: SelectableText(update.progressMessage!),
          ),
      ];
    }
    if (update.availableVersions.isEmpty) return const [];
    final newest = update.availableVersions.first;
    return [
      const SizedBox(height: 12),
      Text('Update beschikbaar: $newest', style: theme.textTheme.titleSmall),
      if (update.blockedReason != null)
        Padding(
          padding: const EdgeInsets.only(top: 4),
          child: SelectableText(
            'De cluster meldt een belemmering: ${update.blockedReason}',
            style: TextStyle(color: theme.colorScheme.error),
          ),
        ),
      const SizedBox(height: 8),
      Align(
        alignment: Alignment.centerLeft,
        child: FilledButton.icon(
          key: const ValueKey('openshift-update'),
          onPressed: _startingUpdate ? null : () => _startUpdate(newest),
          icon: const Icon(Icons.system_update_alt),
          label: Text(_startingUpdate ? 'Bezig…' : 'Updaten naar $newest'),
        ),
      ),
    ];
  }

  Future<void> _loadSolar() async {
    try {
      final solar = await widget.api.getSolar();
      if (mounted) setState(() => _solar = solar);
    } catch (_) {
      // De statusregels staan er al; alleen de grafiek ontbreekt dan.
    }
  }

  Future<void> _load() async {
    setState(() => _error = null);
    try {
      final data = await widget.api.getHealthCheck();
      if (mounted) setState(() => _data = data);
    } catch (e) {
      if (mounted) setState(() => _error = e.toString());
    }
  }

  Future<void> _refresh() async {
    setState(() => _refreshing = true);
    try {
      final data = await widget.api.refreshHealthCheck();
      if (mounted) setState(() => _data = data);
      _loadUpdate();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(
          context,
        ).showSnackBar(SnackBar(content: Text('Verversen mislukt: $e')));
      }
    } finally {
      if (mounted) setState(() => _refreshing = false);
    }
  }

  BriefingSection? _systemStatusSection() {
    final data = _data;
    if (data == null) return null;
    for (final section in data.sections) {
      if (section.key == 'system-status') return section;
    }
    return null;
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const AppHeaderTitle()),
      body: _buildBody(),
    );
  }

  Widget _buildBody() {
    if (_error != null) {
      return RefreshIndicator(
        onRefresh: _load,
        child: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            Text(
              'Health check',
              style: Theme.of(context).textTheme.headlineLarge,
            ),
            const SizedBox(height: 32),
            Center(
              child: Text(
                _error!,
                style: TextStyle(color: Theme.of(context).colorScheme.error),
              ),
            ),
          ],
        ),
      );
    }
    if (_data == null) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Padding(
            padding: const EdgeInsets.all(16),
            child: Text(
              'Health check',
              style: Theme.of(context).textTheme.headlineLarge,
            ),
          ),
          const Expanded(child: Center(child: CircularProgressIndicator())),
        ],
      );
    }
    final section = _systemStatusSection();
    final items = section?.items ?? [];
    return RefreshIndicator(
      onRefresh: _load,
      child: ListView(
        // Een eigen padding schakelt de automatische ruimte voor de navigatiebalk van het toestel
        // uit; zonder deze onderruimte valt de laatste kaart er half achter.
        padding: EdgeInsets.fromLTRB(
          16,
          16,
          16,
          24 + MediaQuery.viewPaddingOf(context).bottom,
        ),
        children: [
          Text(
            'Health check',
            style: Theme.of(context).textTheme.headlineLarge,
          ),
          const SizedBox(height: 4),
          _buildHeaderRow(_data!.updatedAt),
          const SizedBox(height: 8),
          if (items.any((item) => item.status != null)) ...[
            _buildSummary(items),
            const SizedBox(height: 12),
          ],
          if (items.isEmpty)
            const Padding(
              padding: EdgeInsets.only(top: 64),
              child: Center(child: Text('Geen systeemstatus beschikbaar.')),
            )
          else
            ...items.map(_buildItemCard),
        ],
      ),
    );
  }

  Widget _buildHeaderRow(DateTime updatedAt) {
    return Row(
      children: [
        Expanded(
          child: Text(
            'Bijgewerkt om ${_formatTime(updatedAt)}',
            style: Theme.of(context).textTheme.bodySmall,
          ),
        ),
        _refreshing
            ? const Padding(
                padding: EdgeInsets.all(8),
                child: SizedBox(
                  width: 20,
                  height: 20,
                  child: CircularProgressIndicator(strokeWidth: 2),
                ),
              )
            : IconButton(
                tooltip: 'Systeemstatus verversen',
                icon: const Icon(Icons.refresh),
                onPressed: _refresh,
              ),
      ],
    );
  }

  String _formatTime(DateTime at) =>
      '${at.hour.toString().padLeft(2, '0')}:${at.minute.toString().padLeft(2, '0')}';

  static StatusPillVariant _variant(BriefingStatus status) => switch (status) {
    BriefingStatus.goed => StatusPillVariant.good,
    BriefingStatus.letOp => StatusPillVariant.warning,
    BriefingStatus.niet => StatusPillVariant.critical,
  };

  /// In één oogopslag: is alles goed, en zo niet, welke onderdelen niet.
  Widget _buildSummary(List<BriefingItem> items) {
    final attention = items
        .where((i) => i.status != null && i.status != BriefingStatus.goed)
        .toList();
    final worst = attention.any((i) => i.status == BriefingStatus.niet)
        ? BriefingStatus.niet
        : attention.isEmpty
        ? BriefingStatus.goed
        : BriefingStatus.letOp;
    final (background, foreground, icon) = switch (worst) {
      BriefingStatus.goed => (
        const Color(0xFFE9F6E9),
        const Color(0xFF0A6D0A),
        Icons.check_circle_outline,
      ),
      BriefingStatus.letOp => (
        const Color(0xFFFDF3DF),
        const Color(0xFF8A5C05),
        Icons.error_outline,
      ),
      BriefingStatus.niet => (
        const Color(0xFFFBEAEA),
        const Color(0xFFA52C2C),
        Icons.warning_amber_outlined,
      ),
    };
    final text = attention.isEmpty
        ? 'Alles in orde'
        : '${attention.length == 1 ? 'Eén onderdeel vraagt' : '${attention.length} onderdelen vragen'} '
              'aandacht: ${attention.map((i) => i.heading ?? '').join(', ')}';
    return Container(
      key: const ValueKey('health-summary'),
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: background,
        borderRadius: BorderRadius.circular(12),
      ),
      child: Row(
        children: [
          Icon(icon, color: foreground),
          const SizedBox(width: 10),
          Expanded(
            child: Text(
              text,
              style: TextStyle(color: foreground, fontWeight: FontWeight.w700),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildItemCard(BriefingItem item) {
    final solar = item.heading == 'Zonnepanelen' ? _solar : null;
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(
                  child: SectionHeading(item.heading ?? '', selectable: true),
                ),
                if (item.status != null)
                  StatusPill(variant: _variant(item.status!)),
              ],
            ),
            const SizedBox(height: 8),
            for (final line in item.text.split('\n'))
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 2),
                child: SelectableText('•  $line'),
              ),
            if (item.heading == 'OpenShift' && _update != null)
              ..._updateWidgets(_update!),
            if (solar != null && solar.days.isNotEmpty) ...[
              const SizedBox(height: 12),
              SolarChart(
                days: solar.days.length > 30
                    ? solar.days.sublist(solar.days.length - 30)
                    : solar.days,
              ),
              Align(
                alignment: Alignment.centerRight,
                child: TextButton(
                  onPressed: () => Navigator.of(context).push(
                    MaterialPageRoute(
                      builder: (_) =>
                          SolarScreen(api: widget.api, initial: solar),
                    ),
                  ),
                  child: const Text('Meer grafieken'),
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }
}
