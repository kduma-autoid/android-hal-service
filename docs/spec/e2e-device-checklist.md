# Lista kontrolna E2E na urządzeniu (to, czego nie pokrywa JVM)

Scenariusz §18.4 planu jest w JVM pokryty przez `service/hal-service/src/test/java/dev/duma/android/hal/service/e2e/`
(prawdziwy SDK, prawdziwy host osadzony, graf HAL jak w `HalService.onCreate`, AIDL/WS/HTTP, pakiety udawane).
Poniżej rzeczy, których Robolectric nie odda. Procedura krok po kroku (APK, role `pos`/`posNext`/`client`, bundle Beta,
HAL *stable*): [`clients/android/example/README.md`](../../clients/android/example/README.md), sekcja „Scenariusz §18.4”.

Przed startem: `adb install` czterech APK z README, HAL *stable* (bez wbudowanych kopii demo), `adb logcat -s HalService HalProvider PluginRegistry`.

| # | Czego JVM nie sprawdza | Kroki §18.4 | Co zrobić na urządzeniu | Oczekiwane |
|---|---|---|---|---|
| 1 | Prawdziwy uid binder i podpis (`Binder.getCallingUid`, `getPackagesForUid`, skrót certyfikatu); `PackageCallerPolicy` slotu (tylko HAL i dozwoleni) | 5, 13 | Druga aplikacja (`client`) prosi o token; w HAL sprawdź w Dostępie powiązany pakiet i certyfikat. Spróbuj wywołać slot `HalPluginSlot0` z trzeciej aplikacji spoza listy | Token związany z `…example.client` i jego podpisem; obce wywołanie slotu: `SecurityException` |
| 2 | Prawdziwe broadcasty pakietów, w tym sekwencja `REMOVED(replacing)` → `ADDED(replacing)` → `REPLACED` przy aktualizacji | 3, 6, 9, 14, 15 | Zainstaluj `posNext` nad starą wersją (`adb install -r`), potem aktualizuj bundle Beta i `pos`; odinstaluj `pos`; odinstaluj HAL | Jedno przełączenie implementacji na aktualizację (bez migotania aktywnej kopii); po odinstalowaniu HAL klient: `UNAVAILABLE`, bez pętli ponowień |
| 3 | Prawdziwy rozruch `HalService`: powiadomienie pierwszoplanowe, okno zgody (overlay/powiadomienie), tokeny na dysku (Room), klucz portalu deweloperskiego | 3, 5 | Uruchom HAL z ikony/kafelka, poproś o token z `client` i z przeglądarki | Dialog zgody, zapis tokenu, token przeżywa restart usługi; `startForeground` bez wyjątku na Androidzie 12+ |
| 4 | Duże ładunki przez strumienie (`ParcelFileDescriptor`): parametry, wyniki i zdarzenia powyżej limitu inline (64 KB) | 5, 13 | W konsoli `pos`/`client` wykonaj `demo.echo` z tekstem > 1 MB (limit 32 MB) | Wynik poprawny, bez wycieku deskryptorów (`ls /proc/<pid>/fd` przed/po) |
| 5 | Izolacja procesów: dwa prawdziwe hosty osadzone (`pos` i `posNext` to dwa procesy, dwie instancje `HalEmbeddedPlugins`) | 6-8, 12-14 | Uruchom obie aplikacje, w HAL przypinaj raz `pos`, raz `posNext` | Zawsze jedna aktywna instancja Alpha; zwolnienie własności w nieaktywnej aplikacji (dziennik `releaseOwnership`), start slotu w osobnym procesie bez Activity |
| 6 | Scalanie manifestów `pos`/`posNext` (placeholdery `alphaVersionCode`, `alphaVersionName`, dwa sloty, `applicationIdSuffix`) | 1, 4, 6 | `aapt dump xmltree <apk> AndroidManifest.xml` (albo `adb shell dumpsys package <pkg>`) dla obu | Sloty `HalPluginSlot0/1`, `plugin.build.versionCode` = 20 / 1020, definer 20 w obu |
| 7 | Aplikacje Expo i Capacitor na urządzeniu (generowany slot, most natywny, Web przez WS/HTTP z tokenem współdzielonym) | 2, 5 | Zbuduj przykłady z `clients/` (Expo, Capacitor), powtórz kroki 2 i 5; w WebView/przeglądarce `demo.echo` i `demo.notice` | Te same wyniki co w natywnej aplikacji; po przeładowaniu JS brak osieroconych subskrypcji (`system.status`: liczba sesji) |
| 8 | Ograniczenia startu usług w tle (Android 12+), `BackgroundStartRestrictedException`, restart procesu HAL (`START_STICKY`) i automatyczne ponowne połączenie | 3, 15 | Wyślij HAL do tła/zabij proces (`adb shell am kill`), wykonaj polecenie z `client` | Klient przechodzi przez `RECONNECTING` i wraca albo zgłasza jednoznaczny błąd; operacja niejednoznaczna nie jest powtarzana |
| 9 | Prawdziwa sieć: nasłuch tylko na localhost, nagłówek `Origin` z przeglądarki, CORS | 5 | Z przeglądarki (inny origin niż HAL) pobierz token HTTP i otwórz WS tym samym tokenem | Token związany z originem; ten sam token działa w HTTP i WS, inny origin go nie użyje |

