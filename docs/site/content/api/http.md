# HTTP

Bazowy adres usługi to domyślnie `http://localhost:8400`. Żądania POST mają typ `application/json`.

| Metoda i ścieżka | Autoryzacja | Wynik |
| --- | --- | --- |
| `GET /api/health` | Publiczne | Wynik `system.ping` |
| `POST /api/token` | Opcjonalny klucz serwisowy | `token`, `permissions`, informacje o wygaśnięciu |
| `GET /api/status` | Bearer | Stan usługi i pluginów |
| `GET /api/describe` | Bearer | Widoczny dla tokenu katalog |
| `POST /api/execute` | Bearer | Wynik komendy, z opcjonalnym nagłówkiem `X-Hal-Provider` |

## Wykonanie komendy

```http
POST /api/execute
Authorization: Bearer <token>
Content-Type: application/json

{"method":"system.describe","params":{}}
```

Ciało odpowiedzi HTTP zawiera bezpośrednio wynik, np. obiekt katalogu. W razie błędu ciało zawiera `error` i `message`. Dla metod interfejsu wykonawcę odczytaj z `X-Hal-Provider`.

```json
{"error":"unauthorized","message":"Missing Bearer token"}
```

Sprawdź kod HTTP przed przetworzeniem JSON. Brak lub odrzucenie tokenu daje `401`, brak uprawnienia `403`. Do zdarzeń użyj osobnego [kanału WebSocket](/api/websocket).

[Przykład uzyskania tokenu](/start/komenda) · [Kody błędów](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/docs/spec/error-codes.md)
