# Protokół AIDL (kliencki), wersja 2

Interfejs AIDL wystawiony przez HAL Service dla natywnych klientów Android.
Kontrakt (pliki `.aidl`, `HalPayload`, `HalResponse`, `HalProtocol`) mieszka w module
`:clients:android:hal-client-contract` — współdzielonym przez usługę i bibliotekę kliencką. Implementacja
po stronie usługi: `:service:transport:transport-aidl` (`AidlTransport`, `AidlSession`).
Interfejs pluginów (`IHardwarePlugin`) jest osobny i opisany w kontrakcie pluginów.

Wersja 2 zastępuje wersję 1 w całości. Zgodność wsteczna z klientami v1 nie jest zapewniana:
`getProtocolVersion()` zwraca `2` (`HalProtocol.VERSION`), a klient, który nie zna v2, nie ma jak
wywołać nowych metod.

## Interfejsy

```aidl
interface IHalService {
    int getProtocolVersion();                        // = HalProtocol.VERSION (2)
    IHalSession openSession(IHalCallback callback);  // niezależna sesja
}

interface IHalSession {                              // wszystkie metody oneway
    void requestToken(long requestId, in HalPayload request);
    void authenticate(long requestId, String token);
    void execute(long requestId, String method, in HalPayload params);
    void subscribe(long requestId, in String[] events);
    void unsubscribe(long requestId, in String[] events);
    void cancel(long requestId);
    void close();
}

oneway interface IHalCallback {
    void onResult(long requestId, in HalResponse response);
    void onEvent(String name, in HalPayload data, String source, String sourceId, long buildVersionCode);
    void onSessionInvalidated(String reason);
}
```

`source` w `onEvent` to `pluginId` nadawcy zdarzenia — w nagłówku wywołania, nie w `data`.

`sourceId` i `buildVersionCode` w `onEvent` identyfikują **implementację, która zdarzenie wyemitowała**: komponent
aktywnego kandydata slotu i jego build (te same wartości co `implementation.sourceId` i
`implementation.buildVersionCode` w `system.describe`). Usługa odczytuje je w chwili emisji, z rekordu **aktualnego**
kandydata, w tej samej sekcji krytycznej co sprawdzenie generacji kontekstu; zdarzenie wypchnięte z wypartej
generacji jest odrzucane, a nie oznaczane nową tożsamością. `sourceId = null` i `buildVersionCode = 0` oznaczają
„nieznane”: zdarzenie, które nie pochodzi z pluginu (np. `system.plugins.changed`), albo źródło bez informacji o
buildzie (wbudowany plugin: `sourceId` to `builtin:<klasa>`, build `0`). Klient używa tej tożsamości do
deduplikacji zdarzeń ([`android-client-sdk.md`](android-client-sdk.md), „Routing hybrydowy”); transporty bez
miejsca na nią w protokole (HTTP, WebSocket, broadcast) ją pomijają. To zmiana interfejsu v2 przed jego
publikacją — v2 zastępuje v1 w całości, więc nie ma osobnej negocjacji.

`HalResponse`: `ok`, `result` (`HalPayload?`), `errorCode`, `errorMessage`, `errorType` (nazwa
`CommandResult.ErrorType`, np. `UNAUTHORIZED`), `provider` (plugin, który obsłużył metodę interfejsu),
`sourceId` (metadane wykonawcy). `provider` jest w kopercie odpowiedzi, nie w ciele.

## Sesje

Każde `openSession` tworzy niezależną sesję z własnymi: tożsamością, tokenem (wraz z czasem wygaśnięcia),
subskrypcjami, żądaniami w toku i cyklem życia. Dwie sesje tej samej aplikacji (nawet tego samego uid)
nie współdzielą niczego — w wersji 1 stan był trzymany per uid, więc drugi klient w tej samej aplikacji
nadpisywał token pierwszego.

