# Protokół Intent

Jednorazowe komendy przez Android Intent. Idealne dla Tasker, Shortcuts,
i apek które nie chcą utrzymywać połączenia.

## Actions

### dev.duma.hal.REQUEST_TOKEN

Żądanie tokenu (pierwszy krok autoryzacji). **Wymaga `startActivityForResult`**: token musi do kogoś wrócić,
a system tylko wtedy podaje bramie, kto pyta (patrz [CallerContext](#callercontext)). Wywołanie bez
wywołującego (zwykłe `startActivity`, Tasker, skrót, powiadomienie) dostaje `bad_request`
(`REQUEST_TOKEN must be started with startActivityForResult`), bez dialogu i bez wywołania handlera.

**Extras wejściowe:**
- `serviceKey` (String, opcjonalnie) — JWT service key
- `clientId` (String) — identyfikator klienta

**Result extras:**
- `result` (String) — JSON response:
  - Sukces: `{"token":"abc...","permissions":["printer","scanner"]}`
  - Błąd: `{"error":"invalid_key","message":"..."}`

**Result codes** (taki sam układ dla obu akcji):
- RESULT_OK — brama obsłużyła żądanie: w extra `result` jest odpowiedź *albo* JSON błędu komendy
  (`invalid_key`, `restriction_mismatch`, `user_denied`, `bad_request`, ...). Sukces poznaje się po treści
  `result`, nie po kodzie wyniku.
- RESULT_CANCELED — tylko gdy transport jest niedostępny (wyłączony w Dashboard albo nieuruchomiony):
  `{"error":"service_unavailable","message":"Intent transport not available"}`.
  Gdy użytkownik cofnie się zanim komenda się skończy, aktywność jest zamykana, a żądanie anulowane (system
  zgłasza wywołującemu RESULT_CANCELED bez extra `result`).

### dev.duma.hal.EXECUTE

Wykonanie komendy (wymaga tokenu).

**Extras wejściowe:**
- `token` (String) — token z requestToken
- `method` (String) — np. "printer.print"
- `params` (String) — JSON params

**Result extras:**
- `result` (String) — JSON response
- `provider` (String, opcjonalny) — dla metod interfejsu: `pluginId` handlera, który obsłużył
  wywołanie (w osobnym extra, nie w ciele `result`). Patrz [`interfaces.md`](interfaces.md).

**Result codes:** jak przy REQUEST_TOKEN (RESULT_OK z odpowiedzią lub JSON-em błędu w `result`,
RESULT_CANCELED tylko gdy transport niedostępny).

**Wywołujący.** EXECUTE działa także bez `startActivityForResult` (fire-and-forget, np. z Taskera: wynik
nigdzie nie wraca), ale wtedy wywołujący jest nieznany i działa tylko token, który **nie jest związany z
wywołującym** (z klucza `unrestricted`, patrz `auth.md`). Token związany z pakietem i certyfikatem (z klucza
z ograniczeniami albo z dialogu zgody) daje wtedy `unauthorized`.

## Implementacja

IntentGatewayActivity — przeźroczysta Activity w module transport-intent.
Zadeklarowana w AndroidManifest hal-service (transport-intent dostarcza klasę):

```xml
<activity android:name="[klasa z transport-intent]"
    android:exported="true"
    android:theme="@android:style/Theme.Translucent.NoTitleBar">
    <intent-filter>
        <action android:name="dev.duma.hal.REQUEST_TOKEN" />
        <action android:name="dev.duma.hal.EXECUTE" />
        <category android:name="android.intent.category.DEFAULT" />
    </intent-filter>
</activity>
```

## CallerContext

Brama ustala wywołującego z tego, co podaje system, nigdy z extras (te może wpisać każdy):

- `callingActivity?.packageName` (`getCallingPackage()` jest równoważne) — system ustawia je **wyłącznie**
  przy `startActivityForResult` i wywołujący nie może go podrobić → `packageName`;
- `packageManager.getPackageUid(packageName, 0)` → `callingUid` (`null`, gdy pakiet zniknął
  w międzyczasie; wcześniej bramie błędnie wpisywano `0`);
- SHA-256 pierwszego certyfikatu podpisu pakietu → `certHash`. To ten sam kod co w AIDL
  (`CallerIdentity` w transport-core, z rozróżnieniem poziomu API, patrz `protocol-aidl.md`), więc ten sam
  token ma ten sam binding po obu kanałach.

`CallerContext(transport = "intent", packageName, certHash, callingUid)`. Gdy wywołującego nie ma
(aktywność uruchomiona bez wyniku), wszystkie trzy pola są `null`.

Konsekwencje (reguły są w `AuthManager` i `ServiceKeyVerifier`, patrz `auth.md`):

| Sytuacja przez Intent | Wynik |
|---|---|
| REQUEST_TOKEN bez `startActivityForResult` | `bad_request`; handler nie jest wołany, dialog się nie pokazuje |
| klucz z `package_name` / `cert_sha256`, wywołujący zgodny | token związany z pakietem **i** certyfikatem |
| klucz z `package_name` / `cert_sha256`, wywołujący inny albo bez znanego pakietu/certyfikatu | `restriction_mismatch` |
| klucz `android` bez ograniczeń albo zgoda użytkownika | token związany z pakietem **i** certyfikatem wywołującego; dialog pokazuje nazwę i ikonę jego aplikacji |
| jak wyżej, ale certyfikatu nie dało się odczytać | `restriction_mismatch` („Caller identity could not be determined"), bez dialogu i bez tokenu |
| klucz `unrestricted` | token bez bindingu, jak na każdym kanale (certyfikat niepotrzebny) |

Token związany z pakietem i certyfikatem nie zadziała w EXECUTE z innej aplikacji ani z wywołania bez
wywołującego.

## Runtime toggle

isToggleable = true — można wyłączyć w Dashboard.
Gdy wyłączony: Activity natychmiast zwraca błąd.

## Przykład użycia (klient)

```kotlin
val intent = Intent("dev.duma.hal.EXECUTE")
    .putExtra("token", "abc123...")
    .putExtra("method", "printer.print")
    .putExtra("params", """{"template":"receipt"}""")
startActivityForResult(intent, REQUEST_CODE)

// onActivityResult:
val result = data?.getStringExtra("result")
```

Żądanie tokenu tak samo, przez `startActivityForResult` (obowiązkowo):

```kotlin
val request = Intent("dev.duma.hal.REQUEST_TOKEN")
    .putExtra("clientId", "com.partner.posapp")
    .putExtra("serviceKey", serviceKey) // opcjonalnie; bez niego pojawi się dialog zgody
startActivityForResult(request, REQUEST_CODE)
```
