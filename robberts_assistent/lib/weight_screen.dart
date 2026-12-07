import 'dart:math' as math;

import 'package:flutter/material.dart';

import 'api_client.dart';
import 'food_screen.dart' show showWeightSheet;

const _monthNames = [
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

String _kg(double v) => v.toStringAsFixed(1).replaceAll('.', ',');
String _signed(double v) =>
    '${v < -0.049
        ? '−'
        : v > 0.049
        ? '+'
        : ''}${_kg(v.abs())}';
String _date(DateTime d, {bool year = true}) =>
    '${d.day} ${_monthNames[d.month - 1]}${year ? ' ${d.year}' : ''}';

/// Alle wegingen als grafiek en tabel. In de grafiek zijn de echte metingen met elkaar verbonden;
/// de dikke lijn is de trend, waarin pieken niet meetellen.
class WeightScreen extends StatefulWidget {
  const WeightScreen({super.key, required this.api});

  final ApiClient api;

  @override
  State<WeightScreen> createState() => _WeightScreenState();
}

class _WeightScreenState extends State<WeightScreen> {
  static const _periods = {
    92: '3 mnd',
    183: '6 mnd',
    365: '1 jaar',
    3660: 'Alles',
  };

  int _days = 183;
  List<WeightEntry>? _points;
  String? _error;
  int? _selected;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    final days = _days;
    try {
      final points = await widget.api.getWeights(days: days);
      if (!mounted || days != _days) return;
      setState(() {
        _points = points;
        _error = null;
        _selected = null;
      });
    } catch (_) {
      if (!mounted || days != _days) return;
      setState(() => _error = 'De wegingen konden niet worden geladen.');
    }
  }

  Future<void> _add() async {
    final saved = await showWeightSheet(
      context,
      widget.api,
      DateUtils.dateOnly(DateTime.now()),
    );
    if (saved == true) _load();
  }

  @override
  Widget build(BuildContext context) {
    final points = _points;
    return Scaffold(
      appBar: AppBar(
        title: const Text('Gewicht'),
        actions: [
          IconButton(
            tooltip: 'Gewicht invullen',
            onPressed: _add,
            icon: const Icon(Icons.add),
          ),
        ],
      ),
      body: SelectionArea(
        child: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            Center(
              child: SegmentedButton<int>(
                showSelectedIcon: false,
                segments: [
                  for (final p in _periods.entries)
                    ButtonSegment(value: p.key, label: Text(p.value)),
                ],
                selected: {_days},
                onSelectionChanged: (choice) {
                  setState(() {
                    _days = choice.single;
                    _points = null;
                    _error = null;
                  });
                  _load();
                },
              ),
            ),
            const SizedBox(height: 12),
            if (points == null)
              Padding(
                padding: const EdgeInsets.all(32),
                child: Center(
                  child: _error != null
                      ? Text(_error!)
                      : const CircularProgressIndicator(),
                ),
              )
            else if (points.isEmpty)
              const Card(
                child: Padding(
                  padding: EdgeInsets.all(16),
                  child: Text(
                    'In deze periode is nog geen gewicht ingevuld. Vul het in met de plus rechtsboven.',
                  ),
                ),
              )
            else ...[
              _summary(context, points),
              const SizedBox(height: 12),
              _chart(context, points),
              const SizedBox(height: 12),
              _table(context, points),
            ],
          ],
        ),
      ),
    );
  }

  Widget _summary(BuildContext context, List<WeightEntry> points) {
    final scheme = Theme.of(context).colorScheme;
    final muted = TextStyle(color: scheme.onSurfaceVariant);
    final first = points.first, last = points.last;
    Widget figure(String label, String value, String note) => Expanded(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(label, style: muted),
          Text(
            value,
            style: const TextStyle(fontSize: 22, fontWeight: FontWeight.w600),
          ),
          Text(note, style: muted),
        ],
      ),
    );
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            figure(
              'Laatste weging',
              '${_kg(last.weightKg)} kg',
              _date(last.date, year: false),
            ),
            figure('Trend nu', '${_kg(last.trendKg)} kg', 'zonder pieken'),
            figure(
              'Verandering',
              points.length < 2
                  ? '–'
                  : '${_signed(last.trendKg - first.trendKg)} kg',
              'sinds ${_date(first.date, year: false)}',
            ),
          ],
        ),
      ),
    );
  }

  Widget _chart(BuildContext context, List<WeightEntry> points) {
    final scheme = Theme.of(context).colorScheme;
    final muted = TextStyle(color: scheme.onSurfaceVariant, fontSize: 12);
    final selected = _selected == null ? null : points[_selected!];
    Widget legend(Widget mark, String label) => Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        mark,
        const SizedBox(width: 6),
        Text(label, style: muted),
      ],
    );
    return Card(
      child: Padding(
        padding: const EdgeInsets.fromLTRB(12, 16, 16, 12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Padding(
              padding: const EdgeInsets.only(left: 4),
              child: Text(
                selected == null
                    ? 'Tik in de grafiek voor een weging.'
                    : '${_date(selected.date)}: ${_kg(selected.weightKg)} kg · trend ${_kg(selected.trendKg)} kg'
                          '${selected.outlier ? ' · piek, telt niet mee in de trend' : ''}',
                style: selected == null ? muted : null,
              ),
            ),
            const SizedBox(height: 12),
            SizedBox(
              height: 240,
              child: LayoutBuilder(
                builder: (context, box) {
                  void pick(Offset at) {
                    final index = _WeightPainter.nearest(
                      points,
                      at.dx,
                      box.maxWidth,
                    );
                    if (index != _selected) setState(() => _selected = index);
                  }

                  return GestureDetector(
                    behavior: HitTestBehavior.opaque,
                    onTapDown: (d) => pick(d.localPosition),
                    onHorizontalDragUpdate: (d) => pick(d.localPosition),
                    child: CustomPaint(
                      key: const Key('weight-chart'),
                      size: Size(box.maxWidth, 240),
                      painter: _WeightPainter(
                        points: points,
                        selected: _selected,
                        measured: scheme.outline,
                        trend: scheme.primary,
                        grid: scheme.outlineVariant,
                        text: scheme.onSurfaceVariant,
                        surface: scheme.surface,
                      ),
                    ),
                  );
                },
              ),
            ),
            const SizedBox(height: 8),
            Wrap(
              spacing: 16,
              runSpacing: 4,
              children: [
                legend(
                  Container(
                    width: 9,
                    height: 9,
                    decoration: BoxDecoration(
                      color: scheme.outline,
                      shape: BoxShape.circle,
                    ),
                  ),
                  'Wegingen',
                ),
                legend(
                  Container(width: 18, height: 3, color: scheme.primary),
                  'Trend, zonder pieken',
                ),
                if (points.any((p) => p.outlier))
                  legend(
                    Container(
                      width: 9,
                      height: 9,
                      decoration: BoxDecoration(
                        border: Border.all(color: scheme.outline, width: 1.5),
                        shape: BoxShape.circle,
                      ),
                    ),
                    'Piek, telt niet mee',
                  ),
              ],
            ),
          ],
        ),
      ),
    );
  }

  Widget _table(BuildContext context, List<WeightEntry> points) {
    final scheme = Theme.of(context).colorScheme;
    final muted = TextStyle(color: scheme.onSurfaceVariant);
    Widget cell(String value, {TextStyle? style, double width = 68}) =>
        SizedBox(
          width: width,
          child: Text(value, textAlign: TextAlign.right, style: style),
        );
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(child: Text('Datum', style: muted)),
                cell('Gewicht', style: muted),
                cell('Trend', style: muted),
                cell('Verschil', style: muted),
              ],
            ),
            const Divider(),
            for (var i = points.length - 1; i >= 0; i--)
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 3),
                child: Row(
                  children: [
                    Expanded(
                      child: Text(
                        '${_date(points[i].date)}${points[i].outlier ? ' · piek' : ''}',
                      ),
                    ),
                    cell(
                      _kg(points[i].weightKg),
                      style: const TextStyle(fontWeight: FontWeight.w600),
                    ),
                    cell(_kg(points[i].trendKg)),
                    cell(
                      i == 0
                          ? '–'
                          : _signed(
                              points[i].weightKg - points[i - 1].weightKg,
                            ),
                      style: muted,
                    ),
                  ],
                ),
              ),
            const SizedBox(height: 8),
            Text(
              'Gewicht en trend in kg. Verschil is ten opzichte van de vorige weging.',
              style: muted.copyWith(fontSize: 12),
            ),
          ],
        ),
      ),
    );
  }
}