- **Tożsamość** jest ustalana raz, w `openSession`: `Binder.getCallingUid()` →
  `getPackagesForUid` (pierwszy pakiet) → `packageName` oraz SHA-256 pierwszego certyfikatu podpisu
  (`certHash`, wielkie litery oddzielone dwukropkami). Trafia do `CallerContext(transport = "aidl")` przy
  każdym wywołaniu handlera — wiązanie tokenów działa jak dotąd.
  Podpis zależy od poziomu API: poniżej API 28 usługa prosi o `GET_SIGNATURES` i bierze pierwszy element
  `PackageInfo.signatures`; od API 28 prosi o `GET_SIGNING_CERTIFICATES` i bierze pierwszy element
  `signingInfo.apkContentsSigners`. Dla aplikacji podpisanej jednym certyfikatem oba wyniki są identyczne,
  więc `certHash` (i związany z nim token) nie zmienia się po aktualizacji systemu. Gdy podpisu nie da się
  ustalić, `certHash` jest `null` (usługa nie przerywa `openSession`); klucz serwisowy z `cert_sha256` odrzuci
  wtedy takiego wywołującego jako `restriction_mismatch` (ograniczenie, którego nie da się sprawdzić, nie
  przechodzi, patrz `auth.md`). Kod ustalania podpisu jest wspólny z bramą Intent (`CallerIdentity`
  w transport-core).
- **Dlaczego AIDL nie odmawia przy nieznanym podpisie.** Uid z `Binder.getCallingUid()` jest ustawiany przez
  jądro i nie da się go podrobić, a `packageName` jest z niego wyprowadzany (nigdy nie jest deklarowany przez
  klienta). Brak `certHash` oznacza więc tylko, że nie umiemy go ustalić, a nie że wywołujący jest nieznany.
  Token z klucza bez `cert_sha256` albo ze zgody użytkownika jest wtedy związany wyłącznie z pakietem.
  Intent nie ma takiej gwarancji (wywołującego zna tylko przy `startActivityForResult`), dlatego tam
  `callerIdentityUnknown` odmawia; patrz `auth.md`.
- **Właściciel sesji.** Każda metoda `IHalSession` sprawdza, czy `Binder.getCallingUid()` równa się uid
  właściciela sesji. Wywołania z innego uid są ignorowane (z wpisem w logu) — referencja do sesji, która
  wyciekła do innej aplikacji, nic nie daje.
- **Martwy callback.** Usługa podpina `linkToDeath` do binder-a callbacku. Śmierć klienta (albo
  `RemoteException`/`DeadObjectException` z dowolnego wywołania callbacku) zamyka sesję: anuluje żądania w
  toku, czyści subskrypcje i token, zwalnia zasoby.
- **Limit.** Maksymalnie 64 otwarte sesje na uid; `openSession` ponad limit rzuca `IllegalStateException`.
  `openSession` rzuca też `IllegalStateException`, gdy usługa jest zatrzymana. Sesja, której callback
  umiera w trakcie `openSession` (martwy binder albo śmierć w chwili podpinania `linkToDeath`), jest
  odrzucana z `IllegalStateException` i nigdy nie zajmuje miejsca w limicie: sesja trafia do rejestru
  przed `linkToDeath`, więc każde jej zamknięcie ją stamtąd usuwa.
- `close()` kończy sesję: anuluje wszystkie żądania **bez** odpowiedzi (klient sam zamknął sesję),
  czyści stan.

## Identyfikatory żądań i odpowiedzi

Każde wywołanie `requestToken`/`authenticate`/`execute`/`subscribe`/`unsubscribe` niesie `requestId`
wybrany przez klienta (unikalny w ramach sesji). Wynik wraca jako `callback.onResult(requestId, response)`.

Gwarancje odpowiedzi:

- Na każde żądanie przychodzi **co najwyżej jedna** odpowiedź. Jeśli wynik i `cancel` ścigają się,
  wygrywa pierwszy; wynik, który przegrał, nie jest wysyłany.
- Powtórzone `requestId` żądania w toku: nowe żądanie dostaje `protocol_error`, pierwsze nie jest ruszane.
- Odpowiedź może przyjść w dowolnej kolejności względem innych żądań (z wyjątkiem żądań uporządkowanych,
  niżej). Brak odpowiedzi jest możliwy tylko po `close()`, śmierci klienta albo zatrzymaniu usługi
  (wtedy patrz „Unieważnienie”).
- Usługa nie ustawia limitu czasu na `execute` — to klient decyduje i wysyła `cancel`. Operacje
  `authenticate`/`subscribe`/`unsubscribe` mają limit 30 s po stronie usługi (`timeout`).

