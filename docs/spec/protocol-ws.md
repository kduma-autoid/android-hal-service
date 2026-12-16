# Protokół WebSocket

Połączenie: `ws://localhost:8400/ws`

## Typy wiadomości

### Od klienta

**Request token:**
```json
{"id":"1","type":"requestToken","serviceKey":"eyJhbG...","clientId":"my-pos"}
```
Klucz z ograniczeniem `origins` wymaga nagłówka `Origin` w handshake (przeglądarka wysyła go zawsze; klient
spoza przeglądarki bez niego dostanie `restriction_mismatch`). `Origin` chroni tylko przed innymi stronami
w przeglądarce, bo klient spoza niej może go podrobić (patrz `auth.md`).
Bez klucza (triggeruje dialog):
```json
{"id":"1","type":"requestToken","clientId":"my-pos"}
```
Opcjonalne `requestedPermissions` (niepusta tablica niepustych napisów; duplikaty są usuwane) zawęża żądany
zakres; brak pola = wszystko, co może przyznać klucz lub użytkownik. Pole złego typu, pusta tablica lub
nieprawidłowe elementy dają błąd `bad_request` (ta sama reguła na wszystkich transportach). Treść żądania serwer buduje serializatorem JSON, więc dowolne znaki w
`clientId` / `serviceKey` są bezpieczne. Równoległe prośby o zgodę są kolejkowane i deduplikowane
(patrz `auth.md`).
```json
{"id":"1","type":"requestToken","clientId":"my-pos","requestedPermissions":["printer.print"]}
```

**Authenticate (po otrzymaniu tokenu):**
```json
{"id":"2","type":"authenticate","token":"abc123..."}
```
Serwer **weryfikuje token** (istnieje, nie wygasł, binding pasuje) i odpowiada
`{"authenticated":true,"expires_at":<epoch ms | null>}` albo błędem `unauthorized`. Odrzucony token nie
zostaje w sesji — także poprzedni, wcześniej zaakceptowany, jest z niej usuwany. Dzięki temu klient po
ponownym połączeniu od razu wie, że jego token wygasł lub został odwołany.

**Command:**
```json
{"id":"3","type":"command","method":"printer.print","params":{"template":"receipt"}}
```

**Subscribe (wymagane aby otrzymywać eventy):**
```json
{"id":"4","type":"subscribe","events":["scanner.barcode","rfid.*"]}
```

**Unsubscribe:**
```json
{"id":"5","type":"unsubscribe","events":["rfid.*"]}
```

### Od serwera

**Response (sukces):**
```json
{"id":"3","type":"response","result":{"jobId":"job_123","status":"queued"}}
```

Dla metod interfejsu ramka niesie dodatkowo `provider` — `pluginId` handlera, który faktycznie
obsłużył wywołanie (rozwiązany domyślny albo wskazany sufiksem `@provider`) — w nagłówku, obok `result`:
```json
{"id":"3","type":"response","provider":"sunmi.tms.led","result":{}}
```
Metody natywne/systemowe nie mają handlera interfejsu, więc `provider` jest wtedy pominięty.

**Error:**
```json
{"id":"1","type":"error","error":{"code":"unauthorized","message":"..."}}
```

**Event (push):**
```json
{"type":"event","event":"rfid.tag","source":"sunmi.rfid","data":{"epc":"E200...","rssi":-45}}
```

`source` to `pluginId` nadawcy eventu — w nagłówku ramki, obok `data` (nie w środku payloadu),
aby konsument mógł rozpoznać providera bez polegania na treści.

## Subskrypcje eventów

Klient MUSI jawnie zasubskrybować eventy. Bez subskrypcji — zero eventów.

### Wildcardy

- `"scanner.barcode"` — konkretny event
- `"rfid.*"` — wszystkie z prefixem rfid. (rfid.tag, rfid.batch, rfid.stateChanged)
- `"*"` — wszystkie eventy (ograniczone uprawnieniami tokenu)

### Filtrowanie po źródle (`@`)

