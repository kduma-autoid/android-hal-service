# WebSocket

Połącz się z `ws://localhost:8400/ws` albo z odpowiednim adresem WSS. Wiadomości mają postać tekstowego JSON. `id` klienta wiąże odpowiedź `response` lub `error` z żądaniem. Zdarzenia przychodzą niezależnie.

| Typ ramki klienta | Pola obok `id` i `type` |
| --- | --- |
| `requestToken` | `clientId`, opcjonalnie `requestedPermissions` i `serviceKey` |
| `authenticate` | `token` |
| `command` | `method`, opcjonalnie `params` |
| `subscribe`, `unsubscribe` | `events` jako tablica wzorców |

## Odpowiedź i zdarzenie

```jsonl
{"id":"3","type":"response","provider":"sunmi.printerx.printer","result":{}}
{"id":"4","type":"error","error":{"code":"unauthorized","message":"Not authenticated"}}
{"type":"event","event":"barcodeScanner.onScan","source":"sunmi.scanner.inner","data":{"data":"5901234123457","format":"EAN13"}}
```

`provider` w odpowiedzi na komendę interfejsu opisuje jej wykonawcę, a `source` przy zdarzeniu jego emitera. Każda nowa sesja wymaga uwierzytelnienia i ponownego założenia subskrypcji. Błąd jednego wzorca w ramce `subscribe` odrzuca całą ramkę.

[Przebieg autoryzacji](/start/komenda) · [Specyfikacja protokołu WebSocket](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/docs/spec/protocol-ws.md)