## Kolejność i współbieżność

- `authenticate`, `subscribe` i `unsubscribe` są przetwarzane **po kolei, w kolejności wywołań**, w
  kolejce sesji (wywołania oneway do jednego binder-a docierają w kolejności). Komenda wysłana tuż po
  `authenticate` widzi już token; `subscribe` wysłane po `authenticate` widzi jego token. Kolejka jest
  ograniczona (64); przepełnienie kończy się odpowiedzią `unavailable` dla nadmiarowego żądania.
- `execute` i `requestToken` działają **współbieżnie** — każde we własnej korutynie sesji. Długa komenda
  (np. czytnik czekający na kartę) nie blokuje następnych ani `cancel`; `requestToken` może czekać do
  minuty na okno zgody.
- Żadne wywołanie nie blokuje wątku binder-a.

## Autoryzacja

- `authenticate(requestId, token)` waliduje token przez `CommandHandler.validateToken` (istnieje, nie
  wygasł, wiązanie pasuje). Sukces: `result` = ciało z walidacji,
  `{"authenticated":true,"expires_at":<ms|null>}`; sesja zapamiętuje token i `expires_at`.
  Porażka: kod błędu z handlera (np. `unauthorized`), a token sesji jest **czyszczony** razem z
  subskrypcjami.
- **Zmiana tokenu** (inny niż dotychczasowy) czyści subskrypcje sesji — nowy token może mieć węższe
  uprawnienia. Sesja wiąże zdarzenia w kolejce z generacją autoryzacji. Po zmianie lub unieważnieniu tokenu
  odrzuca wpisy poprzedniej generacji, nawet jeśli klient ponownie zasubskrybuje ten sam wzorzec albo
  wróci do pierwotnego tokenu. Powtórne uwierzytelnienie tym samym, nadal ważnym tokenem zachowuje
  subskrypcje i kolejkę. Usługa nie może wycofać wywołania, które przekazała już do Bindera.
- `execute` używa tokenu sesji; bez niego odpowiedź to `unauthorized`.
- `requestToken` nie ustawia tokenu sesji — klient wywołuje potem `authenticate` z otrzymanym tokenem.
  Ciało odpowiedzi: `{"token","permissions","expires_at"}`.

## Subskrypcje i zdarzenia

- `subscribe(requestId, events[])` — `events` to zwykła tablica nazw/wzorców (`"scanner.*"`,
  `"x.*@sunmi.*"`), bez opakowania w JSON. Usługa najpierw pyta handler (kontrola uprawnień), dopiero po
  sukcesie zapisuje subskrypcje; odmowa nie zmienia stanu. `unsubscribe` usuwa wpisy.
- Zdarzenie jest dostarczane tylko sesjom, które mają token **nadal ważny i niewygasły** oraz pasującą
  subskrypcję (`EventBus.matchesSubscription`). Dostarczenie to `onEvent(name, HalPayload, source, sourceId, buildVersionCode)` (oneway).
- Zdarzenia nie są wysyłane z wątku głównego ani w jego wątku: każda sesja ma własną, ograniczoną kolejkę
  (256) i własnego konsumenta. Wolny klient nie wstrzymuje innych sesji ani innych transportów; gdy klient
  przestaje konsumować, **najstarsze** zdarzenia są odrzucane (wpis w logu). Kolejność zdarzeń w obrębie
  sesji jest zachowana.

## Przesyłanie dużych danych (HalPayload)

`HalPayload` to tekst JSON (UTF-8) albo `null`. Do 64 KiB (`INLINE_LIMIT_BYTES`) jedzie w transakcji;
większy jest strumieniowany przez potok (`ParcelFileDescriptor`), a bajty zapisuje ograniczona pula
wątków pisarzy z limitem czasu (15 s).

- **Odbiorca** odczytuje tekst z limitem rozmiaru (domyślnie 32 MiB, sprawdzany względem zadeklarowanej
  długości przed odczytem) i czasu. Usługa dla parametrów przekraczających limit odpowiada
  `payload_too_large`; błąd odczytu/ucięty strumień to `protocol_error`, przekroczony czas — `timeout`.
- **Odbiorca zamyka** każdy payload, którego nie przeczytał (np. żądanie anulowane przed odczytem
  parametrów), inaczej pisarz po drugiej stronie czeka do swojego limitu czasu.
