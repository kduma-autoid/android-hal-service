# Autoryzacja

## Ujednolicony model tokenów

Jeden flow autoryzacji dla WSZYSTKICH kanałów (AIDL, WS, HTTP, Intent).
Wynik: session token przechowywany w Room database.

## Flow requestToken

```
Klient                          HAL Service
  │                                  │
  ├─── requestToken(serviceKey?) ────►│
  │                                  │
  │    [serviceKey podany?]          │
  │    ├─ TAK → weryfikuj JWT:        │
  │    │   ├─ Podpis OK?            │
  │    │   │  ├─ NIE → błąd invalid_key
  │    │   │  └─ TAK ↓              │
  │    │   ├─ Wygasł?              │
  │    │   │  ├─ TAK → błąd key_expired
  │    │   │  └─ NIE ↓              │
  │    │   ├─ Restrictions pasują?  │
  │    │   │  ├─ NIE → błąd restriction_mismatch
  │    │   │  └─ TAK → token ◄──────┤ uprawnienia z JWT
  │    │   │                         │
  │    ├─ NIE (brak serviceKey) ─────►│ pokaż dialog użytkownikowi
  │    │   [użytkownik decyduje]     │
  │    │   ├─ Na stałe → token ◄────┤ grant_duration="permanent"
  │    │   ├─ Na dzień → token ◄────┤ grant_duration="day"
  │    │   └─ Odmówił → błąd ◄──────┤ user_denied
  │                                  │
  │    [token otrzymany]             │
  │                                  │
  ├─── authenticate(token) ─────────►│  (AIDL / WS — autoryzuje sesję)
  │    lub Bearer token ─────────────►│  (HTTP — per request)
  │                                  │
  ├─── execute(method, params) ──────►│  (autoryzowana komenda)
  │◄── result ───────────────────────┤
```

**Ważne:** dialog zgody pojawia się WYŁĄCZNIE gdy klient nie podał serviceKey.
Nieprawidłowy JWT (podpis, expiry, restrictions) → zawsze konkretny błąd, nigdy dialog.

## Service Key (JWT)

Podpisany JWT wydawany przez dewelopera. HAL Service weryfikuje podpis
kluczem publicznym ED25519 lub RS256 wkompilowanym w APK (resources/raw/).

### Claims

```json
{
  "iss": "hal-developer-portal",
  "sub": "com.partner.posapp",
  "iat": 1700000000,
  "exp": 1731536000,
  "client_type": "android",
  "restrictions": {
    "package_name": "com.partner.posapp",
    "cert_sha256": "A1:B2:C3:...",
    "origins": null
  },
  "permissions": ["printer", "scanner", "rfid"]
}
```

### client_type

- `"android"` — restrictions.package_name i/lub restrictions.cert_sha256
- `"web"` — restrictions.origins (lista dozwolonych originów)
- `"unrestricted"` — brak ograniczeń (testy / zaufani partnerzy)

Klucz bez `client_type` jest traktowany jak `"unrestricted"`.

### Ograniczenia a nieznany wywołujący (fail closed)

Pole `CallerContext` równe `null` znaczy „nie udało się ustalić", nigdy „pasuje do wszystkiego":

- **Android.** Klucz z `package_name` (albo `cert_sha256`) odrzuca wywołującego bez znanego pakietu (albo
  certyfikatu). Dotyczy AIDL i Intent. Intent zna wywołującego tylko przy `startActivityForResult`
  (patrz `protocol-intent.md`); bez tego klucz ograniczony do pakietu partnera nie wyda tokenu nikomu.
- **Web (`origins`).** Przeglądarka zawsze wysyła `Origin` w `POST /api/token` i w handshake WebSocket, więc
  klienci przeglądarkowi działają bez zmian. Klient nie-przeglądarkowy (curl, natywny lub Node-owy klient
  HTTP) nie wyśle `Origin` i nie wykupi klucza z `origins`: potrzebuje klucza bez tego ograniczenia.
  Dosłowny nagłówek `Origin: null` (strony `file://`, sandboxowane iframe) to *wartość*, nie brak nagłówka:
  nie pasuje, dopóki `"null"` nie jest na liście.