Zgodność z krokami: 1-2 (poz. 6, 7), 3 (3, 8), 4 (2, 6), 5 (1, 3, 4, 7, 9), 6-8 (2, 5, 6), 9-10 (2), 11-14 (1, 2, 4, 5), 15 (2, 8).

## Permissions across APKs

Run on an isolated, unlocked AOSP test device with a camera and no USB peripherals. Start with
fresh installs of HAL and the ML Kit bundle. The opt-in test operates Android's permission dialog,
first declining and then granting camera access to the ML Kit APK. It restores the selected plugin
source and the onboarding preference afterwards. The test revokes the bundle's camera grant
and clears its decision flags on Android 11+ so it can be repeated on the same test device.

```sh
./gradlew :plugins:mlkit:plugin-mlkit-bundle:installDevelopmentDebug
./gradlew :service:hal-service:connectedGenericDevelopmentDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=dev.duma.android.hal.service.permissions.ExternalPermissionTest \
  -Pandroid.testInstrumentationRunnerArguments.halPermissionBundle=true
```

Repeat on Android 14, 15 and 16. The two dialogs should show the ML Kit app label. HAL must
come back into focus after each decision. Confirm that no camera service or preview starts and
the permission of the HAL APK stays unchanged. For vendor-specific permission controllers use
the same sequence manually in Device setup with the external ML Kit implementation selected.

On a physical Sunmi, also verify the following.

1. Start a fresh install with four supported USB devices attached. Wait for the first prompt
   without tapping a row. Accept the first, decline the second and accept the other two. Verify
   that HAL requests each grant once, then offers runtime prompts without opening special settings.
   Retry the denied device manually. Reopen HAL, enter device settings and reconnect a device.
   HAL should wait for an explicit request. Android may show its own attach chooser.
2. Unplug during a prompt, switch the implementation source and reconnect. A late result must
   not change the new instance. Leave a system prompt open for 60 seconds and check that HAL
   does not start another one. Verify that a late grant for the same attachment is recognized.
3. Rotate during the camera dialog. Verify no duplicate request appears. Leave a required USB
   grant outstanding and check that **Skip** and **Done** are disabled. Grant all required access
   and leave the keyboard filter off. Only **Skip** should work and it should cancel any waiting
   prompts. On another run, grant every permission and verify that only **Done** works. Check
   both screens for per-row actions and no bulk controls.
4. Repeat under lock task with the external APK or Settings blocked. Expect a recoverable state,
   no silent grant and no endless retries. When Settings is allowed, grant access there and verify
   that returning to HAL refreshes the row for the correct APK.
5. On FLEX 3, start with SS2222 in HID mode, automatic DATA mode enabled, Sunmi Card and
   CEM200 attached. Grant SS2222 access. Check that Android's “always open” chooser finishes
   before HAL asks about the next device. If a chooser hides a USB prompt, return to HAL without
   a decision. Within about three seconds expect **Retry** on the unanswered device and the other
   rows available for manual action. Retry that device and verify only its row changes.