class _WeightPainter extends CustomPainter {
  _WeightPainter({
    required this.points,
    required this.selected,
    required this.measured,
    required this.trend,
    required this.grid,
    required this.text,
    required this.surface,
  });

  final List<WeightEntry> points;
  final int? selected;
  final Color measured, trend, grid, text, surface;

  static const _left = 44.0, _bottom = 22.0, _right = 8.0;

  /// Dagen sinds de eerste weging; de tijdas loopt gelijkmatig, ook als er dagen ontbreken.
  static double _day(List<WeightEntry> points, int i) =>
      DateUtils.dateOnly(
        points[i].date,
      ).difference(DateUtils.dateOnly(points.first.date)).inHours /
      24;

  static double _x(List<WeightEntry> points, int i, double width) {
    final span = _day(points, points.length - 1);
    final plot = width - _left - _right;
    return _left + (span == 0 ? plot / 2 : plot * _day(points, i) / span);
  }

  /// De weging die horizontaal het dichtst bij [dx] ligt.
  static int nearest(List<WeightEntry> points, double dx, double width) {
    var best = 0;
    for (var i = 1; i < points.length; i++) {
      if ((_x(points, i, width) - dx).abs() <
          (_x(points, best, width) - dx).abs()) {
        best = i;
      }
    }
    return best;
  }