- **Nadawca zamyka** swój egzemplarz po zakończeniu wywołania (`use {}`) — także przy oneway.
- Strumieniowany payload ma **jednego czytelnika**: usługa buduje osobny `HalPayload` dla każdej sesji
  odbierającej zdarzenie, dopiero gdy odbiorca jest ustalony, i zamyka go zaraz po wywołaniu.
- Gdy pula pisarzy jest zajęta (`IOException`), usługa odpowiada `unavailable` (wynik) albo pomija
  zdarzenie (wpis w logu); nigdy nie przerywa wątku binder-a.
- Zdarzenia i odpowiedzi jadą oneway, więc dzielą bufor asynchroniczny procesu (~0,5 MiB): trzymaj
  payloady inline skromne. Zdarzenie, którego transakcja jest za duża (`TransactionTooLargeException`),
  jest pomijane.

## Anulowanie

`cancel(requestId)` anuluje korutynę żądania i odpowiada `cancelled` (`HalProtocol.ERROR_CANCELLED`) —
dokładnie raz. Wynik, który powstanie po `cancel`, jest odrzucany. `cancel` nieznanego lub
zakończonego żądania jest ignorowany. Anulować można `execute` i `requestToken`; `authenticate`,
`subscribe` i `unsubscribe` są krótkie i nie podlegają anulowaniu. Parametry anulowanego żądania są
zamykane przez usługę.

## Błędy

Kody w `HalResponse.errorCode` (`errorType` = nazwa `CommandResult.ErrorType`): dotychczasowe kody
handlera (`unauthorized`, `forbidden`, `bad_request`, `not_found`, `unsupported_method`, `timeout`,
`internal_error`, `unavailable`, …) oraz kody sesji:

| Kod | Znaczenie |
|---|---|
| `cancelled` | żądanie anulowane przez `cancel` |
| `session_closed` | sesja zamknięta (m.in. zatrzymanie usługi z odpowiedzią na żądania w toku) |
| `payload_too_large` | parametry (lub wynik) ponad limit |
| `protocol_error` | złamanie protokołu: powtórzone `requestId`, brak zdarzeń w `subscribe`, uszkodzony payload |

## Unieważnienie sesji

`onSessionInvalidated(reason)` jest wywoływane, gdy sesja traci to, na czym stała. Powody
(`HalProtocol.INVALIDATED_*`):

| Powód | Kiedy | Stan sesji po |
|---|---|---|
| `token_revoked` | token cofnięty (Dashboard → Dostęp, `TokenManager.revokeToken/revokeAllForClient`) | sesja żyje; token i subskrypcje wyczyszczone — trzeba `authenticate` |
| `token_expired` | `expires_at` minęło (sprawdzane przy dostarczaniu zdarzeń) | jak wyżej |
| `service_stopping` | zatrzymanie HAL Service | sesja zamknięta; żądania w toku dostały `session_closed` |
| `session_closed` | zarezerwowane dla zamknięcia sesji przez usługę | sesja zamknięta |

Unieważnienie tokenu przychodzi z `CommandHandler.addTokenInvalidationListener` i działa od razu — w v1
cofnięcie było widoczne dopiero przy następnej komendzie. Powiadomienie jest wysyłane raz na token.
Komendy z cofniętym tokenem i tak odrzuca handler (`unauthorized`).

## Flow klienta

1. `bindService` → `IHalService`; `getProtocolVersion() == 2`, inaczej odrzuć.
2. `openSession(callback)` → `IHalSession`; `linkToDeath` na binder-ze usługi.
3. `requestToken(id, request)` → ciało z tokenem; `authenticate(id, token)`.
4. `subscribe(id, ["scanner.barcode", "rfid.*"])`.
5. `execute(id, "printer.print", params)` → `onResult(id, response)`; `cancel(id)`, gdy klient się
   rozmyśli lub minie jego limit czasu.
6. Zdarzenia przychodzą przez `onEvent`; `onSessionInvalidated` wymusza ponowny `authenticate` lub
   ponowne połączenie (zależnie od powodu).
7. `close()` na końcu.

Aplikacja nie musi robić tego ręcznie — robi to `hal-client-aidl`.