- `Origin` chroni **wyłącznie przed innymi stronami w przeglądarce**: klient spoza przeglądarki może wpisać
  dowolny nagłówek. Klucz serwisowy trzeba traktować jak sekret.
- Klucz `web` bez `origins` (i zgoda użytkownika przez HTTP/WS bez `Origin`) nie ma do czego się
  odwołać: HTTP/WS nie zna żadnej innej tożsamości. Taki token **nie ma bindingu** i działa z dowolnego
  kontekstu.

### Weryfikacja

1. Sprawdź podpis (klucz publiczny z resources)
2. Sprawdź exp (czy nie wygasł)
3. Sprawdź restrictions (ograniczenie, którego HAL nie umie sprawdzić, **nie przechodzi**):
   - android (`aidl`, `intent`): porównaj package_name / cert_sha256 z CallerContext. Jeśli klucz ma
     `package_name`, a wywołujący nie ma ustalonego pakietu (`null`), albo ma `cert_sha256`, a nie ma
     ustalonego certyfikatu → `restriction_mismatch` (każdy atrybut osobno)
   - web (`http`, `ws`): porównaj Origin z listą origins. Brak nagłówka `Origin` przy kluczu z `origins` →
     `restriction_mismatch`
   - unrestricted: pomiń
4. OK → token z uprawnieniami z JWT
5. NIE → konkretny błąd (invalid_key / key_expired / restriction_mismatch)

## Token sesyjny

```json
{
  "token": "random-64-hex-chars",
  "client_id": "com.partner.posapp",
  "client_type": "android",
  "permissions": ["printer", "scanner"],
  "granted_by": "developer_key",
  "granted_at": 1700000000,
  "expires_at": 1700086400000,
  "grant_duration": "permanent"
}
```

### grant_duration

- `"permanent"` — ważny do odwołania (serviceKey lub dialog "na stałe")
- `"day"` — wygasa po 24h (dialog "na dzień")
- `"session"` — wygasa po zamknięciu połączenia

## Token binding

Każdy token powiązany z kontekstem w którym został wydany:

| Kanał | Pola binding | Weryfikacja |
|-------|-------------|-------------|
| AIDL  | boundPackageName + boundCertHash | Binder.getCallingUid() → packageManager |
| WS    | boundOrigin | Origin z WS handshake |
| HTTP  | boundOrigin | Origin z HTTP request |
| Intent | boundPackageName + boundCertHash | `getCallingActivity().getPackageName()` (tylko `startActivityForResult`) → packageManager |

Przy każdym użyciu tokenu: sprawdź binding vs CallerContext.
Token kradziony (inna apka/origin) → unauthorized.
Przeinstalowana apka (inny cert) → token nieważny.

**Token z kluczem `unrestricted` nie ma bindingu na ŻADNYM kanale** (Intent też): to świadome. Kto go
ma, użyje go z dowolnego kontekstu (inna aplikacja, inny origin, EXECUTE bez wywołującego). Klucz
`unrestricted` jest więc równoznaczny z tokenem na okaziciela; wydawaj go tylko do testów i zaufanym partnerom.
(Osobna reguła: *klucz urządzenia* nie może wydać tokenu `unrestricted`, patrz `restriction_mismatch` niżej.)

**Intent nigdy nie wydaje niezwiązanego tokenu przez przypadek.** Nieznana tożsamość wywołującego nie może
dać tokenu bez bindingu (ważnego dobę z każdej aplikacji, przez każdy kanał):

- REQUEST_TOKEN bez `startActivityForResult` → `bad_request`, dla każdego klucza i dla zgody (token i tak
  nie miałby jak wrócić).
