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
