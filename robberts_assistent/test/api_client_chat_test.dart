import 'dart:convert';

import 'package:flutter/widgets.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:robberts_assistent/api_client.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  http.Response json(Object body, [int status = 200]) => http.Response(
    jsonEncode(body),
    status,
    headers: {'content-type': 'application/json'},
  );

  ApiClient newClient() => ApiClient()
    ..token = 'tok'
    ..chatPollInterval = const Duration(milliseconds: 5)
    ..chatMaxWait = const Duration(seconds: 5);

  testWidgets('Bij ontgrendelen dezelfde beurt hervatten', (tester) async {
    var posts = 0;
    var polls = 0;
    final mock = MockClient((request) async {
      if (request.method == 'POST') {
        posts++;
        return json({'jobId': 'j1'}, 202);
      }
      polls++;
      return json({
        'status': 'DONE',
        'conversationId': 'c1',
        'title': 'T',
        'reply': 'Klaar',
      });
    });
    final result = http.runWithClient(
      () => newClient().assistantChat(message: 'hallo'),
      () => mock,
    );
    await tester.pump();
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.hidden);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.paused);
    await tester.pump(const Duration(minutes: 20));
    expect(polls, 0);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.hidden);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await tester.pump(const Duration(seconds: 1));
    expect(posts, 1);
    expect(polls, 1);
    expect((await result).reply, 'Klaar');
  });

  test('start een async beurt en pollt tot het antwoord er is', () async {
    final calls = <String>[];
    var polls = 0;
    final mock = MockClient((request) async {
      calls.add('${request.method} ${request.url.path}');
      if (request.method == 'POST') return json({'jobId': 'j1'}, 202);
      polls++;
      if (polls < 3) return json({'jobId': 'j1', 'status': 'RUNNING'});
      return json({
        'jobId': 'j1',
        'status': 'DONE',
        'conversationId': 'c1',
        'title': 'Titel',
        'reply': 'Hoi!',
      });
    });

    final reply = await http.runWithClient(
      () => newClient().assistantChat(message: 'hallo'),
      () => mock,
    );

    expect(reply.reply, 'Hoi!');
    expect(reply.conversationId, 'c1');
    expect(reply.title, 'Titel');
    expect(calls.first, 'POST /api/v1/assistant/chat/async');
    expect(
      calls.where((c) => c == 'GET /api/v1/assistant/chat/jobs/j1').length,
      3,
    );
  });

  test('een mislukte beurt geeft de foutmelding van de server', () async {
    final mock = MockClient((request) async {
      if (request.method == 'POST') return json({'jobId': 'j1'}, 202);
      return json({'jobId': 'j1', 'status': 'FAILED', 'error': 'runtime stuk'});
    });

    expect(
      http.runWithClient(
        () => newClient().assistantChat(message: 'hallo'),
        () => mock,
      ),
      throwsA(predicate((e) => e.toString().contains('runtime stuk'))),
    );
  });

  test('een reeks netwerkfouten tijdens het wachten wordt overleefd', () async {
    var polls = 0;
    final mock = MockClient((request) async {
      if (request.method == 'POST') return json({'jobId': 'j1'}, 202);
      polls++;
      if (polls <= 21) throw http.ClientException('verbinding weg');
      return json({
        'jobId': 'j1',
        'status': 'DONE',
        'conversationId': 'c1',
        'title': 'T',
        'reply': 'Klaar',
      });
    });

    final reply = await http.runWithClient(
      () => newClient().assistantChat(message: 'hallo'),
      () => mock,
    );

    expect(reply.reply, 'Klaar');
  });
}