- Każdy token z klucza z ograniczeniami albo ze zgody użytkownika jest związany z `packageName` **i**
  `certHash`. Jeśli `certHash` nie da się ustalić (odczyt podpisu się nie powiódł) →
  `restriction_mismatch` („Caller identity could not be determined"), zanim pokaże się dialog, i bez tokenu.
  Dotyczy to też klucza `android` bez `package_name`/`cert_sha256` (tylko `client_id`).
- **AIDL różni się tu od Intent (świadomie).** Dla AIDL uid wywołującego z Binderu jest rozstrzygający, a
  `packageName` jest z niego wyprowadzany, więc pakiet jest zawsze znany. Gdy odczyt podpisu się nie
  powiedzie (`certHash == null`), AIDL nie odmawia sam z siebie: klucz z `cert_sha256` odrzuci takiego
  wywołującego (`restriction_mismatch`), ale klucz z samym `package_name` (bez `cert_sha256`) albo zgoda
  użytkownika wydadzą token związany **tylko z pakietem** (`certHash` puste). Intent w tym samym przypadku
  odmawia (`AuthManager.callerIdentityUnknown`, tylko Intent).
- Klucz `unrestricted` przez Intent (z `startActivityForResult`) → token bez bindingu, `certHash` niewymagany.
- Użycie już istniejącego niezwiązanego tokenu w EXECUTE przez Intent jest dozwolone, także bez wywołującego.

Na HTTP/WS binding to `Origin`, gdy go podano; klucz bez `origins` i zgoda bez `Origin` dają token niezwiązany
(patrz „Ograniczenia a nieznany wywołujący").

## Token storage (Room)

### TokenEntity

| Pole | Typ | Opis |
|------|-----|------|
| id | Long (PK, autoGenerate) | |
| token | String (unique index) | Random 64 hex |
| clientId | String | Identyfikator klienta |
| clientType | String | android / web / unrestricted |
| permissions | String | Rozdzielone przecinkami, np. `printer,scanner`; pusty napis = brak uprawnień |
| grantedBy | String | developer_key / device_key / user |
| grantedAt | Long | Timestamp |
| expiresAt | Long? | Nullable — permanent nie wygasa |
| boundPackageName | String? | Binding AIDL/Intent |
| boundCertHash | String? | Binding AIDL/Intent |
| boundOrigin | String? | Binding WS/HTTP |
| clientInfo | String | JSON — dodatkowe metadane |

### TokenDao

- getByToken(token): TokenEntity?
- getAll(): List<TokenEntity>
- insert(entity): Long
- deleteByToken(token)
- deleteByClientId(clientId)
- deleteExpired(now: Long)

### TokenManager

- generateToken(): String — SecureRandom 32 bytes → hex
- createToken(clientId, permissions, grantedBy, duration, binding): TokenEntity
- validateToken(token, callerContext): TokenEntity? — existence + expiry + binding
- revokeToken(token), revokeAllForClient(clientId)
- Na starcie: deleteExpired()

### Dopasowanie uprawnień

Wymagane uprawnienie (z `MethodDescriptor.requiredPermission` / `EventDescriptor.requiredPermission`)
jest spełnione, gdy zaczyna się od któregoś z przyznanych (`light` pokrywa `light.*`) albo token ma `*`.
Każde sprawdzenie — `execute`, `system.describe`, subskrypcja eventów, `system.interface.setOrder` /
`setEnabled` i ponowne użycie istniejącego tokenu — czyta listę przez jeden parser
(`TokenEntity.permissionList`), który pomija puste wpisy. Bez tego token wydany z pustą listą
(`""`, a `"".split(",")` to `[""]`) pasowałby prefiksem `""` do wszystkiego.

Token bez uprawnień jest prawidłowy i nie jest odrzucany przy wydaniu: ma dostęp tylko do metod i
eventów `system.*` (`system.status`, `system.describe`, `system.*.changed`), jak każdy inny token.

## Historia próśb o dostęp (Room, wersja bazy 2)

Tabela `access_requests` w tej samej bazie co tokeny (`hal-tokens`, wersja 2; `MIGRATION_1_2` tylko dodaje
tabelę i indeks, tokeny zostają nietknięte). Zapis w jednym miejscu, gdzie rozstrzyga się prośba wymagająca
człowieka (`AuthManager.handleUserGrant`): odpowiedź w dialogu, upływ 60 s, rezygnacja klienta (anulowanie
korutyny) oraz „nie dało się pokazać” (ani overlay, ani powiadomienia). Prośby obsłużone istniejącym
tokenem albo kluczem serwisowym nie trafiają do historii.

| Pole | Opis |
|------|------|
| requestedAt | Kiedy prośba przyszła |
| clientId, packageName, origin | Kto prosił |
| permissions | Żądane uprawnienia po przecinku (`*` = wszystko) |
| decision | `AllowedAlways`, `AllowedToday`, `Denied`, `TimedOut`, `Cancelled`, `NotShown` |
| channel | `Overlay`, `Activity` (dialog otwarty z powiadomienia), `Notification` (nikt nie otworzył), `None` |
| waitedMs | Ile prośba czekała na wynik |

Nie zapisuje się tokenów, JWT ani treści żądań. **Retencja:** najwyżej 50 ostatnich wpisów (tyle pokazuje
zakładka „Requests”) i nic starszego niż 30 dni — co da mniej; czyszczenie po każdym zapisie
(`AccessRequestLog`). Zapis jest „best effort”: błąd bazy nie psuje prośby o dostęp.

## Dialog zgody użytkownika

GrantPermissionActivity — przeźroczysta (Theme.Translucent.NoTitleBar), excludeFromRecents.

Wyświetla:
- Nazwa aplikacji / clientId / origin
- Dla Android: packageName, fragment cert hash
- Dla Web: origin URL
- Żądane uprawnienia lub "pełny dostęp"

Opcje:
- "Zezwól na stałe" → grant_duration="permanent"
- "Zezwól na dzień" → grant_duration="day", expires_at = now + 24h
- "Odmów" → error user_denied

Wynik przez `CompletableDeferred<GrantDecision>` danego żądania. Gdy dialog idzie przez powiadomienie
(brak uprawnienia do nakładki), żądanie ma własny identyfikator (`PendingGrants`), przekazywany w intencji
aktywności `GrantPermissionActivity` oraz w obu akcjach powiadomienia („Przejrzyj”, „Nie zezwalaj”).
Dzięki temu spóźnione stuknięcie w stare powiadomienie nie może rozstrzygnąć, osierocić ani zamknąć
dialogu innego żądania; aktywność otwarta dla żądania, które już nie czeka, zamyka się od razu. Gdy powiadomienie stuknięto dwukrotnie
(dwa ekrany jednego żądania), „Wstecz” na jednym z nich nie odmawia, dopóki drugi pyta; decyzja, timeout
lub zamknięcie kończy wszystkie ekrany żądania.

### Kolejkowanie i deduplikacja próśb o zgodę

Dialogi zgody są szeregowane w całym HAL (`ConsentCoordinator`), niezależnie od transportu (AIDL, WS,
HTTP, Intent; Intent obsługuje żądanie w korutynie, bez blokowania głównego wątku):

- **Jeden dialog naraz.** Kolejne prośby czekają w kolejce FIFO (kolejność nadejścia).
- **Deduplikacja.** Równoległe prośby o tym samym powiązaniu wywołującego (package + cert albo origin),
  tym samym `clientId` i tym samym *efektywnym* zbiorem uprawnień (po odfiltrowaniu `super` /
  `experimental`; brak `requestedPermissions` = `*`) dzielą jeden dialog i jedną decyzję — każdy z nich
  dostaje ten sam token. Prośby różniące się czymkolwiek z powyższego są wyświetlane po kolei.
- **Ponowne sprawdzenie po swojej kolei.** Gdy przyjdzie kolej prośby, serwis jeszcze raz szuka
  istniejącego, wystarczającego grantu (wcześniejsza zgoda mogła objąć także tę prośbę) — wtedy dialog
  w ogóle się nie pojawia.
- **Anulowanie.** Rezygnacja klienta, o ile transport ją wykrywa (AIDL `cancel`/zamknięcie sesji,
  zerwane gniazdo WS, anulowanie żądania Intent przez zamknięcie aktywności), usuwa prośbę z kolejki, a jej
  dialog nigdy się nie pokaże. Jeśli dialog już jest na ekranie, a zrezygnował ostatni zainteresowany,
  dialog jest zamykany, a prośba zapisana jako `Cancelled`. Gdy zrezygnuje tylko jeden z klientów
  dzielących prośbę, pozostali nadal czekają na tę samą decyzję. Po decyzji użytkownika wydanie tokenu
  (`findOrCreateToken`) jest nieanulowalne: anulowanie w tym oknie nie gubi udzielonej zgody — token
  zostaje wydany, a kolejna identyczna prośba go znajdzie.
- **Terminy zamiast polegania na anulowaniu.** Nie każdy transport zauważa zniknięcie klienta (Ktor nie
  anuluje obsługi `/api/token` po zerwaniu połączenia HTTP; WS nie ma komunikatu anulowania). Dlatego
  każda prośba dostaje przy nadejściu bezwzględny termin `clientTokenTimeoutMs` = **75 s**
  (`AuthManager.CLIENT_TOKEN_TIMEOUT_MS`, równy domyślnemu timeoutowi uzyskania tokenu w SDK):
  - wpis, którego wszyscy oczekujący przekroczyli termin, jest odrzucany bez pokazywania
    (`timeout`; w historii `NotShown`, kanał `None`);
  - dialog pokazuje się tylko, gdy najdłużej czekający ma jeszcze co najmniej **15 s**
    (`MIN_DIALOG_BUDGET_MS`); w przeciwnym razie jak wyżej;
  - timeout dialogu to min(60 s, pozostały budżet) — dialog sam się zamyka, nawet jeśli nikt go nie anuluje.
  Zniknięty klient blokuje więc kolejkę najwyżej na czas własnego terminu, niezależnie od transportu.
- **Atomowość.** „Znajdź ważny grant, w przeciwnym razie utwórz token” (`TokenManager.findOrCreateToken`)
  wykonuje się pod jedną blokadą — równoległe identyczne prośby (także z kluczem serwisowym, które nie
  przechodzą przez kolejkę) nie tworzą zdublowanych wierszy.

## Kody błędów autoryzacji

- `unauthorized` — brak tokenu / wygasł / binding mismatch / sesja nieautoryzowana. Zawsze oznacza odrzucenie
  **przed** przekazaniem komendy pluginowi (kontrola tokenu w HAL i w transportach). `unauthorized` zwrócony przez
  sam plugin HAL zamienia na `plugin_error` (HTTP 500), żeby klient nie wziął go za odrzucony token i nie ponowił
  komendy, która już się wykonała
- `forbidden` — brak uprawnienia do operacji lub eventu
- `invalid_key` — nieprawidłowy podpis JWT
- `key_expired` — JWT wygasł
- `restriction_mismatch` — JWT restrictions nie pasują (zły package/origin/cert) albo ich nie da się sprawdzić
  (nieznany pakiet/certyfikat wywołującego, brak `Origin` przy kluczu z `origins`); przez Intent także gdy
  nie da się ustalić certyfikatu wywołującego dla klucza z ograniczeniami lub zgody
- `user_denied` — użytkownik odmówił w dialogu
- `timeout` — nikt nie odpowiedział na dialog (do 60 s) albo prośba nie doczekała się swojej kolei w ramach terminu 75 s

## Wygaśnięcie i odwołanie tokenu (klient TS)

`expires_at` w odpowiedziach (`requestToken`, `authenticate`) to **epoch w milisekundach**, `null` dla
tokenu permanentnego. Serwer odrzuca wygasły, odwołany (usunięty w dashboardzie) albo niepasujący
bindingiem token kodem `unauthorized` — przez HTTP i WS tak samo.

Ponowny `requestToken` z tym samym kluczem/klientem zwraca **ten sam** token, dopóki jest ważny; nowy
powstaje dopiero po jego wygaśnięciu. Dla grantu z dialogu: „Zezwól na stałe” → token bez wygaśnięcia
(dialog wraca tylko po odwołaniu); „Zezwól na dzień” → po 24 h dialog pojawia się ponownie.

Klient (`HalClient`) reaguje na `unauthorized` z `execute`, `on()` (subscribe) i z `authenticate` po
reconnect:
- **z kluczem serwisowym** (`serviceKey`: string albo funkcja zwracająca świeży JWT przy każdym
  żądaniu) — pobiera nowy token (jedno odnowienie dla równoległych wywołań) i **ponawia wywołanie raz**;
  token z kluczem odnawia też sam tuż po jego `expires_at`;
- `plugin_error` (w tym plugin, który zwrócił własny `unauthorized`) **nie** uruchamia odnowienia ani ponowienia:
  komenda mogła się wykonać, a token jest w porządku. Gwarancja wymaga HAL z tą zmianą — starszy HAL przepuszcza
  `unauthorized` pluginu bez zmian, a klient nie ma jak go odróżnić od odrzucenia tokenu (HTTP nie ma wywołania
  `authenticate`, którym dałoby się sprawdzić token);
- **bez klucza** (dialog) — nie odnawia sam: `authState` = `expired`, wywołuje `onTokenExpired`, a
  aplikacja decyduje, kiedy wywołać `requestToken()` (to może pokazać dialog). Opcja
  `autoRequestToken: true` włącza automatyczne ponowne żądanie;
- odmowa przy żądaniu tokenu (`user_denied`, `invalid_key`, `key_expired`, `restriction_mismatch`) →
  `authState` = `denied`.

Dialog czeka na odpowiedź **60 s**. Bez odpowiedzi znika sam i żądanie kończy się błędem `timeout` (bez
tokenu); znika też, gdy klient zrezygnuje (zamknięte gniazdo WS). Klient TS czeka na token dłużej niż na
zwykłe żądanie — `tokenRequestTimeout`, domyślnie 75 s — żeby usłyszeć decyzję albo `timeout` serwera.
Przez WS `requestToken` nie blokuje sesji: w tym czasie serwer odpowiada na inne ramki (m.in. heartbeat).

`authState`: `unauthenticated | authenticated | refreshing | expired | denied`, zmiany przez
`client.onAuthStateChange()`; stan łącza (WS) przez `client.onConnectionStateChange()`.


## Walidacja `requestedPermissions` (wszystkie transporty)

Jedna reguła (`RequestedPermissions` w transport-core) obowiązuje AIDL, HTTP, WS i Intent: serwis odpowiada
tak samo na każdym transporcie. Brak pola (lub JSON `null`) = wszystkie uprawnienia. Obecne pole musi być **niepustą tablicą niepustych napisów** (duplikaty
są usuwane). Wartość złego typu (napis, obiekt, liczba), tablica z elementami nie-napisowymi lub pustymi
oraz pusta tablica dają `bad_request` (kod `bad_request`, bez dialogu i bez tokenu) (dla pustej: „omit it to request all”) — nigdy nie rozszerzają
się po cichu do `*`.

## Zamknięcie usługi i cykl życia

`AuthManager.close()` (wywoływane z `HalService.onDestroy`) zamyka kolejkę zgód: prośby czekające na swoją
kolej dostają `unavailable` (CommandResult UNAVAILABLE) bez dialogu, widoczny dialog/powiadomienie jest
zamykane, a prośba liczy się jako nierozstrzygnięta (`Cancelled` w historii), nowe prośby o zgodę są od razu
odrzucane. Odpowiedź udzielona *przed* zamknięciem jest zapisywana razem z wydaniem tokenu (jedna sekcja
nieanulowalna), więc zapisany w historii „zezwolono” zawsze ma swój token.

Brama Intent (`IntentGatewayActivity`) nie jest odtwarzana przy zmianach konfiguracji (manifest deklaruje
`configChanges`); zamknięcie aktywności (wstecz) anuluje prośbę, samo odtworzenie — nie.