  @override
  void paint(Canvas canvas, Size size) {
    final height = size.height - _bottom;
    if (points.isEmpty || size.width <= _left + _right || height <= 0) return;
    final values = [
      for (final p in points) ...[p.weightKg, p.trendKg],
    ];
    var low = values.reduce(math.min), high = values.reduce(math.max);
    // Minstens twee kilo in beeld, zodat een vlakke reeks geen grillige lijn lijkt.
    if (high - low < 2) {
      final middle = (high + low) / 2;
      low = middle - 1;
      high = middle + 1;
    }
    final pad = (high - low) * 0.08;
    final bottomValue = low - pad, span = high - low + 2 * pad;
    double x(int i) => _x(points, i, size.width);
    double y(double kg) => height * (1 - (kg - bottomValue) / span);
    void label(String value, Offset at, {double align = 0}) {
      final painter = TextPainter(
        text: TextSpan(
          text: value,
          style: TextStyle(color: text, fontSize: 11),
        ),
        textDirection: TextDirection.ltr,
      )..layout();
      painter.paint(canvas, Offset(at.dx - painter.width * align, at.dy));
    }

    final gridPaint = Paint()
      ..color = grid
      ..strokeWidth = 1;
    for (var i = 0; i <= 4; i++) {
      final value = bottomValue + span * i / 4;
      canvas.drawLine(
        Offset(_left, y(value)),
        Offset(size.width - _right, y(value)),
        gridPaint,
      );
      label(_kg(value), Offset(_left - 6, y(value) - 7), align: 1);
    }
    final last = points.length - 1;
    label(_date(points.first.date), Offset(_left, height + 6));
    if (last > 0) {
      label(
        _date(points[last].date),
        Offset(size.width - _right, height + 6),
        align: 1,
      );
    }

    Path line(double Function(WeightEntry) value) {
      final path = Path()..moveTo(x(0), y(value(points[0])));
      for (var i = 1; i < points.length; i++) {
        path.lineTo(x(i), y(value(points[i])));
      }
      return path;
    }

    // De echte metingen, dun verbonden; de trend er dik overheen.
    canvas.drawPath(
      line((p) => p.weightKg),
      Paint()
        ..color = measured
        ..strokeWidth = 1.2
        ..style = PaintingStyle.stroke
        ..strokeJoin = StrokeJoin.round,
    );
    canvas.drawPath(
      line((p) => p.trendKg),
      Paint()
        ..color = trend
        ..strokeWidth = 3
        ..style = PaintingStyle.stroke
        ..strokeJoin = StrokeJoin.round
        ..strokeCap = StrokeCap.round,
    );
    final radius = points.length > 120 ? 1.8 : 3.0;
    for (var i = 0; i < points.length; i++) {
      final at = Offset(x(i), y(points[i].weightKg));
      if (points[i].outlier) {
        canvas.drawCircle(at, radius + 0.5, Paint()..color = surface);
        canvas.drawCircle(
          at,
          radius + 0.5,
          Paint()
            ..color = measured
            ..style = PaintingStyle.stroke
            ..strokeWidth = 1.5,
        );
      } else {
        canvas.drawCircle(at, radius, Paint()..color = measured);
      }
    }
    final chosen = selected;
    if (chosen != null && chosen < points.length) {
      canvas.drawLine(
        Offset(x(chosen), 0),
        Offset(x(chosen), height),
        gridPaint,
      );
      canvas.drawCircle(
        Offset(x(chosen), y(points[chosen].weightKg)),
        5,
        Paint()..color = measured,
      );
      canvas.drawCircle(
        Offset(x(chosen), y(points[chosen].trendKg)),
        5,
        Paint()..color = trend,
      );
    }
  }

  @override
  bool shouldRepaint(_WeightPainter old) =>
      old.points != points ||
      old.selected != selected ||
      old.trend != trend ||
      old.measured != measured;
}