Wpis subskrypcji ma postać `wzorzec-nazwy[@wzorzec-źródła]` — obie połowy używają tych samych
wildcardów, dopasowywane wobec `source` eventu. Brak `@` = dowolny nadawca (subskrypcje działają
jak dotąd).

- `"demo.notice@demo.beta"` — tylko `demo.notice` od providera `demo.beta`
- `"scanner.*@sunmi.*"` — eventy `scanner.*` tylko od providerów `sunmi.*`

Uprawnienie liczone jest z połowy-nazwy; sufiks `@źródło` nie poszerza dostępu.

### Podwójne filtrowanie

1. **Pattern match** — czy event pasuje do subskrybowanego wzorca
2. **Permission check** — czy token ma uprawnienie do tego event typu
   (np. rfid.tag wymaga uprawnienia "rfid")

Subskrypcja eventu bez uprawnień → błąd `forbidden` przy subscribe. Kontrola jest **wszystko albo
nic**: jeśli choć jeden wpis z żądania jest niedozwolony, odrzucane jest całe `subscribe` i żaden
wpis nie trafia do sesji. Transport dopisuje wzorce dopiero po zgodzie handlera (dotyczy WS i AIDL).

Dwie konsekwencje warte zapamiętania:

- Uprawnienie wyprowadzane jest z **nazwy** eventu, nie z deskryptora — subskrypcja z wildcardem
  obejmuje eventy, które jeszcze nie istnieją, więc nie ma jednego deskryptora do odczytania.
  Dlatego `*` jest odrzucane dla tokenu bez uprawnienia `*`, zamiast być przepuszczane i filtrowane
  przy dostarczaniu.
- Eventy `system.*` (`system.plugins.changed`, `system.interfaces.changed`) są dostępne dla
  **każdego ważnego tokenu**, tak jak `system.status` i `system.describe`. Nie niosą danych
  urządzenia, a każdy klient potrzebuje ich, żeby ponownie rozwiązać swój backend.

## Sesja WS

- sessionId (generowany przy connect)
- token (null do authenticate)
- subscribedEvents: Set<String> (wzorce z wildcardami)

Przed authenticate: tylko requestToken dozwolone.
Po authenticate: command, subscribe, unsubscribe.

Token i subskrypcje żyją **w sesji gniazda**: nowe połączenie (reconnect, restart usługi) zaczyna bez
nich. Serwer nie zamyka gniazda, gdy token wygaśnie lub zostanie odwołany — kolejne command/subscribe
dostają `unauthorized`.

## Ping/pong

Ktor WebSocket ping/pong co 15s, timeout 30s. Ramki protokołu nie są widoczne dla JS w przeglądarce,
więc klient TS ma własny heartbeat (niżej).

## Klient TS: odporność połączenia (`@kduma-autoid/hal-client-transport-ws`, `hal-client`)

- **Heartbeat:** gdy przez `heartbeatInterval` (domyślnie 10 s) nic nie przyszło, klient wysyła
  `command system.ping`. **Każda** odpowiedź (także błąd) potwierdza łącze; brak odpowiedzi w
  `heartbeatTimeout` (5 s) = połączenie utracone (`reason: "timeout"`). W przeglądarce sprawdzenie
  odpala też powrót karty (`visibilitychange`) i `online`.
- **Reconnect:** bez limitu prób (domyślnie), backoff 1 s → `maxReconnectDelay` (30 s) z ±20 % jitterem.
  Oczekujące żądania są odrzucane od razu (`HalConnectionError: Connection lost`), a wysłane w trakcie
  ponownego łączenia czekają na połączenie.
- **Odtworzenie sesji:** po każdym połączeniu, zanim stan zmieni się na `connected`, klient wysyła
  `authenticate` z bieżącym tokenem, a potem jeden `subscribe` ze wszystkimi aktywnymi wzorcami.
  Odrzucony token przy `authenticate` przechodzi do warstwy auth (odnowienie albo stan `expired`, patrz
  [auth.md](auth.md)).

## Kody błędów

Patrz: docs/spec/error-codes.md (wspólne dla wszystkich kanałów)
